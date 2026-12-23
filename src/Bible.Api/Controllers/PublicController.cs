using System.Security.Cryptography;
using System.Text;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Publishing;
using Bible.Api.Security;
using Bible.Api.Services;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Cors;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Controllers;

public sealed class DeviceRequest
{
    public string Token { get; set; } = "";
    public string Platform { get; set; } = "";
    public string? AppVersion { get; set; }
    public string? Locale { get; set; }
}

[ApiController]
[AllowAnonymous]
[EnableCors("public")]
[EnableRateLimiting(RateLimitPolicies.Public)]
[Route("api/v1")]
public sealed class PublicController(AppDbContext db, FileStorage storage, DownloadGate downloads, DeltaWork deltas) : ControllerBase
{
    [HttpGet("translations")]
    public async Task<IActionResult> Translations(CancellationToken ct)
    {
        var items = await db.Translations.AsNoTracking()
            .Where(t => t.Version > 0)
            .OrderBy(t => t.Code)
            .Select(t => new
            {
                t.Id, t.Code, t.Name, t.Abbreviation, t.Version, t.PublishedAt,
                t.HasOriginalText, t.OriginalLanguage, t.License,
                autoDownload = AutomaticEditions.Codes.Contains(t.Code),
                language = t.Language!.Code,
                checksum = db.ContentVersions
                    .Where(v => v.TranslationId == t.Id && v.Version == t.Version)
                    .Select(v => v.Checksum)
                    .FirstOrDefault() ?? "",
                size = db.ContentVersions
                    .Where(v => v.TranslationId == t.Id && v.Version == t.Version)
                    .Select(v => (long?)v.SizeBytes)
                    .FirstOrDefault() ?? 0L
            })
            .ToListAsync(ct);
        var fingerprint = string.Join('|', items.Select(t => $"{t.Id}:{t.Version}:{t.checksum}"));
        if (NotModified(fingerprint))
            return StatusCode(StatusCodes.Status304NotModified);
        return Ok(items);
    }

