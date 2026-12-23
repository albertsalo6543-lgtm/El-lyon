using Bible.Api.Domain;
using Microsoft.AspNetCore.Identity;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Data;

public static class DbSeeder
{
    public const string InitialUser = "admin";

    /// <summary>Solo se usa en Development si no se definió Seed:AdminPassword.</summary>
    public const string DevelopmentPassword = "Admin123!";

    /// <summary>
    /// Crea catálogos y, si la base no tiene usuarios, el administrador inicial con la contraseña indicada.
    /// Ese administrador debe cambiar la contraseña en su primer ingreso.
    /// </summary>
    public static async Task<bool> SeedAsync(AppDbContext db, PasswordHasher<UserAccount> hasher, string initialPassword, CancellationToken ct = default)
    {
        if (Canon.ExpectedVerses(41, 10) != 52)
            throw new InvalidOperationException("El catálogo de Marcos 10 debe tener 52 versículos.");

        if (!await db.Roles.AnyAsync(ct))
        {
            db.Roles.AddRange(
                new Role { Code = Roles.Admin, Name = "Administrador" },
                new Role { Code = Roles.Editor, Name = "Editor" },
                new Role { Code = Roles.Reviewer, Name = "Revisor" },
                new Role { Code = Roles.Reader, Name = "Solo lectura" });
            await db.SaveChangesAsync(ct);
        }

        if (!await db.Languages.AnyAsync(l => l.Code == "ko", ct))
        {
            db.Languages.Add(new Language
            {
                Code = "ko",
                Name = "Coreano",
                NativeName = "한국어",
                TextDirection = "ltr",
                IsActive = true
            });
        }

        if (!await db.Languages.AnyAsync(l => l.Code == "en", ct))
        {
            db.Languages.Add(new Language
            {
                Code = "en",
                Name = "Inglés",
                NativeName = "English",
                TextDirection = "ltr",
                IsActive = true
            });
        }

        if (!await db.Languages.AnyAsync(l => l.Code == "es", ct))
        {
            db.Languages.Add(new Language
            {
                Code = "es",
                Name = "Español",
                NativeName = "Español",
                TextDirection = "ltr",
                IsActive = true
            });
        }

        await db.SaveChangesAsync(ct);

        if (!await db.Books.AnyAsync(ct))
        {
            if (Canon.Books.Length != Canon.VerseCounts.Length)
                throw new InvalidOperationException("El canon y la versificación no coinciden.");

            for (var i = 0; i < Canon.Books.Length; i++)
            {
                var book = Canon.Books[i];
                db.Books.Add(new Book
                {
                    Number = book.Number,
                    Testament = book.Testament,
                    Abbreviation = book.Abbreviation,
                    NameEn = book.NameEn,
                    NameKo = book.NameKo,
                    ChaptersCount = Canon.VerseCounts[i].Length
                });
            }

            await db.SaveChangesAsync(ct);
            var ids = await db.Books.AsNoTracking().ToDictionaryAsync(b => b.Number, b => b.Id, ct);
            for (var i = 0; i < Canon.Books.Length; i++)
            {
                var bookId = ids[Canon.Books[i].Number];
                var counts = Canon.VerseCounts[i];
                for (var chapter = 0; chapter < counts.Length; chapter++)
                {
                    db.ChapterCatalog.Add(new ChapterCatalog
                    {
                        BookId = bookId,
                        Chapter = chapter + 1,
                        VerseCount = counts[chapter]
                    });
                }
            }

            await db.SaveChangesAsync(ct);
        }

        var defaults = new Dictionary<string, string>
        {
            [SettingKeys.MinAppVersion] = "1.0.0",
            [SettingKeys.ForceUpdateMessage] = "Please update the app to continue. / 앱을 업데이트해야 계속할 수 있습니다.",
            [SettingKeys.ApiBaseUrl] = "",
            [SettingKeys.TermsUrl] = "",
            [SettingKeys.PrivacyUrl] = "",
            [SettingKeys.FcmServiceAccount] = ""
        };
        var existing = await db.AppSettings.Select(s => s.Key).ToListAsync(ct);
        foreach (var pair in defaults)
        {
            if (!existing.Contains(pair.Key))
                db.AppSettings.Add(new AppSetting { Key = pair.Key, Value = pair.Value });
        }

        // El API heredado de FCM (clave de servidor) ya no existe: se borra la clave y se oculta en la auditoría.
        var legacy = await db.AppSettings.FirstOrDefaultAsync(s => s.Key == SettingKeys.LegacyFcmServerKey, ct);
        if (legacy != null)
            db.AppSettings.Remove(legacy);
        var leakedAudit = await db.AuditLogs
            .Where(a => a.EntityType == "setting" && (a.EntityId == SettingKeys.LegacyFcmServerKey || a.EntityId == SettingKeys.FcmServiceAccount))
            .ToListAsync(ct);
        foreach (var row in leakedAudit)
        {
            if (row.BeforeJson != null && !row.BeforeJson.Contains(Controllers.AdminController.HiddenSecret))
                row.BeforeJson = System.Text.Json.JsonSerializer.Serialize(new AppSetting { Key = row.EntityId, Value = Controllers.AdminController.HiddenSecret }, Services.JsonDefaults.Options);
            if (row.AfterJson != null && !row.AfterJson.Contains(Controllers.AdminController.HiddenSecret))
                row.AfterJson = System.Text.Json.JsonSerializer.Serialize(new AppSetting { Key = row.EntityId, Value = Controllers.AdminController.HiddenSecret }, Services.JsonDefaults.Options);
        }

        // Instalaciones anteriores creaban "admin" con una contraseña fija y pública:
        // quien todavía la use deberá cambiarla en el próximo ingreso.
        var activeUsers = await db.Users.Where(u => u.IsActive && !u.MustChangePassword).ToListAsync(ct);
        foreach (var user in activeUsers)
        {
            if (hasher.VerifyHashedPassword(user, user.PasswordHash, DevelopmentPassword) != PasswordVerificationResult.Failed)
                user.MustChangePassword = true;
        }

        var createdAdmin = false;
        if (!await db.Users.AnyAsync(ct))
        {
            var admin = new UserAccount
            {
                Username = InitialUser,
                Email = "admin@bible.local",
                Role = Roles.Admin,
                IsActive = true,
                MustChangePassword = true,
                CreatedAt = DateTime.UtcNow
            };
            admin.PasswordHash = hasher.HashPassword(admin, initialPassword);
            db.Users.Add(admin);
            createdAdmin = true;
        }

        await db.SaveChangesAsync(ct);
        return createdAdmin;
    }
}
