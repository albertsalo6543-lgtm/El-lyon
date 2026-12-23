using System.Collections.Concurrent;
using System.IdentityModel.Tokens.Jwt;
using System.Net;
using System.Net.Http.Json;
using System.Security.Claims;
using System.Security.Cryptography;
using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Security;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.IdentityModel.Tokens;

namespace Bible.Api.Services;

/// <summary>Datos de la cuenta de servicio de Firebase que hacen falta para FCM HTTP v1.</summary>
public sealed record FcmServiceAccount(string ProjectId, string ClientEmail, string PrivateKey, string TokenUri)
{
    public const string DefaultTokenUri = "https://oauth2.googleapis.com/token";

    /// <summary>Lee y valida el JSON que se descarga de Firebase (Configuración del proyecto → Cuentas de servicio).</summary>
    public static FcmServiceAccount Parse(string json)
    {
        JsonDocument document;
        try
        {
            document = JsonDocument.Parse(json);
        }
        catch (JsonException)
        {
            throw new AppException(400, "La credencial de Firebase debe ser el JSON completo de la cuenta de servicio.");
        }

        using (document)
        {
            var root = document.RootElement;
            if (root.ValueKind != JsonValueKind.Object)
                throw new AppException(400, "La credencial de Firebase debe ser el JSON completo de la cuenta de servicio.");

            string Read(string name) =>
                root.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String ? value.GetString() ?? "" : "";

            if (Read("type") != "service_account")
                throw new AppException(400, "El JSON no es de una cuenta de servicio (falta \"type\": \"service_account\").");

            var projectId = Read("project_id");
            var clientEmail = Read("client_email");
            var privateKey = Read("private_key");
            var tokenUri = Read("token_uri");
            if (string.IsNullOrWhiteSpace(projectId) || string.IsNullOrWhiteSpace(clientEmail) || string.IsNullOrWhiteSpace(privateKey))
                throw new AppException(400, "Al JSON le falta project_id, client_email o private_key.");

            try
            {
                using var rsa = RSA.Create();
                rsa.ImportFromPem(privateKey);
            }
            catch (Exception ex) when (ex is ArgumentException or CryptographicException)
            {
                throw new AppException(400, "La clave privada del JSON no es válida.");
            }

            return new FcmServiceAccount(projectId, clientEmail, privateKey,
                string.IsNullOrWhiteSpace(tokenUri) ? DefaultTokenUri : tokenUri);
        }
    }
}

/// <summary>Guarda la credencial de Firebase cifrada con Data Protection; la base nunca la tiene en claro.</summary>
public sealed class FcmCredentialStore(AppDbContext db, IDataProtectionProvider protection)
{
    private readonly IDataProtector _protector = protection.CreateProtector("Bible.Api.FcmServiceAccount.v1");

    public async Task<FcmServiceAccount?> LoadAsync(CancellationToken ct)
    {
        var stored = await db.AppSettings.AsNoTracking()
            .Where(s => s.Key == SettingKeys.FcmServiceAccount)
            .Select(s => s.Value)
            .FirstOrDefaultAsync(ct);
        if (string.IsNullOrWhiteSpace(stored))
            return null;

        try
        {
            return FcmServiceAccount.Parse(_protector.Unprotect(stored));
        }
        catch (CryptographicException)
        {
            throw new AppException(409, "No se pudo descifrar la credencial de Firebase (¿se perdió la carpeta de claves?). Vuelva a cargar el JSON.");
        }
    }

    public string Protect(string json) => _protector.Protect(json);
}

public sealed record FcmSendResult(int Success, int Failure, IReadOnlyList<string> InvalidTokens, string? FirstError);

/// <summary>Cliente de Firebase Cloud Messaging HTTP v1 (el API heredado /fcm/send ya no existe).</summary>
public sealed class FcmClient(IHttpClientFactory httpFactory, IConfiguration configuration, ILogger<FcmClient> logger)
{
    public const string HttpClientName = "fcm";
    private const string Scope = "https://www.googleapis.com/auth/firebase.messaging";
    private static readonly ConcurrentDictionary<string, (string Token, DateTime Expires)> Tokens = new();