    [HttpGet("translations/{id:int}/manifest")]
    public async Task<IActionResult> Manifest(int id, CancellationToken ct)
    {
        var translation = await db.Translations.AsNoTracking().FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "Translation not found." });
        var current = await CurrentAsync(id, ct);
        if (current == null)
            return NotFound(new { error = "This translation has no published package." });
        if (NotModified(current.Checksum))
            return StatusCode(StatusCodes.Status304NotModified);

        Response.Headers.ETag = Quote(current.Checksum);
        Response.Headers.CacheControl = "no-cache";
        return Ok(new
        {
            translationId = id,
            translation.Code,
            current.Version,
            size = current.SizeBytes,
            checksum = current.Checksum,
            publishedAt = current.CreatedAt,
            translation.HasOriginalText,
            translation.OriginalLanguage
        });
    }

    [HttpGet("translations/{id:int}/chapters")]
    public async Task<IActionResult> Chapters(int id, CancellationToken ct)
    {
        var current = await CurrentAsync(id, ct);
        if (current == null) return NotFound(new { error = "This translation has no published package." });
        if (NotModified(current.Checksum)) return StatusCode(StatusCodes.Status304NotModified);
        var path = storage.Full(current.PackagePath);
        if (!System.IO.File.Exists(path)) return NotFound(new { error = "Package file is missing." });
        var package = await PackageFiles.ReadAsync<BiblePackage>(path, ct);
        return Ok(package.Chapters.Count > 0 ? package.Chapters : PackageCoverage.Build(package.Books, package.Verses));
    }

    [HttpGet("translations/{id:int}/package")]
    public async Task<IActionResult> Package(int id, CancellationToken ct)
    {
        var translation = await db.Translations.AsNoTracking().FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "Translation not found." });
        var current = await db.ContentVersions.AsNoTracking()
            .FirstOrDefaultAsync(v => v.TranslationId == id && v.Version == translation.Version, ct);
        if (current == null)
            return NotFound(new { error = "This translation has no published package." });
        var path = storage.Full(current.PackagePath);
        if (!System.IO.File.Exists(path))
            return NotFound(new { error = "Package file is missing." });
        if (NotModified(current.Checksum))
            return StatusCode(StatusCodes.Status304NotModified);

        return await SendHeldAsync(DownloadLane.Package, ct, async () =>
        {
            await db.ContentVersions.Where(v => v.Id == current.Id)
                .ExecuteUpdateAsync(setters => setters.SetProperty(v => v.DownloadCount, v => v.DownloadCount + 1), ct);
            Response.Headers.ETag = Quote(current.Checksum);
            Response.Headers.CacheControl = "no-cache";
            Response.Headers["X-Checksum-Sha256"] = current.Checksum;
            return PhysicalFile(path, "application/gzip", $"{translation.Code}-v{current.Version}.json.gz");
        });
    }

    [HttpGet("translations/{id:int}/delta")]
    public async Task<IActionResult> Delta(int id, [FromQuery] int since, CancellationToken ct)
    {
        if (since < 0)
            return BadRequest(new { error = "Version must be zero or greater." });

        var translation = await db.Translations.AsNoTracking().FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null || translation.Version == 0)
            return NotFound(new { error = "Translation not found." });
        if (since == 0)
            return Conflict(new { error = "Download the full package for the initial sync.", fullRefresh = true });
        if (since > translation.Version)
            return BadRequest(new { error = "The requested version is newer than the published package." });

        if (since == translation.Version)
        {
            var empty = PackageFiles.Gzip(new DeltaPackage { TranslationId = id, FromVersion = since, ToVersion = translation.Version });
            return DeltaFile(translation.Code, since, translation.Version, empty);
        }

        var olderVersion = await db.ContentVersions.AsNoTracking()
            .FirstOrDefaultAsync(v => v.TranslationId == id && v.Version == since, ct);
        var newerVersion = await db.ContentVersions.AsNoTracking()
            .FirstOrDefaultAsync(v => v.TranslationId == id && v.Version == translation.Version, ct);
        if (olderVersion == null || newerVersion == null ||
            !System.IO.File.Exists(storage.Full(olderVersion.PackagePath)) ||
            !System.IO.File.Exists(storage.Full(newerVersion.PackagePath)))
            return Conflict(new { error = "That version is no longer available. Download the full package.", fullRefresh = true });

        // Caso más común (la app está una versión atrás): se sirve el delta que ya se generó al publicar.
        if (since == translation.Version - 1 && newerVersion.DeltaPath != null)
        {
            var storedDelta = storage.Full(newerVersion.DeltaPath);
            if (System.IO.File.Exists(storedDelta))
            {
                var storedBytes = await System.IO.File.ReadAllBytesAsync(storedDelta, ct);
                var storedChecksum = Convert.ToHexString(SHA256.HashData(storedBytes)).ToLowerInvariant();
                return await SendHeldAsync(DownloadLane.Package, ct, () =>
                    Task.FromResult<IActionResult>(DeltaFile(translation.Code, since, translation.Version, storedBytes, storedChecksum)));
            }
        }

        var olderPath = storage.Full(olderVersion.PackagePath);
        var newerPath = storage.Full(newerVersion.PackagePath);
        DeltaPayload payload;
        try
        {
            payload = await deltas.GetAsync($"{id}:{since}:{translation.Version}", async _ =>
            {
                var older = await PackageFiles.ReadAsync<BiblePackage>(olderPath, CancellationToken.None);
                var newer = await PackageFiles.ReadAsync<BiblePackage>(newerPath, CancellationToken.None);
                if (!PackageDiffer.SameOriginalMetadata(older, newer))
                    throw new AppException(409, "The original-text metadata changed. Download the full package.");
                var bytes = PackageFiles.Gzip(PackageDiffer.Diff(older, newer));
                var checksum = Convert.ToHexString(SHA256.HashData(bytes)).ToLowerInvariant();
                return new DeltaPayload(bytes, checksum);
            }, ct);
        }
        catch (DownloadRejectedException ex)
        {
            return Busy(ex.Reason, ex.RetryAfterSeconds);
        }
        catch (AppException ex) when (ex.Status == 409)
        {
            return Conflict(new { error = ex.Message, fullRefresh = true });
        }

        if (NotModified(payload.Checksum))
            return StatusCode(StatusCodes.Status304NotModified);

        return await SendHeldAsync(DownloadLane.Package, ct, () =>
            Task.FromResult<IActionResult>(DeltaFile(translation.Code, since, translation.Version, payload.Bytes, payload.Checksum)));
    }

    private IActionResult DeltaFile(string code, int since, int to, byte[] bytes, string? checksum = null)
    {
        checksum ??= Convert.ToHexString(SHA256.HashData(bytes)).ToLowerInvariant();
        if (NotModified(checksum))
            return StatusCode(StatusCodes.Status304NotModified);
        Response.Headers.ETag = Quote(checksum);
        Response.Headers["X-Checksum-Sha256"] = checksum;
        return File(bytes, "application/gzip", $"{code}-delta-{since}-{to}.json.gz");
    }

    [HttpGet("books")]
    public async Task<IActionResult> Books(CancellationToken ct)
    {
        var books = await db.Books.AsNoTracking().OrderBy(b => b.Number).Select(b => new
        {
            b.Id, b.Number, b.Testament, b.Abbreviation, b.NameEn, b.NameKo, b.ChaptersCount
        }).ToListAsync(ct);
        var fingerprint = string.Join('|', books.Select(b => $"{b.Id}:{b.NameKo}:{b.ChaptersCount}"));
        if (NotModified(fingerprint))
            return StatusCode(StatusCodes.Status304NotModified);
        return Ok(books);
    }

    [HttpGet("app/config")]
    public async Task<IActionResult> Config(CancellationToken ct)
    {
        var rows = await db.AppSettings.AsNoTracking().ToDictionaryAsync(s => s.Key, s => s.Value, ct);
        string Value(string key) => rows.TryGetValue(key, out var value) ? value : "";
        return Ok(new
        {
            minAppVersion = Value(SettingKeys.MinAppVersion),
            forceUpdateMessage = Value(SettingKeys.ForceUpdateMessage),
            apiBaseUrl = Value(SettingKeys.ApiBaseUrl),
            termsUrl = Value(SettingKeys.TermsUrl),
            privacyUrl = string.IsNullOrWhiteSpace(Value(SettingKeys.PrivacyUrl)) ? "https://biblek.siteapps.net/privacy" : Value(SettingKeys.PrivacyUrl)
        });
    }

    [HttpPost("devices")]
    public async Task<IActionResult> Devices([FromBody] DeviceRequest request, CancellationToken ct)
    {
        var token = request.Token?.Trim() ?? "";
        var platform = request.Platform?.Trim().ToLowerInvariant() ?? "";
        if (token.Length is < 10 or > 4096)
            return BadRequest(new { error = "Invalid device token." });
        if (platform is not ("android" or "ios"))
            return BadRequest(new { error = "Platform must be android or ios." });

        var now = DateTime.UtcNow;
        var device = await db.DeviceTokens.FirstOrDefaultAsync(d => d.Token == token, ct);
        if (device == null)
        {
            device = new DeviceToken { Token = token, CreatedAt = now };
            db.DeviceTokens.Add(device);
        }

        device.Platform = platform;
        device.AppVersion = string.IsNullOrWhiteSpace(request.AppVersion) ? null : request.AppVersion.Trim();
        device.Locale = string.IsNullOrWhiteSpace(request.Locale) ? null : request.Locale.Trim();
        device.LastSeenAt = now;
        await db.SaveChangesAsync(ct);
        return Ok(new { device.Id, device.Platform, device.LastSeenAt });
    }

    private async Task<ContentVersion?> CurrentAsync(int translationId, CancellationToken ct)
    {
        var version = await db.Translations.AsNoTracking()
            .Where(t => t.Id == translationId)
            .Select(t => t.Version)
            .FirstAsync(ct);
        return await db.ContentVersions.AsNoTracking()
            .FirstOrDefaultAsync(v => v.TranslationId == translationId && v.Version == version, ct);
    }

    private bool NotModified(string fingerprint)
    {
        var checksum = fingerprint.Length == 64 && fingerprint.All(Uri.IsHexDigit)
            ? fingerprint
            : Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(fingerprint))).ToLowerInvariant();
        Response.Headers.ETag = Quote(checksum);
        foreach (var value in Request.Headers.IfNoneMatch)
        {
            var tag = value?.Trim().Trim('"');
            if (tag == checksum)
                return true;
        }

        return false;
    }

    private static string Quote(string checksum) => "\"" + checksum + "\"";

    private async Task<IActionResult> SendHeldAsync(DownloadLane lane, CancellationToken ct, Func<Task<IActionResult>> produce)
    {
        var admission = await downloads.EnterAsync(lane, ct);
        if (!admission.IsAdmitted)
        {
            admission.Dispose();
            return Busy(admission.Reason, admission.RetryAfterSeconds);
        }

        try
        {
            var result = await produce();
            if (result is FileResult)
                Response.RegisterForDispose(admission);
            else
                admission.Dispose();
            return result;
        }
        catch
        {
            admission.Dispose();
            throw;
        }
    }

    private IActionResult Busy(DownloadWait reason, int retryAfterSeconds)
    {
        Response.Headers.RetryAfter = retryAfterSeconds.ToString(System.Globalization.CultureInfo.InvariantCulture);
        var error = reason == DownloadWait.QueueFull
            ? "Too many downloads are waiting. Try again shortly."
            : "The download did not get a turn in time. Try again.";
        return StatusCode(StatusCodes.Status503ServiceUnavailable, new { error, retryAfter = retryAfterSeconds });
    }
}
