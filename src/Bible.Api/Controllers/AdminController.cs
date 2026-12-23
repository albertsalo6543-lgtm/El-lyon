using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Security;
using Bible.Api.Services;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Identity;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Controllers;

public sealed class LanguageRequest
{
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
    public string NativeName { get; set; } = "";
    public string TextDirection { get; set; } = "ltr";
    public bool IsActive { get; set; } = true;
}

public sealed class BookRequest
{
    public string NameEn { get; set; } = "";
    public string NameKo { get; set; } = "";
    public string Abbreviation { get; set; } = "";
    public string Testament { get; set; } = "OT";
    public int ChaptersCount { get; set; }
}

public sealed class UserRequest
{
    public string Username { get; set; } = "";
    public string Email { get; set; } = "";
    public string? Password { get; set; }
    public string Role { get; set; } = Roles.Reader;
    public bool IsActive { get; set; } = true;
}

[ApiController]
[Authorize]
[Route("api/admin")]
public sealed class AdminController(
    AppDbContext db,
    AuditService audit,
    NotificationService notifications,
    FcmCredentialStore fcmCredentials,
    PasswordHasher<UserAccount> hasher) : ControllerBase
{
    [HttpGet("dashboard")]
    public async Task<IActionResult> Dashboard(CancellationToken ct)
    {
        var since = DateTime.UtcNow.AddDays(-30);
        var last = await db.ContentVersions.AsNoTracking()
            .OrderByDescending(v => v.CreatedAt)
            .Select(v => new
            {
                v.TranslationId,
                v.Version,
                v.CreatedAt,
                v.DownloadCount,
                code = v.Translation!.Code,
                name = v.Translation.Name
            })
            .FirstOrDefaultAsync(ct);
        var downloads = await db.ContentVersions.AsNoTracking()
            .OrderByDescending(v => v.CreatedAt)
            .Take(8)
            .Select(v => new { code = v.Translation!.Code, v.Version, v.DownloadCount, v.CreatedAt })
            .ToListAsync(ct);

        return Ok(new
        {
            translations = await db.Translations.CountAsync(ct),
            languages = await db.Languages.CountAsync(l => l.IsActive, ct),
            verses = await db.Verses.CountAsync(ct),
            lastPublished = last,
            downloads,
            activeDevices = await db.DeviceTokens.CountAsync(d => d.LastSeenAt >= since, ct)
        });
    }

    [HttpGet("languages")]
    public async Task<IActionResult> Languages(CancellationToken ct) =>
        Ok(await db.Languages.AsNoTracking().OrderBy(l => l.Code).ToListAsync(ct));

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("languages")]
    public async Task<IActionResult> CreateLanguage([FromBody] LanguageRequest request, CancellationToken ct)
    {
        var error = ValidateLanguage(request, out var code, out var direction);
        if (error != null)
            return BadRequest(new { error });
        if (await db.Languages.AnyAsync(l => l.Code == code, ct))
            return Conflict(new { error = "Ese código de idioma ya existe." });

        var language = new Language
        {
            Code = code,
            Name = request.Name.Trim(),
            NativeName = request.NativeName.Trim(),
            TextDirection = direction,
            IsActive = request.IsActive
        };
        db.Languages.Add(language);
        await db.SaveChangesAsync(ct);
        audit.Add(CurrentUser.Id(User), "language", language.Id.ToString(), "create", null, LanguageSnap(language));
        await db.SaveChangesAsync(ct);
        return Ok(language);
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPut("languages/{id:int}")]
    public async Task<IActionResult> UpdateLanguage(int id, [FromBody] LanguageRequest request, CancellationToken ct)
    {
        var language = await db.Languages.FirstOrDefaultAsync(l => l.Id == id, ct);
        if (language == null)
            return NotFound(new { error = "El idioma no existe." });
        var error = ValidateLanguage(request, out var code, out var direction);
        if (error != null)
            return BadRequest(new { error });
        if (await db.Languages.AnyAsync(l => l.Code == code && l.Id != id, ct))
            return Conflict(new { error = "Ese código de idioma ya existe." });

        var before = LanguageSnap(language);
        language.Code = code;
        language.Name = request.Name.Trim();
        language.NativeName = request.NativeName.Trim();
        language.TextDirection = direction;
        language.IsActive = request.IsActive;
        audit.Add(CurrentUser.Id(User), "language", language.Id.ToString(), "update", before, LanguageSnap(language));
        await db.SaveChangesAsync(ct);
        return Ok(language);
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpDelete("languages/{id:int}")]
    public async Task<IActionResult> DeleteLanguage(int id, CancellationToken ct)
    {
        var language = await db.Languages.FirstOrDefaultAsync(l => l.Id == id, ct);
        if (language == null)
            return NotFound(new { error = "El idioma no existe." });
        if (await db.Translations.AnyAsync(t => t.LanguageId == id, ct))
            return Conflict(new { error = "Hay traducciones que usan este idioma." });
        audit.Add(CurrentUser.Id(User), "language", id.ToString(), "delete", LanguageSnap(language), null);
        db.Languages.Remove(language);
        await db.SaveChangesAsync(ct);
        return NoContent();
    }

    [HttpGet("books")]
    public async Task<IActionResult> Books(CancellationToken ct) =>
        Ok(await db.Books.AsNoTracking().OrderBy(b => b.Number).ToListAsync(ct));

    [HttpGet("books/{id:int}/chapters")]
    public async Task<IActionResult> Chapters(int id, CancellationToken ct)
    {
        if (!await db.Books.AnyAsync(b => b.Id == id, ct))
            return NotFound(new { error = "El libro no existe." });
        var chapters = await db.ChapterCatalog.AsNoTracking()
            .Where(c => c.BookId == id)
            .OrderBy(c => c.Chapter)
            .Select(c => new { c.Chapter, c.VerseCount })
            .ToListAsync(ct);
        return Ok(chapters);
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpPut("books/{id:int}")]
    public async Task<IActionResult> UpdateBook(int id, [FromBody] BookRequest request, CancellationToken ct)
    {
        var book = await db.Books.FirstOrDefaultAsync(b => b.Id == id, ct);
        if (book == null)
            return NotFound(new { error = "El libro no existe." });
        var testament = request.Testament?.Trim().ToUpperInvariant();
        if (testament is not ("OT" or "NT"))
            return BadRequest(new { error = "El testamento debe ser OT o NT." });
        if (string.IsNullOrWhiteSpace(request.NameKo) || string.IsNullOrWhiteSpace(request.NameEn))
            return BadRequest(new { error = "El libro necesita nombre en coreano y en inglés." });
        if (request.ChaptersCount is < 1 or > 200)
            return BadRequest(new { error = "El número de capítulos debe estar entre 1 y 200." });
        if (await db.Books.AnyAsync(b => b.NameKo == request.NameKo.Trim() && b.Id != id, ct))
            return Conflict(new { error = "Ya existe un libro con ese nombre coreano." });

        var before = BookSnap(book);
        book.NameEn = request.NameEn.Trim();
        book.NameKo = request.NameKo.Trim();
        book.Abbreviation = request.Abbreviation.Trim();
        book.Testament = testament;
        book.ChaptersCount = request.ChaptersCount;
        audit.Add(CurrentUser.Id(User), "book", book.Id.ToString(), "update", before, BookSnap(book));
        await db.SaveChangesAsync(ct);
        return Ok(book);
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpGet("users")]
    public async Task<IActionResult> Users(CancellationToken ct) =>
        Ok(await db.Users.AsNoTracking()
            .OrderBy(u => u.Username)
            .Select(u => new { u.Id, u.Username, u.Email, u.Role, u.IsActive, u.LockoutEnd, u.CreatedAt, u.LastActivityAt })
            .ToListAsync(ct));

    [Authorize(Roles = Roles.Admin)]
    [HttpPost("users")]
    public async Task<IActionResult> CreateUser([FromBody] UserRequest request, CancellationToken ct)
    {
        var usernameError = AuthService.ValidateUsername(request.Username);
        if (usernameError != null)
            return BadRequest(new { error = usernameError });
        var passwordError = AuthService.ValidatePassword(request.Password);
        if (passwordError != null)
            return BadRequest(new { error = passwordError });
        if (!Roles.All.Contains(request.Role))
            return BadRequest(new { error = "Rol inválido." });
        var username = request.Username.Trim().ToLowerInvariant();
        if (await db.Users.AnyAsync(u => u.Username == username, ct))
            return Conflict(new { error = "Ese usuario ya existe." });

        var user = new UserAccount
        {
            Username = username,
            Email = request.Email.Trim(),
            Role = request.Role,
            IsActive = request.IsActive,
            CreatedAt = DateTime.UtcNow
        };
        user.PasswordHash = hasher.HashPassword(user, request.Password!);
        db.Users.Add(user);
        await db.SaveChangesAsync(ct);
        audit.Add(CurrentUser.Id(User), "user", user.Id.ToString(), "create", null, new { user.Username, user.Email, user.Role, user.IsActive });
        await db.SaveChangesAsync(ct);
        return Ok(new { user.Id, user.Username, user.Email, user.Role, user.IsActive });
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpPut("users/{id:int}")]
    public async Task<IActionResult> UpdateUser(int id, [FromBody] UserRequest request, CancellationToken ct)
    {
        var user = await db.Users.FirstOrDefaultAsync(u => u.Id == id, ct);
        if (user == null)
            return NotFound(new { error = "El usuario no existe." });
        if (!Roles.All.Contains(request.Role))
            return BadRequest(new { error = "Rol inválido." });
        if (user.Id == CurrentUser.Id(User) && (!request.IsActive || request.Role != Roles.Admin))
            return BadRequest(new { error = "No puede quitarse el acceso de administrador." });
        if (user.Role == Roles.Admin && request.Role != Roles.Admin)
        {
            var admins = await db.Users.CountAsync(u => u.IsActive && u.Role == Roles.Admin && u.Id != user.Id, ct);
            if (admins == 0)
                return BadRequest(new { error = "Debe quedar al menos un administrador activo." });
        }

        if (!string.IsNullOrWhiteSpace(request.Password))
        {
            var passwordError = AuthService.ValidatePassword(request.Password);
            if (passwordError != null)
                return BadRequest(new { error = passwordError });
            user.PasswordHash = hasher.HashPassword(user, request.Password);
        }

        var before = new { user.Email, user.Role, user.IsActive };
        user.Email = request.Email.Trim();
        user.Role = request.Role;
        user.IsActive = request.IsActive;
        if (request.IsActive)
            user.LockoutEnd = null;
        audit.Add(CurrentUser.Id(User), "user", user.Id.ToString(), "update", before, new { user.Email, user.Role, user.IsActive });
        await db.SaveChangesAsync(ct);
        return Ok(new { user.Id, user.Username, user.Email, user.Role, user.IsActive });
    }

    [HttpGet("settings")]
    public async Task<IActionResult> Settings(CancellationToken ct)
    {
        var rows = await db.AppSettings.AsNoTracking().ToListAsync(ct);
        var admin = CurrentUser.Role(User) == Roles.Admin;
        var values = new Dictionary<string, string?>();
        foreach (var row in rows)
        {
            if (row.Key is SettingKeys.FcmServiceAccount or SettingKeys.LegacyFcmServerKey)
                continue;
            values[row.Key] = row.Value;
        }

        var stored = rows.FirstOrDefault(r => r.Key == SettingKeys.FcmServiceAccount)?.Value;
        values["fcmConfigured"] = string.IsNullOrWhiteSpace(stored) ? "false" : "true";
        if (admin && !string.IsNullOrWhiteSpace(stored))
        {
            try
            {
                var account = await fcmCredentials.LoadAsync(ct);
                values["fcmProjectId"] = account?.ProjectId;
                values["fcmClientEmail"] = account?.ClientEmail;
            }
            catch (AppException ex)
            {
                values["fcmError"] = ex.Message;
            }
        }

        return Ok(values);
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpPut("settings")]
    public async Task<IActionResult> UpdateSettings([FromBody] Dictionary<string, string?> values, CancellationToken ct)
    {
        foreach (var pair in values)
        {
            if (!SettingKeys.All.Contains(pair.Key))
                return BadRequest(new { error = $"La clave {pair.Key} no es configurable." });
        }

        if (values.TryGetValue(SettingKeys.PrivacyContact, out var email) && !string.IsNullOrWhiteSpace(email)
            && (!System.Net.Mail.MailAddress.TryCreate(email.Trim(), out var address) || address.Address != email.Trim()))
            return BadRequest(new { error = "Ingresá un correo de privacidad válido." });

        foreach (var key in SettingKeys.All)
        {
            if (!values.TryGetValue(key, out var value) || value == null)
                continue;

            var setting = await db.AppSettings.FirstOrDefaultAsync(s => s.Key == key, ct);
            if (setting == null)
            {
                setting = new AppSetting { Key = key };
                db.AppSettings.Add(setting);
            }

            if (key == SettingKeys.FcmServiceAccount)
            {
                // La credencial nunca se guarda en claro ni aparece en la auditoría.
                var hadValue = !string.IsNullOrWhiteSpace(setting.Value);
                string description;
                if (string.IsNullOrWhiteSpace(value))
                {
                    setting.Value = "";
                    description = "";
                }
                else
                {
                    var account = FcmServiceAccount.Parse(value.Trim());
                    setting.Value = fcmCredentials.Protect(value.Trim());
                    description = $"{HiddenSecret} {account.ProjectId} / {account.ClientEmail}";
                }

                audit.Add(CurrentUser.Id(User), "setting", key, "update",
                    new AppSetting { Key = key, Value = hadValue ? HiddenSecret : "" },
                    new AppSetting { Key = key, Value = description });
                continue;
            }

            var before = new AppSetting { Key = key, Value = setting.Value };
            setting.Value = value.Trim();
            audit.Add(CurrentUser.Id(User), "setting", key, "update", before, new AppSetting { Key = key, Value = setting.Value });
        }

        await db.SaveChangesAsync(ct);
        return await Settings(ct);
    }

    public const string HiddenSecret = "[credencial oculta]";

    [HttpGet("audit")]
    public async Task<IActionResult> Audit([FromQuery] int take = 100, CancellationToken ct = default)
    {
        take = Math.Clamp(take, 1, 500);
        var rows = await db.AuditLogs.AsNoTracking()
            .OrderByDescending(a => a.Id)
            .Take(take)
            .Select(a => new
            {
                a.Id,
                a.UserId,
                username = a.User != null ? a.User.Username : null,
                a.EntityType,
                a.EntityId,
                a.Action,
                a.BeforeJson,
                a.AfterJson,
                a.CreatedAt
            })
            .ToListAsync(ct);
        return Ok(rows);
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpPost("audit/{id:int}/revert")]
    public async Task<IActionResult> Revert(int id, CancellationToken ct)
    {
        await audit.RevertAsync(id, CurrentUser.Id(User), ct);
        return NoContent();
    }

    [Authorize(Roles = Roles.Publishers)]
    [HttpGet("notifications")]
    public async Task<IActionResult> Notifications(CancellationToken ct) =>
        Ok(await db.PushNotifications.AsNoTracking().OrderByDescending(n => n.Id).Take(50).ToListAsync(ct));

    [Authorize(Roles = Roles.Publishers)]
    [HttpPost("notifications")]
    public async Task<IActionResult> SendNotification([FromBody] NotificationRequest request, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(request.Title) || string.IsNullOrWhiteSpace(request.Body))
            return BadRequest(new { error = "El aviso necesita título y mensaje." });
        var note = await notifications.SendAsync(CurrentUser.Id(User), request.Title, request.Body, ct);
        return Ok(note);
    }

    private static string? ValidateLanguage(LanguageRequest request, out string code, out string direction)
    {
        code = (request.Code ?? "").Trim().ToLowerInvariant();
        direction = (request.TextDirection ?? "ltr").Trim().ToLowerInvariant();
        if (code.Length is < 2 or > 16)
            return "El código de idioma debe tener entre 2 y 16 caracteres.";
        if (string.IsNullOrWhiteSpace(request.Name) || string.IsNullOrWhiteSpace(request.NativeName))
            return "Indique el nombre y el nombre nativo.";
        if (direction is not ("ltr" or "rtl"))
            return "La dirección debe ser ltr o rtl.";
        return null;
    }

    private static object LanguageSnap(Language language) => new
    {
        language.Name,
        language.NativeName,
        language.TextDirection,
        language.IsActive
    };

    private static object BookSnap(Book book) => new
    {
        book.NameEn,
        book.NameKo,
        book.Abbreviation,
        book.Testament,
        book.ChaptersCount
    };
}

public sealed class NotificationRequest
{
    public string Title { get; set; } = "";
    public string Body { get; set; } = "";
}