    public async Task<FcmSendResult> SendAsync(FcmServiceAccount account, IReadOnlyList<string> deviceTokens, string title, string body, CancellationToken ct)
    {
        var accessToken = await GetAccessTokenAsync(account, ct);
        var endpoint = (configuration["Fcm:Endpoint"] ?? "https://fcm.googleapis.com").TrimEnd('/');
        var url = $"{endpoint}/v1/projects/{Uri.EscapeDataString(account.ProjectId)}/messages:send";
        var client = httpFactory.CreateClient(HttpClientName);
        var parallel = Math.Clamp(configuration.GetValue("Fcm:Parallel", 8), 1, 64);

        var success = 0;
        var failure = 0;
        var invalid = new ConcurrentBag<string>();
        string? firstError = null;

        await Parallel.ForEachAsync(deviceTokens, new ParallelOptions { MaxDegreeOfParallelism = parallel, CancellationToken = ct }, async (token, innerCt) =>
        {
            using var request = new HttpRequestMessage(HttpMethod.Post, url);
            request.Headers.Authorization = new System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", accessToken);
            request.Content = JsonContent.Create(new
            {
                message = new
                {
                    token,
                    notification = new { title, body }
                }
            });

            try
            {
                using var response = await client.SendAsync(request, innerCt);
                if (response.IsSuccessStatusCode)
                {
                    Interlocked.Increment(ref success);
                    return;
                }

                var text = await response.Content.ReadAsStringAsync(innerCt);
                Interlocked.Increment(ref failure);
                if (IsInvalidToken(response.StatusCode, text))
                    invalid.Add(token);
                else
                    Interlocked.CompareExchange(ref firstError, $"FCM respondió {(int)response.StatusCode}: {Trim(text)}", null);
            }
            catch (HttpRequestException ex)
            {
                Interlocked.Increment(ref failure);
                Interlocked.CompareExchange(ref firstError, ex.Message, null);
            }
        });

        if (firstError != null)
            logger.LogWarning("Envío FCM con errores: {Error}", firstError);
        return new FcmSendResult(success, failure, invalid.ToList(), firstError);
    }

    private async Task<string> GetAccessTokenAsync(FcmServiceAccount account, CancellationToken ct)
    {
        var cacheKey = account.ClientEmail + "|" + account.TokenUri;
        if (Tokens.TryGetValue(cacheKey, out var cached) && cached.Expires > DateTime.UtcNow.AddMinutes(5))
            return cached.Token;

        var now = DateTime.UtcNow;
        using var rsa = RSA.Create();
        rsa.ImportFromPem(account.PrivateKey);
        var credentials = new SigningCredentials(new RsaSecurityKey(rsa.ExportParameters(true)), SecurityAlgorithms.RsaSha256);
        var assertion = new JwtSecurityTokenHandler().WriteToken(new JwtSecurityToken(
            issuer: account.ClientEmail,
            audience: account.TokenUri,
            claims: [new Claim("scope", Scope)],
            notBefore: null,
            expires: now.AddHours(1),
            signingCredentials: credentials)
        {
            Payload = { ["iat"] = EpochTime.GetIntDate(now) }
        });

        var client = httpFactory.CreateClient(HttpClientName);
        using var response = await client.PostAsync(account.TokenUri, new FormUrlEncodedContent(new Dictionary<string, string>
        {
            ["grant_type"] = "urn:ietf:params:oauth:grant-type:jwt-bearer",
            ["assertion"] = assertion
        }), ct);
        var text = await response.Content.ReadAsStringAsync(ct);
        if (!response.IsSuccessStatusCode)
            throw new InvalidOperationException($"Google rechazó la cuenta de servicio ({(int)response.StatusCode}): {Trim(text)}");

        using var document = JsonDocument.Parse(text);
        var token = document.RootElement.GetProperty("access_token").GetString()
            ?? throw new InvalidOperationException("Google no devolvió un access_token.");
        var seconds = document.RootElement.TryGetProperty("expires_in", out var expires) ? expires.GetInt32() : 3600;
        Tokens[cacheKey] = (token, now.AddSeconds(seconds));
        return token;
    }

    private static bool IsInvalidToken(HttpStatusCode status, string body)
    {
        if (status == HttpStatusCode.NotFound && body.Contains("UNREGISTERED", StringComparison.Ordinal))
            return true;
        if (status == HttpStatusCode.BadRequest && body.Contains("INVALID_ARGUMENT", StringComparison.Ordinal) &&
            body.Contains("registration token", StringComparison.OrdinalIgnoreCase))
            return true;
        return body.Contains("UNREGISTERED", StringComparison.Ordinal);
    }

    private static string Trim(string text) => text.Length > 400 ? text[..400] : text;

    /// <summary>Solo para pruebas.</summary>
    public static void ClearTokenCache() => Tokens.Clear();
}
