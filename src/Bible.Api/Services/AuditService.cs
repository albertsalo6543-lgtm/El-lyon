using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Bible.Api.Security;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed class AuditService(AppDbContext db, ChapterStore chapters)
{
    public void Add(int? userId, string entityType, string entityId, string action, object? before, object? after)
    {
        db.AuditLogs.Add(new AuditLog
        {
            UserId = userId,
            EntityType = entityType,
            EntityId = entityId,
            Action = action,
            BeforeJson = before == null ? null : JsonSerializer.Serialize(before, JsonDefaults.Options),
            AfterJson = after == null ? null : JsonSerializer.Serialize(after, JsonDefaults.Options),
            CreatedAt = DateTime.UtcNow
        });
    }

    public async Task RevertAsync(int auditId, int userId, CancellationToken ct)
    {
        var log = await db.AuditLogs.FirstOrDefaultAsync(a => a.Id == auditId, ct)
            ?? throw new AppException(404, "El registro de auditoría no existe.");

        switch (log.EntityType)
        {
            case "verse":
                await RevertVerseAsync(log, userId, ct);
                break;
            case "import":
                await RevertImportAsync(log, userId, ct);
                break;
            case "translation":
                await RevertNamedAsync<Translation>(log, userId, ct, ApplyTranslation, t => new
                {
                    t.Name, t.Abbreviation, t.License, t.Description, t.OriginalLanguage, t.HasOriginalText
                });
                break;
            case "language":
                await RevertNamedAsync<Language>(log, userId, ct, ApplyLanguage, l => new
                {
                    l.Name, l.NativeName, l.TextDirection, l.IsActive
                });
                break;
            case "book":
                await RevertNamedAsync<Book>(log, userId, ct, ApplyBook, b => new
                {
                    b.NameEn, b.NameKo, b.Abbreviation, b.Testament, b.ChaptersCount
                });
                break;
            case "setting":
                await RevertSettingAsync(log, userId, ct);
                break;
            default:
                throw new AppException(400, "Esta acción no se puede revertir.");
        }
    }

    private async Task RevertImportAsync(AuditLog log, int userId, CancellationToken ct)
    {
        var parts = log.EntityId.Split(':');
        if (parts.Length != 3 || !int.TryParse(parts[0], out var translationId) || !int.TryParse(parts[1], out var bookId) || !int.TryParse(parts[2], out var chapter))
            throw new AppException(400, "El registro de importación no se puede revertir.");

        var before = string.IsNullOrWhiteSpace(log.BeforeJson)
            ? []
            : JsonSerializer.Deserialize<List<VerseSnapshot>>(log.BeforeJson, JsonDefaults.Options) ?? [];
        var current = await chapters.LoadAsync(translationId, bookId, chapter, ct);
        await using var tx = await db.Database.BeginTransactionAsync(ct);
        db.Verses.RemoveRange(current);
        await db.SaveChangesAsync(ct);
        foreach (var snap in before.OrderBy(v => v.Number))
        {
            db.Verses.Add(ChapterStore.Create(translationId, bookId, chapter, new ParsedVerse
            {
                Number = snap.Number,
                VerseEnd = snap.VerseEnd,
                Text = snap.Text,
                OriginalText = snap.OriginalText,
                RedText = snap.RedText,
                Footnotes = snap.Footnotes
            }));
        }

        await chapters.TouchDraftAsync(translationId, ct);
        Add(userId, "import", log.EntityId, "revert", current.Select(ChapterStore.Snap).ToList(), before);
        await db.SaveChangesAsync(ct);
        await tx.CommitAsync(ct);
    }

    private async Task RevertVerseAsync(AuditLog log, int userId, CancellationToken ct)
    {
        if (log.Action == "create")
        {
            var created = Deserialize<VerseSnapshot>(log.AfterJson) ?? throw new AppException(400, "No hay datos para revertir.");
            var verse = await db.Verses.FirstOrDefaultAsync(v => v.Id == created.Id, ct);
            if (verse != null)
                db.Verses.Remove(verse);
            await chapters.TouchDraftAsync(created.TranslationId, ct);
            Add(userId, "verse", created.Id.ToString(), "revert", created, null);
            await db.SaveChangesAsync(ct);
            return;
        }

        var before = Deserialize<VerseSnapshot>(log.BeforeJson) ?? throw new AppException(400, "No hay datos para revertir.");
        var current = await db.Verses.Include(v => v.Footnotes)
            .FirstOrDefaultAsync(v => v.TranslationId == before.TranslationId && v.BookId == before.BookId && v.Chapter == before.Chapter && v.Number == before.Number, ct);
        if (current == null)
        {
            current = ChapterStore.Create(before.TranslationId, before.BookId, before.Chapter, ToParsed(before));
            db.Verses.Add(current);
        }
        else
        {
            db.Footnotes.RemoveRange(current.Footnotes);
            current.Footnotes.Clear();
            ChapterStore.Apply(current, ToParsed(before));
        }

        await chapters.TouchDraftAsync(before.TranslationId, ct);
        Add(userId, "verse", before.Id.ToString(), "revert", null, before);
        await db.SaveChangesAsync(ct);
    }

    private async Task RevertNamedAsync<T>(
        AuditLog log,
        int userId,
        CancellationToken ct,
        Action<T, JsonElement> apply,
        Func<T, object> snapshot) where T : class
    {
        if (string.IsNullOrWhiteSpace(log.BeforeJson))
            throw new AppException(400, "No hay un estado anterior para revertir.");

        if (!int.TryParse(log.EntityId, out var id))
            throw new AppException(400, "Identificador inválido.");

        var entity = await db.Set<T>().FindAsync([id], ct) ?? throw new AppException(404, "El registro ya no existe.");
        using var document = JsonDocument.Parse(log.BeforeJson);
        var beforeState = snapshot(entity);
        apply(entity, document.RootElement);
        Add(userId, log.EntityType, log.EntityId, "revert", beforeState, document.RootElement);
        await db.SaveChangesAsync(ct);
    }

    private async Task RevertSettingAsync(AuditLog log, int userId, CancellationToken ct)
    {
        var before = Deserialize<AppSetting>(log.BeforeJson) ?? throw new AppException(400, "No hay un estado anterior para revertir.");
        if (before.Key is SettingKeys.FcmServiceAccount or SettingKeys.LegacyFcmServerKey)
            throw new AppException(400, "La credencial de Firebase no se puede revertir desde la auditoría. Vuelva a cargar el JSON en Configuración.");
        var setting = await db.AppSettings.FirstOrDefaultAsync(s => s.Key == before.Key, ct)
            ?? throw new AppException(404, "La configuración ya no existe.");
        var current = setting.Value;
        setting.Value = before.Value;
        Add(userId, "setting", setting.Key, "revert", new AppSetting { Key = setting.Key, Value = current }, before);
        await db.SaveChangesAsync(ct);
    }

    private static void ApplyTranslation(Translation entity, JsonElement json)
    {
        entity.Name = json.GetProperty("name").GetString() ?? entity.Name;
        entity.Abbreviation = json.GetProperty("abbreviation").GetString() ?? entity.Abbreviation;
        entity.License = json.TryGetProperty("license", out var license) ? license.GetString() : entity.License;
        entity.Description = json.TryGetProperty("description", out var description) ? description.GetString() : entity.Description;
        entity.OriginalLanguage = json.TryGetProperty("originalLanguage", out var original) ? original.GetString() : entity.OriginalLanguage;
        if (json.TryGetProperty("hasOriginalText", out var has))
            entity.HasOriginalText = has.GetBoolean();
        entity.UpdatedAt = DateTime.UtcNow;
    }

    private static void ApplyLanguage(Language entity, JsonElement json)
    {
        entity.Name = json.GetProperty("name").GetString() ?? entity.Name;
        entity.NativeName = json.GetProperty("nativeName").GetString() ?? entity.NativeName;
        entity.TextDirection = json.GetProperty("textDirection").GetString() ?? entity.TextDirection;
        if (json.TryGetProperty("isActive", out var active))
            entity.IsActive = active.GetBoolean();
    }

    private static void ApplyBook(Book entity, JsonElement json)
    {
        entity.NameEn = json.GetProperty("nameEn").GetString() ?? entity.NameEn;
        entity.NameKo = json.GetProperty("nameKo").GetString() ?? entity.NameKo;
        entity.Abbreviation = json.GetProperty("abbreviation").GetString() ?? entity.Abbreviation;
        entity.Testament = json.GetProperty("testament").GetString() ?? entity.Testament;
        if (json.TryGetProperty("chaptersCount", out var count))
            entity.ChaptersCount = count.GetInt32();
    }

    private static ParsedVerse ToParsed(VerseSnapshot snap) => new()
    {
        Number = snap.Number,
                VerseEnd = snap.VerseEnd,
        Text = snap.Text,
        OriginalText = snap.OriginalText,
                RedText = snap.RedText,
        Footnotes = snap.Footnotes
    };

    private static T? Deserialize<T>(string? json) =>
        string.IsNullOrWhiteSpace(json) ? default : JsonSerializer.Deserialize<T>(json, JsonDefaults.Options);
}
