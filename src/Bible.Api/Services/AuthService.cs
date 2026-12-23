using System.IdentityModel.Tokens.Jwt;
using System.Security.Claims;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Security;
using Microsoft.AspNetCore.Identity;
using Microsoft.EntityFrameworkCore;
using Microsoft.IdentityModel.Tokens;

namespace Bible.Api.Services;

public sealed record AuthUser(int Id, string Username, string Email, string Role, int IdleMinutes, bool MustChangePassword);

/// <summary>
/// Respuesta de login/refresh. El refresh token no va en el cuerpo: viaja en una cookie HttpOnly
/// (<see cref="RefreshCookie"/>) para que un script de la página no pueda leerlo.
/// </summary>
public sealed record AuthResponse(string AccessToken, int ExpiresIn, AuthUser User);

public sealed record AuthResult(AuthResponse Response, string RefreshToken, DateTime RefreshExpires);

public sealed partial class AuthService(
    AppDbContext db,
    IConfiguration configuration,
    PasswordHasher<UserAccount> hasher,
    SymmetricSecurityKey signingKey,
    LoginThrottle throttle)
{
    /// <summary>
    /// Mismo mensaje para usuario inexistente, contraseña incorrecta o bloqueo,
    /// para no revelar qué cuentas existen ni cuáles están bloqueadas.
    /// </summary>
    public const string LoginFailed = "Usuario o contraseña incorrectos. Tras varios intentos fallidos el acceso se bloquea unos minutos.";

    public async Task<AuthResult> LoginAsync(string username, string password, string clientIp, CancellationToken ct)
    {
        var normalized = (username ?? "").Trim().ToLowerInvariant();

        // Bloqueo por usuario + IP: frena la fuerza bruta sin permitir que otra persona,
        // desde otra IP, deje al administrador sin acceso con 5 intentos.
        if (throttle.IsBlocked(normalized, clientIp))
            throw new AppException(401, LoginFailed);

        var user = await db.Users.FirstOrDefaultAsync(u => u.Username == normalized, ct);
        if (user == null || !user.IsActive)
        {
            // Se calcula un hash igual para que el tiempo de respuesta no delate si el usuario existe.
            hasher.VerifyHashedPassword(new UserAccount(), DummyHash, password ?? "");
            throttle.RegisterFailure(normalized, clientIp);
            throw new AppException(401, LoginFailed);
        }

        // Bloqueo global de la cuenta: solo ante muchos fallos desde varias IP (ataque distribuido).
        if (user.LockoutEnd != null && user.LockoutEnd > DateTime.UtcNow)
            throw new AppException(401, LoginFailed);

        var verification = hasher.VerifyHashedPassword(user, user.PasswordHash, password ?? "");
        if (verification == PasswordVerificationResult.Failed)
        {
            throttle.RegisterFailure(normalized, clientIp);
            user.FailedAttempts++;
            if (user.FailedAttempts >= AccountMaxFailed())
            {
                user.LockoutEnd = DateTime.UtcNow.AddMinutes(LockoutMinutes());
                user.FailedAttempts = 0;
            }

            await db.SaveChangesAsync(ct);
            throw new AppException(401, LoginFailed);
        }

        throttle.Reset(normalized, clientIp);

        if (verification == PasswordVerificationResult.SuccessRehashNeeded)
            user.PasswordHash = hasher.HashPassword(user, password ?? "");

        user.FailedAttempts = 0;
        user.LockoutEnd = null;
        user.LastActivityAt = DateTime.UtcNow;
        var refresh = RotateRefresh(user);
        await db.SaveChangesAsync(ct);
        return Result(user, refresh);
    }

    public async Task<AuthResult> RefreshAsync(string refreshToken, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(refreshToken))
            throw new AppException(401, "La sesión expiró.");

        var hash = Hash(refreshToken);
        var user = await db.Users.FirstOrDefaultAsync(u => u.RefreshTokenHash == hash, ct);
        if (user == null || !user.IsActive || user.RefreshTokenExpires == null || user.RefreshTokenExpires < DateTime.UtcNow)
            throw new AppException(401, "La sesión expiró.");

        if (user.LastActivityAt != null && user.LastActivityAt < DateTime.UtcNow.AddMinutes(-IdleMinutes()))
        {
            user.RefreshTokenHash = null;
            user.RefreshTokenExpires = null;
            await db.SaveChangesAsync(ct);
            throw new AppException(401, "La sesión se cerró por inactividad.");
        }

        user.LastActivityAt = DateTime.UtcNow;
        var refresh = RotateRefresh(user);
        await db.SaveChangesAsync(ct);
        return Result(user, refresh);
    }

    public async Task LogoutAsync(int userId, CancellationToken ct)
    {
        var user = await db.Users.FirstOrDefaultAsync(u => u.Id == userId, ct);
        if (user == null)
            return;
        user.RefreshTokenHash = null;
        user.RefreshTokenExpires = null;
        await db.SaveChangesAsync(ct);
    }

    /// <summary>Cambia la contraseña, invalida otras sesiones y devuelve una sesión nueva.</summary>
    public async Task<AuthResult> ChangePasswordAsync(int userId, string currentPassword, string nextPassword, CancellationToken ct)
    {
        var user = await db.Users.FirstAsync(u => u.Id == userId, ct);
        if (hasher.VerifyHashedPassword(user, user.PasswordHash, currentPassword ?? "") == PasswordVerificationResult.Failed)
            throw new AppException(400, "La contraseña actual no es correcta.");

        var error = ValidatePassword(nextPassword);
        if (error != null)
            throw new AppException(400, error);
        if (nextPassword == currentPassword)
            throw new AppException(400, "La nueva contraseña debe ser distinta de la actual.");

        user.PasswordHash = hasher.HashPassword(user, nextPassword);
        user.MustChangePassword = false;
        user.LastActivityAt = DateTime.UtcNow;
        var refresh = RotateRefresh(user);
        await db.SaveChangesAsync(ct);
        return Result(user, refresh);
    }

    public AuthUser ToUser(UserAccount user) =>
        new(user.Id, user.Username, user.Email, user.Role, IdleMinutes(), user.MustChangePassword);

    public static string? ValidatePassword(string? password)
    {
        if (string.IsNullOrEmpty(password) || password.Length < 8)
            return "La contraseña debe tener al menos 8 caracteres.";
        if (!password.Any(char.IsLetter) || !password.Any(char.IsDigit))
            return "La contraseña debe incluir letras y números.";
        return null;
    }

    public static string? ValidateUsername(string? username)
    {
        if (string.IsNullOrWhiteSpace(username) || !UsernameRegex().IsMatch(username.Trim().ToLowerInvariant()))
            return "El usuario debe tener entre 3 y 80 caracteres (letras, números, punto, guion).";
        return null;
    }

    public int IdleMinutes() => configuration.GetValue("Jwt:IdleMinutes", 20);

    private AuthResult Result(UserAccount user, string refresh)
    {
        var minutes = configuration.GetValue("Jwt:AccessMinutes", 15);
        return new AuthResult(
            new AuthResponse(CreateAccess(user, minutes), minutes * 60, ToUser(user)),
            refresh,
            user.RefreshTokenExpires ?? DateTime.UtcNow);
    }

    private string RotateRefresh(UserAccount user)
    {
        var token = NewToken();
        user.RefreshTokenHash = Hash(token);
        user.RefreshTokenExpires = DateTime.UtcNow.AddDays(configuration.GetValue("Jwt:RefreshDays", 7));
        return token;
    }

    private string CreateAccess(UserAccount user, int minutes)
    {
        var credentials = new SigningCredentials(signingKey, SecurityAlgorithms.HmacSha256);
        var token = new JwtSecurityToken(
            configuration["Jwt:Issuer"],
            configuration["Jwt:Audience"],
            [
                new Claim("sub", user.Id.ToString()),
                new Claim("unique_name", user.Username),
                new Claim("role", user.Role)
            ],
            expires: DateTime.UtcNow.AddMinutes(minutes),
            signingCredentials: credentials);
        return new JwtSecurityTokenHandler().WriteToken(token);
    }

    private int AccountMaxFailed() => configuration.GetValue("Jwt:AccountMaxFailed", 25);

    private static readonly string DummyHash = new PasswordHasher<UserAccount>().HashPassword(new UserAccount(), "no-es-una-contraseña-real");

    private int LockoutMinutes() => configuration.GetValue("Jwt:LockoutMinutes", 15);

    private static string NewToken() =>
        Convert.ToBase64String(RandomNumberGenerator.GetBytes(64)).TrimEnd('=').Replace('+', '-').Replace('/', '_');

    public static string Hash(string token) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(token))).ToLowerInvariant();

    [GeneratedRegex("^[a-z0-9._-]{3,80}$", RegexOptions.CultureInvariant)]
    private static partial Regex UsernameRegex();
}
