using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Bible.Api.Security;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed class ImportService(AppDbContext db, ChapterStore chapters, AuditService audit)
{
    public async Task<object> PreviewAsync(Stream stream, string fileName, int? translationId, CancellationToken ct)
    {
        var drafts = await ReadDraftsAsync(stream, fileName, translationId, ct);
        if (drafts.Count == 1)
            return drafts[0];

        return new DocumentDraft
        {
            FileName = string.IsNullOrWhiteSpace(fileName) ? null : Path.GetFileName(fileName),
            Chapters = drafts
        };
    }

    public async Task<List<ChapterDraft>> ReadDraftsAsync(Stream stream, string fileName, int? translationId, CancellationToken ct)
    {
        var books = await db.Books.AsNoTracking().OrderBy(b => b.Number).ToListAsync(ct);
        var rows = await db.ChapterCatalog.AsNoTracking().ToListAsync(ct);
        var catalog = rows.ToDictionary(r => (r.BookId, r.Chapter), r => r.VerseCount);
        var names = books.SelectMany(ImportDraftBuilder.Names).ToList();
        var (fileBook, _) = ImportDraftBuilder.ReadFileName(fileName);
        if (fileBook == null)
        {
            var stem = Path.GetFileNameWithoutExtension(fileName);
            if (!string.IsNullOrWhiteSpace(stem) && names.Contains(stem, StringComparer.OrdinalIgnoreCase))
                fileBook = stem;
        }

        var edition = translationId == null ? null : await db.Translations.AsNoTracking()
            .Where(t => t.Id == translationId)
            .Select(t => new { t.HasOriginalText, Language = t.Language!.Code, Automatic = AutomaticEditions.Codes.Contains(t.Code) })
            .FirstOrDefaultAsync(ct);
        var automatic = edition?.Automatic == true;
        var raws = DocxChapterParser.ParseChapters(stream, names, fileBook,
            translationOnly: edition?.HasOriginalText == false, detectOriginal: automatic);
        if (edition?.Language is "en" or "es")
        {
            foreach (var note in raws.SelectMany(raw => raw.Verses).SelectMany(verse => verse.Footnotes))
                note.Lang = TextUtil.DetectLang(note.Content, edition.Language);
        }
        var many = raws.Count > 1;
        var drafts = raws.Select(raw => ImportDraftBuilder.Build(raw, fileName, books, catalog, many,
            edition?.Language ?? "ko", !automatic && (edition?.HasOriginalText ?? true), verifyDestination: automatic)).ToList();
        if (automatic)
        {
            foreach (var draft in drafts)
                ChapterValidator.VerifyAutomaticImport(draft.Verses, draft.Errors, draft.Warnings);
            foreach (var duplicate in drafts.Where(d => d.BookId != null && d.Chapter != null)
                         .GroupBy(d => (d.BookId, d.Chapter)).Where(group => group.Count() > 1))
            {
                foreach (var draft in duplicate)
                    draft.Errors.Add($"El capítulo {draft.Chapter} del mismo libro aparece más de una vez en este archivo.");
            }
        }
        if (translationId == null)
            return drafts;

        var existing = await db.Verses.AsNoTracking()
            .Where(v => v.TranslationId == translationId)
            .Select(v => new { v.BookId, v.Chapter })
            .Distinct()
            .ToListAsync(ct);
        var present = existing.Select(v => (v.BookId, v.Chapter)).ToHashSet();
        foreach (var draft in drafts)
        {
            if (draft.BookId != null && draft.Chapter != null)
                draft.ChapterExists = present.Contains((draft.BookId.Value, draft.Chapter.Value));
        }

        return drafts;
    }

    public async Task<ImportSaveResult> ValidateAsync(ImportCommitRequest request, CancellationToken ct)
    {
        var result = new ImportSaveResult
        {
            BookId = request.BookId,
            Chapter = request.Chapter,
            Verses = request.Verses ?? []
        };
        foreach (var verse in result.Verses)
            VerseNormalizer.Refresh(verse);

        var translation = await db.Translations.AsNoTracking().Include(t => t.Language)
            .FirstOrDefaultAsync(t => t.Id == request.TranslationId, ct);
        if (translation == null)
            result.Errors.Add("La traducción no existe.");

        var book = await db.Books.AsNoTracking().FirstOrDefaultAsync(b => b.Id == request.BookId, ct);
        if (book == null)
            result.Errors.Add("El libro no existe.");
        else if (request.Chapter < 1 || request.Chapter > book.ChaptersCount)
            result.Errors.Add($"El capítulo {request.Chapter} está fuera de rango para {book.NameKo}.");

        int? expected = null;
        if (book != null)
        {
            expected = await db.ChapterCatalog.AsNoTracking()
                .Where(c => c.BookId == book.Id && c.Chapter == request.Chapter)
                .Select(c => (int?)c.VerseCount)
                .FirstOrDefaultAsync(ct);
        }

        result.ExpectedVerses = expected;
        var automatic = translation != null && AutomaticEditions.Codes.Contains(translation.Code);
        ChapterValidator.Apply(result.Verses, expected, result.Errors, result.Warnings,
            translation?.Language?.Code, !automatic && (translation?.HasOriginalText ?? true), allowIncomplete: automatic);
        if (automatic)
            ChapterValidator.VerifyAutomaticImport(result.Verses, result.Errors, result.Warnings);
        if (translation != null && book != null && result.Errors.All(e => !e.Contains("fuera de rango", StringComparison.Ordinal)))
        {
            result.ChapterExists = await db.Verses.AnyAsync(v =>
                v.TranslationId == request.TranslationId && v.BookId == request.BookId && v.Chapter == request.Chapter, ct);
        }

        var mode = NormalizeMode(request.Mode);
        if (mode == "merge")
        {
            var starts = result.Verses.Select(v => v.Number).ToHashSet();
            var retained = await db.Verses.AsNoTracking().Where(v => v.TranslationId == request.TranslationId &&
                v.BookId == request.BookId && v.Chapter == request.Chapter && !starts.Contains(v.Number))
                .Select(v => new { v.Number, v.VerseEnd }).ToListAsync(ct);
            foreach (var incoming in result.Verses)
                if (retained.Any(v => v.Number <= Math.Max(incoming.Number, incoming.VerseEnd) &&
                    Math.Max(v.Number,v.VerseEnd) >= incoming.Number))
                    result.Errors.Add($"El rango del versículo {incoming.Number} se superpone con contenido existente.");
        }
        if (mode == null)
            result.Errors.Add("El modo debe ser replace, skip o merge.");

        result.VersesCount = result.Verses.Count;
        result.FootnotesCount = result.Verses.Sum(v => v.Footnotes.Count);
        result.CanSave = result.Errors.Count == 0;
        return result;
    }

    public async Task<ImportSaveResult> CommitAsync(ImportCommitRequest request, int userId, int? jobId, CancellationToken ct, bool recordJob = true)
    {
        var result = await ValidateAsync(request, ct);
        var mode = NormalizeMode(request.Mode) ?? "replace";
        if (!result.CanSave)
        {
            result.Status = "failed";
            if (recordJob)
                result.JobId = await SaveJobAsync(jobId, request, userId, "failed", 100, result, ct);
            return result;
        }

        await using var tx = await db.Database.BeginTransactionAsync(ct);
        var existing = await chapters.LoadAsync(request.TranslationId, request.BookId, request.Chapter, ct);
        if (existing.Count > 0 && mode == "skip")
        {
            result.Saved = true;
            result.Status = "skipped";
            if (recordJob)
                result.JobId = await SaveJobAsync(jobId, request, userId, "skipped", 100, result, ct);
            await tx.CommitAsync(ct);
            return result;
        }

        // Re-uploading an identical Word does not create a new content version.
        // RedText is included in Same(), so color-only corrections still publish.
        if ((mode == "merge" || existing.Count == result.Verses.Count) && result.Verses.All(source => existing.Any(v => v.Number == source.Number && ChapterStore.Same(v, source))))
        {
            result.Saved = true; result.Status = "skipped";
            if (recordJob) result.JobId = await SaveJobAsync(jobId, request, userId, "skipped", 100, result, ct);
            await tx.CommitAsync(ct);
            return result;
        }

        var before = existing.Select(ChapterStore.Snap).ToList();
        if (mode == "merge" && existing.Count > 0)
        {
            var map = existing.ToDictionary(v => v.Number);
            foreach (var source in result.Verses)
            {
                if (!map.TryGetValue(source.Number, out var current))
                {
                    db.Verses.Add(ChapterStore.Create(request.TranslationId, request.BookId, request.Chapter, source));
                    continue;
                }

                if (ChapterStore.Same(current, source))
                    continue;

                db.Footnotes.RemoveRange(current.Footnotes);
                ChapterStore.Apply(current, source);
            }
        }
        else
        {
            db.Verses.RemoveRange(existing);
            await db.SaveChangesAsync(ct);
            foreach (var source in result.Verses)
                db.Verses.Add(ChapterStore.Create(request.TranslationId, request.BookId, request.Chapter, source));
        }

        await chapters.TouchDraftAsync(request.TranslationId, ct);
        audit.Add(userId, "import", $"{request.TranslationId}:{request.BookId}:{request.Chapter}", mode, before, result.Verses);
        result.Saved = true;
        result.Status = "completed";
        if (recordJob)
            result.JobId = await SaveJobAsync(jobId, request, userId, "completed", 100, result, ct);
        await db.SaveChangesAsync(ct);
        await tx.CommitAsync(ct);
        return result;
    }

    private async Task<int> SaveJobAsync(
        int? jobId,
        ImportCommitRequest request,
        int userId,
        string status,
        int progress,
        ImportSaveResult result,
        CancellationToken ct)
    {
        ImportJob job;
        if (jobId == null)
        {
            job = new ImportJob
            {
                FileName = string.IsNullOrWhiteSpace(request.FileName) ? "manual" : request.FileName,
                CreatedAt = DateTime.UtcNow,
                UserId = userId
            };
            db.ImportJobs.Add(job);
        }
        else
        {
            job = await db.ImportJobs.FirstAsync(j => j.Id == jobId, ct);
        }

        job.TranslationId = request.TranslationId;
        job.BookId = request.BookId;
        job.Chapter = request.Chapter;
        job.Mode = NormalizeMode(request.Mode) ?? request.Mode;
        job.Status = status;
        job.Progress = progress;
        job.VersesCount = result.VersesCount;
        job.FootnotesCount = result.FootnotesCount;
        job.WarningsJson = JsonSerializer.Serialize(result.Warnings, JsonDefaults.Options);
        job.ErrorsJson = JsonSerializer.Serialize(result.Errors, JsonDefaults.Options);
        job.CompletedAt = status is "queued" or "running" ? null : DateTime.UtcNow;
        await db.SaveChangesAsync(ct);
        return job.Id;
    }

    public static string? NormalizeMode(string? mode)
    {
        var value = (mode ?? "replace").Trim().ToLowerInvariant();
        return value is "replace" or "skip" or "merge" ? value : null;
    }
}
