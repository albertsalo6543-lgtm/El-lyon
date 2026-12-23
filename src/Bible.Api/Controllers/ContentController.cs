using System.Globalization;
using System.Text;
using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Bible.Api.Security;
using Bible.Api.Services;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Controllers;

public sealed class TranslationRequest
{
    public int LanguageId { get; set; }
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
    public string? Abbreviation { get; set; }
    public string? License { get; set; }
    public string? Description { get; set; }
    public string? OriginalLanguage { get; set; }
    public bool HasOriginalText { get; set; } = true;
}

public sealed class WorkflowRequest
{
    public string Status { get; set; } = "";
}

public sealed class PublishRequest
{
    public string? Changelog { get; set; }
    public bool Notify { get; set; }
}

public sealed class VerseWriteRequest
{
    public int TranslationId { get; set; }
    public int BookId { get; set; }
    public int Chapter { get; set; }
    public int Number { get; set; }
    public int? VerseEnd { get; set; }
    public string? Text { get; set; }
    public string? OriginalText { get; set; }
    public List<ParsedFootnote>? Footnotes { get; set; }
    public List<RedTextSpan>? RedText { get; set; }
}

[ApiController]
[Authorize]
[Route("api/admin")]
public sealed class ContentController(
    AppDbContext db,
    AuditService audit,
    ChapterStore chapters,
    PublishService publish,
    ImportService imports,
    ImportQueue queue,
    FileStorage storage) : ControllerBase
{
    [HttpGet("translations")]
    public async Task<IActionResult> Translations(CancellationToken ct) =>
        Ok(await db.Translations.AsNoTracking()
            .OrderBy(t => t.Code)
            .Select(t => new
            {
                t.Id, t.LanguageId, language = t.Language!.Code, t.Code, t.Name, t.Abbreviation,
                t.License, t.Description, t.OriginalLanguage, t.HasOriginalText, t.Version,
                t.Status, t.PublishedAt, t.UpdatedAt,
                autoPublish = AutomaticEditions.Codes.Contains(t.Code)
            })
            .ToListAsync(ct));

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("translations")]
    public async Task<IActionResult> CreateTranslation([FromBody] TranslationRequest request, CancellationToken ct)
    {
        var error = await ValidateTranslation(request, null, ct);
        if (error != null)
            return BadRequest(new { error });

        var now = DateTime.UtcNow;
        var translation = MapNew(request, now);
        db.Translations.Add(translation);
        await db.SaveChangesAsync(ct);
        audit.Add(CurrentUser.Id(User), "translation", translation.Id.ToString(), "create", null, Snap(translation));
        await db.SaveChangesAsync(ct);
        return Ok(View(translation));
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPut("translations/{id:int}")]
    public async Task<IActionResult> UpdateTranslation(int id, [FromBody] TranslationRequest request, CancellationToken ct)
    {
        var translation = await db.Translations.FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "La traducción no existe." });
        var error = await ValidateTranslation(request, id, ct);
        if (error != null)
            return BadRequest(new { error });

        var before = Snap(translation);
        translation.LanguageId = request.LanguageId;
        translation.Name = request.Name.Trim();
        translation.Abbreviation = string.IsNullOrWhiteSpace(request.Abbreviation) ? translation.Code : request.Abbreviation.Trim();
        translation.License = Clean(request.License);
        translation.Description = Clean(request.Description);
        translation.OriginalLanguage = Clean(request.OriginalLanguage);
        translation.HasOriginalText = request.HasOriginalText;
        translation.UpdatedAt = DateTime.UtcNow;
        audit.Add(CurrentUser.Id(User), "translation", translation.Id.ToString(), "update", before, Snap(translation));
        await db.SaveChangesAsync(ct);
        return Ok(View(translation));
    }

    [Authorize(Roles = Roles.Admin)]
    [HttpDelete("translations/{id:int}")]
    public async Task<IActionResult> DeleteTranslation(int id, CancellationToken ct)
    {
        var translation = await db.Translations.FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "La traducción no existe." });
        if (translation.Version > 0)
            return Conflict(new { error = "La traducción ya fue publicada." });
        audit.Add(CurrentUser.Id(User), "translation", id.ToString(), "delete", Snap(translation), null);
        db.Translations.Remove(translation);
        await db.SaveChangesAsync(ct);
        return NoContent();
    }

    [HttpPost("translations/{id:int}/workflow")]
    public async Task<IActionResult> Workflow(int id, [FromBody] WorkflowRequest request, CancellationToken ct)
    {
        var translation = await db.Translations.FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "La traducción no existe." });

        var status = request.Status?.Trim().ToLowerInvariant();
        var role = CurrentUser.Role(User);
        if (status == TranslationStatuses.Review)
        {
            if (role is not (Roles.Admin or Roles.Editor or Roles.Reviewer))
                return StatusCode(403, new { error = "No tiene permiso para esta acción." });
            if (translation.Status != TranslationStatuses.Draft)
                return BadRequest(new { error = "Solo un borrador puede enviarse a revisión." });
        }
        else if (status == TranslationStatuses.Draft)
        {
            if (role is not (Roles.Admin or Roles.Reviewer))
                return StatusCode(403, new { error = "No tiene permiso para esta acción." });
        }
        else
        {
            return BadRequest(new { error = "Use la publicación para marcar una traducción como publicada." });
        }

        var before = translation.Status;
        translation.Status = status;
        translation.UpdatedAt = DateTime.UtcNow;
        audit.Add(CurrentUser.Id(User), "translation", id.ToString(), "workflow", new { status = before }, new { status });
        await db.SaveChangesAsync(ct);
        return Ok(View(translation));
    }

    [Authorize(Roles = Roles.Publishers)]
    [HttpPost("translations/{id:int}/publish")]
    public async Task<IActionResult> Publish(int id, [FromBody] PublishRequest request, CancellationToken ct) =>
        Ok(await publish.PublishAsync(id, CurrentUser.Id(User), request.Changelog, request.Notify, ct));

    [HttpGet("translations/{id:int}/export")]
    public async Task<IActionResult> Export(int id, [FromQuery] string format = "json", CancellationToken ct = default)
    {
        var translation = await db.Translations.Include(t => t.Language).FirstOrDefaultAsync(t => t.Id == id, ct);
        if (translation == null)
            return NotFound(new { error = "La traducción no existe." });

        var snapshot = await publish.BuildSnapshotAsync(translation, translation.Version, ct);
        if (format.Equals("csv", StringComparison.OrdinalIgnoreCase))
        {
            var csv = new StringBuilder();
            csv.Append('\uFEFF');
            csv.AppendLine("book_number,name_ko,chapter,verse,original_text,text,footnotes,verse_end");
            var names = snapshot.Books.ToDictionary(b => b.Id, b => b.NameKo);
            foreach (var verse in snapshot.Verses)
            {
                var notes = JsonSerializer.Serialize(verse.Footnotes, JsonDefaults.Options);
                csv.Append(verse.BookNumber.ToString(CultureInfo.InvariantCulture)).Append(',')
                    .Append(Csv(names.GetValueOrDefault(verse.BookId))).Append(',')
                    .Append(verse.Chapter).Append(',').Append(verse.Verse).Append(',')
                    .Append(Csv(verse.OriginalText)).Append(',').Append(Csv(verse.Text)).Append(',')
                    .Append(Csv(notes)).Append(',').Append(verse.VerseEnd).AppendLine();
            }

            return File(Encoding.UTF8.GetBytes(csv.ToString()), "text/csv; charset=utf-8", $"{translation.Code}.csv");
        }

        var json = JsonSerializer.SerializeToUtf8Bytes(snapshot, JsonDefaults.Options);
        return File(json, "application/json; charset=utf-8", $"{translation.Code}.json");
    }

    [HttpGet("translations/{id:int}/books/{bookId:int}/chapters/{chapter:int}/docx")]
    public async Task<IActionResult> ExportDocx(int id, int bookId, int chapter, CancellationToken ct)
    {
        var book = await db.Books.AsNoTracking().FirstOrDefaultAsync(b => b.Id == bookId, ct);
        if (book == null)
            return NotFound(new { error = "El libro no existe." });
        var verses = await chapters.LoadAsync(id, bookId, chapter, ct);
        var parsed = verses.Select(v => new ParsedVerse
        {
            Number = v.Number,
            VerseEnd = v.VerseEnd,
            Text = v.Text,
            OriginalText = v.OriginalText,
            RedText = JsonSerializer.Deserialize<List<RedTextSpan>>(v.RedTextJson, JsonDefaults.Options) ?? [],
            Footnotes = v.Footnotes.Select(ChapterStore.MapNote).ToList()
        }).ToList();
        var bytes = DocxChapterExporter.Build(book.NameKo, chapter, parsed);
        return File(bytes, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", $"{book.NameKo}_{chapter}장.docx");
    }

    [HttpGet("verses")]
    public async Task<IActionResult> Verses(
        [FromQuery] int? translationId,
        [FromQuery] int? bookId,
        [FromQuery] int? chapter,
        [FromQuery] string? q,
        [FromQuery] int page = 1,
        [FromQuery] int pageSize = 50,
        CancellationToken ct = default)
    {
        page = Math.Max(1, page);
        pageSize = Math.Clamp(pageSize, 1, 200);
        var query = db.Verses.AsNoTracking().AsQueryable();
        if (translationId != null)
            query = query.Where(v => v.TranslationId == translationId);
        if (bookId != null)
            query = query.Where(v => v.BookId == bookId);
        if (chapter != null)
            query = query.Where(v => v.Chapter == chapter);
        if (!string.IsNullOrWhiteSpace(q))
        {
            var term = q.Trim();
            query = query.Where(v => v.SearchText.Contains(term) || v.OriginalSearchText.Contains(term));
        }

        var total = await query.CountAsync(ct);
        var rows = await query
            .OrderBy(v => v.Book!.Number).ThenBy(v => v.Chapter).ThenBy(v => v.Number)
            .Skip((page - 1) * pageSize)
            .Take(pageSize)
            .Select(v => new
            {
                v.Id, v.TranslationId, v.BookId,
                bookNameKo = v.Book!.NameKo,
                bookNameEn = v.Book.NameEn,
                v.Chapter,
                number = v.Number, verseEnd = v.VerseEnd,
                v.OriginalText,
                v.Text, v.RedTextJson,
                footnoteCount = v.Footnotes.Count,
                v.UpdatedAt
            })
            .ToListAsync(ct);
        var ids = rows.Select(v => v.Id).ToList();
        var notes = await db.Footnotes.AsNoTracking()
            .Where(f => ids.Contains(f.VerseId))
            .OrderBy(f => f.Number).ThenBy(f => f.Position)
            .Select(f => new { f.VerseId, f.Number, f.Anchor, f.Content, f.Lang, f.Position })
            .ToListAsync(ct);
        var byVerse = notes.ToLookup(f => f.VerseId);
        var items = rows.Select(v => new
        {
            v.Id, v.TranslationId, v.BookId, v.bookNameKo, v.bookNameEn, v.Chapter,
            v.number, v.verseEnd, v.OriginalText, v.Text, v.footnoteCount, v.UpdatedAt,
            redText = JsonSerializer.Deserialize<List<RedTextSpan>>(v.RedTextJson, JsonDefaults.Options) ?? [],
            footnotes = byVerse[v.Id].Select(f => new { f.Number, f.Anchor, f.Content, f.Lang, f.Position }).ToList()
        }).ToList();
        return Ok(new { total, page, pageSize, items });
    }

    [HttpGet("verses/{id:int}")]
    public async Task<IActionResult> Verse(int id, CancellationToken ct)
    {
        var verse = await db.Verses.AsNoTracking().Include(v => v.Footnotes).FirstOrDefaultAsync(v => v.Id == id, ct);
        if (verse == null)
            return NotFound(new { error = "El versículo no existe." });
        return Ok(VerseDto(verse));
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("verses")]
    public async Task<IActionResult> CreateVerse([FromBody] VerseWriteRequest request, CancellationToken ct)
    {
        var parsed = ToParsed(request);
        var (errors, warnings) = await CheckVerse(parsed, request.TranslationId, request.BookId, request.Chapter, ct);
        if (errors.Count > 0)
            return BadRequest(new { errors, warnings });
        if (!await db.Translations.AnyAsync(t => t.Id == request.TranslationId, ct))
            return BadRequest(new { error = "La traducción no existe." });
        if (await db.Verses.AnyAsync(v => v.TranslationId == request.TranslationId && v.BookId == request.BookId && v.Chapter == request.Chapter && v.Number <= Math.Max(parsed.Number, parsed.VerseEnd) && (v.VerseEnd > v.Number ? v.VerseEnd : v.Number) >= parsed.Number, ct))
            return Conflict(new { error = "Ese versículo ya existe." });

        var verse = ChapterStore.Create(request.TranslationId, request.BookId, request.Chapter, parsed);
        db.Verses.Add(verse);
        await chapters.TouchDraftAsync(request.TranslationId, ct);
        await db.SaveChangesAsync(ct);
        audit.Add(CurrentUser.Id(User), "verse", verse.Id.ToString(), "create", null, ChapterStore.Snap(verse));
        await db.SaveChangesAsync(ct);
        return Ok(new { verse = VerseDto(verse), warnings });
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPut("verses/{id:int}")]
    public async Task<IActionResult> UpdateVerse(int id, [FromBody] VerseWriteRequest request, CancellationToken ct)
    {
        var verse = await db.Verses.Include(v => v.Footnotes).FirstOrDefaultAsync(v => v.Id == id, ct);
        if (verse == null)
            return NotFound(new { error = "El versículo no existe." });

        request.Number = request.Number == 0 ? verse.Number : request.Number;
        var parsed = ToParsed(request);
        parsed.Number = verse.Number;
        parsed.VerseEnd = request.VerseEnd ?? verse.VerseEnd;
        parsed.RedText = request.RedText ?? (parsed.Text == verse.Text && parsed.OriginalText == verse.OriginalText ? JsonSerializer.Deserialize<List<RedTextSpan>>(verse.RedTextJson, JsonDefaults.Options) ?? [] : []);
        if (await db.Verses.AnyAsync(v => v.Id != verse.Id && v.TranslationId == verse.TranslationId &&
            v.BookId == verse.BookId && v.Chapter == verse.Chapter &&
            v.Number <= Math.Max(parsed.Number, parsed.VerseEnd) &&
            (v.VerseEnd > v.Number ? v.VerseEnd : v.Number) >= parsed.Number, ct))
            return Conflict(new { error = "El rango se superpone con otro versículo." });
        var (errors, warnings) = await CheckVerse(parsed, verse.TranslationId, verse.BookId, verse.Chapter, ct);
        if (errors.Count > 0)
            return BadRequest(new { errors, warnings });

        var before = ChapterStore.Snap(verse);
        db.Footnotes.RemoveRange(verse.Footnotes);
        ChapterStore.Apply(verse, parsed);
        await chapters.TouchDraftAsync(verse.TranslationId, ct);
        audit.Add(CurrentUser.Id(User), "verse", verse.Id.ToString(), "update", before, ChapterStore.Snap(verse));
        await db.SaveChangesAsync(ct);
        return Ok(new { verse = VerseDto(verse), warnings });
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpDelete("verses/{id:int}")]
    public async Task<IActionResult> DeleteVerse(int id, CancellationToken ct)
    {
        var verse = await db.Verses.Include(v => v.Footnotes).FirstOrDefaultAsync(v => v.Id == id, ct);
        if (verse == null)
            return NotFound(new { error = "El versículo no existe." });
        audit.Add(CurrentUser.Id(User), "verse", verse.Id.ToString(), "delete", ChapterStore.Snap(verse), null);
        await chapters.TouchDraftAsync(verse.TranslationId, ct);
        db.Verses.Remove(verse);
        await db.SaveChangesAsync(ct);
        return NoContent();
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("imports/preview")]
    [RequestSizeLimit(DocxFilePolicy.MaxDocxBytes + 64 * 1024)]
    public async Task<IActionResult> Preview(IFormFile? file, [FromQuery] int? translationId, CancellationToken ct)
    {
        if (file == null)
            return BadRequest(new { error = "Seleccione un archivo .docx." });
        var (bytes, error) = await ReadUploadAsync(file, zipAllowed: false, ct);
        if (error != null)
            return BadRequest(new { error });
        await using var stream = new MemoryStream(bytes);
        return Ok(await imports.PreviewAsync(stream, file.FileName, translationId, ct));
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("imports/validate")]
    public async Task<IActionResult> ValidateImport([FromBody] ImportCommitRequest request, CancellationToken ct) =>
        Ok(await imports.ValidateAsync(request, ct));

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("imports/commit")]
    public async Task<IActionResult> Commit([FromBody] ImportCommitRequest request, CancellationToken ct)
    {
        var result = await imports.CommitAsync(request, CurrentUser.Id(User), null, ct);
        if (result.Saved && result.Status == "completed" && result.JobId != null)
        {
            var job = await db.ImportJobs.SingleAsync(j => j.Id == result.JobId, ct);
            job.BatchKey ??= "manual-" + Guid.NewGuid().ToString("N");
            await db.SaveChangesAsync(ct);
            await publish.PublishImportedEditionAsync(request.TranslationId, CurrentUser.Id(User), job.BatchKey, job.Id, ct);
        }
        return result.Saved ? Ok(result) : BadRequest(result);
    }

    [Authorize(Roles = Roles.Editors)]
    [HttpPost("imports/batch")]
    [RequestSizeLimit(DocxFilePolicy.MaxZipBytes)]
    [RequestFormLimits(MultipartBodyLengthLimit = DocxFilePolicy.MaxZipBytes)]
    public async Task<IActionResult> Batch([FromForm] int translationId, [FromForm] string? mode, [FromForm] List<IFormFile> files, CancellationToken ct)
    {
        if (files == null || files.Count == 0)
            return BadRequest(new { error = "No hay archivos." });
        if (!await db.Translations.AnyAsync(t => t.Id == translationId, ct))
            return BadRequest(new { error = "La traducción no existe." });
        var normalized = ImportService.NormalizeMode(mode);
        if (normalized == null)
            return BadRequest(new { error = "El modo debe ser replace, skip o merge." });

        var batchKey = Guid.NewGuid().ToString("N");
        var ids = new List<int>();
        try
        {
            foreach (var file in files)
            {
                var ext = Path.GetExtension(file.FileName).ToLowerInvariant();
                if (ext == ".zip")
                    ids.AddRange(await EnqueueZipAsync(file, translationId, normalized, batchKey, ct));
                else
                    ids.Add(await EnqueueDocxAsync(file, translationId, normalized, batchKey, ct));
            }
        }
        finally
        {
            // El trabajador solo empieza después de registrar todos los archivos del lote.
            foreach (var job in db.ImportJobs.Local.Where(j => j.BatchKey == batchKey && j.Status == "queued" && j.Id > 0))
                queue.Jobs.Writer.TryWrite(job.Id);
        }

        return Ok(new { batchKey, jobs = ids });
    }

    [HttpGet("imports")]
    public async Task<IActionResult> Jobs([FromQuery] string? batchKey, CancellationToken ct)
    {
        var query = db.ImportJobs.AsNoTracking().AsQueryable();
        if (!string.IsNullOrWhiteSpace(batchKey))
            query = query.Where(j => j.BatchKey == batchKey);
        var jobs = await query.OrderByDescending(j => j.Id).Take(100).ToListAsync(ct);
        var progress = jobs.Count == 0 ? 100 : (int)Math.Round(jobs.Average(j => j.Progress));
        var pending = jobs.Any(j => j.Status is "queued" or "running");
        if (!string.IsNullOrWhiteSpace(batchKey) && jobs.Count == 100)
        {
            progress = (int)Math.Round(await query.AverageAsync(j => j.Progress, ct));
            pending = await query.AnyAsync(j => j.Status == "queued" || j.Status == "running", ct);
        }
        return Ok(new { progress, pending, jobs });
    }

    [HttpGet("imports/{id:int}")]
    public async Task<IActionResult> Job(int id, CancellationToken ct)
    {
        var job = await db.ImportJobs.AsNoTracking().FirstOrDefaultAsync(j => j.Id == id, ct);
        return job == null ? NotFound(new { error = "La importación no existe." }) : Ok(job);
    }

    private async Task<List<int>> EnqueueZipAsync(IFormFile file, int translationId, string mode, string batchKey, CancellationToken ct)
    {
        var (bytes, error) = await ReadUploadAsync(file, zipAllowed: true, ct);
        if (error != null)
            return [await FailedJobAsync(file.FileName, translationId, mode, batchKey, error, ct)];

        var folder = storage.Full("imports");
        Directory.CreateDirectory(folder);
        await using var stream = new MemoryStream(bytes);
        List<string> entries;
        try
        {
            entries = await ImportWorker.ExtractDocxEntriesAsync(stream, folder, ct);
        }
        catch (Exception ex)
        {
            return [await FailedJobAsync(file.FileName, translationId, mode, batchKey, ex.Message, ct)];
        }

        var ids = new List<int>();
        if (entries.Count == 0)
            return [await FailedJobAsync(file.FileName, translationId, mode, batchKey, "El ZIP no contiene archivos .docx.", ct)];

        foreach (var entry in entries)
        {
            var split = entry.LastIndexOf('|');
            var full = entry[..split];
            var name = entry[(split + 1)..];
            ids.Add(await QueueStoredAsync(full, name, translationId, mode, batchKey, ct));
        }

        return ids;
    }

    private async Task<int> EnqueueDocxAsync(IFormFile file, int translationId, string mode, string batchKey, CancellationToken ct)
    {
        var (bytes, error) = await ReadUploadAsync(file, zipAllowed: false, ct);
        if (error != null)
            return await FailedJobAsync(file.FileName, translationId, mode, batchKey, error, ct);

        var relative = $"imports/{Guid.NewGuid():N}.docx";
        var full = storage.Full(relative);
        Directory.CreateDirectory(Path.GetDirectoryName(full)!);
        await System.IO.File.WriteAllBytesAsync(full, bytes, ct);
        return await QueueStoredAsync(full, file.FileName, translationId, mode, batchKey, ct);
    }

    private async Task<int> QueueStoredAsync(string fullPath, string fileName, int translationId, string mode, string batchKey, CancellationToken ct)
    {
        var header = new byte[4];
        await using (var stream = System.IO.File.OpenRead(fullPath))
        {
            _ = await stream.ReadAsync(header, ct);
        }

        var info = new FileInfo(fullPath);
        var error = DocxFilePolicy.Validate(fileName, "application/octet-stream", info.Length, header, zipAllowed: false);
        var relative = Path.GetRelativePath(storage.Root, fullPath).Replace('\\', '/');
        var job = NewJob(fileName, translationId, mode, batchKey, relative);
        if (error != null)
        {
            job.Status = "failed";
            job.Progress = 100;
            job.ErrorsJson = JsonSerializer.Serialize(new[] { error }, JsonDefaults.Options);
            job.CompletedAt = DateTime.UtcNow;
            db.ImportJobs.Add(job);
            await db.SaveChangesAsync(ct);
            return job.Id;
        }

        job.Status = "queued";
        db.ImportJobs.Add(job);
        await db.SaveChangesAsync(ct);
        return job.Id;
    }

    private async Task<int> FailedJobAsync(string fileName, int translationId, string mode, string batchKey, string error, CancellationToken ct)
    {
        var job = NewJob(fileName, translationId, mode, batchKey, null);
        job.Status = "failed";
        job.Progress = 100;
        job.ErrorsJson = JsonSerializer.Serialize(new[] { error }, JsonDefaults.Options);
        job.CompletedAt = DateTime.UtcNow;
        db.ImportJobs.Add(job);
        await db.SaveChangesAsync(ct);
        return job.Id;
    }

    private ImportJob NewJob(string fileName, int translationId, string mode, string batchKey, string? storedPath) => new()
    {
        FileName = Path.GetFileName(fileName),
        TranslationId = translationId,
        Mode = mode,
        BatchKey = batchKey,
        StoredPath = storedPath,
        UserId = CurrentUser.Id(User),
        CreatedAt = DateTime.UtcNow
    };

    private async Task<(List<string> Errors, List<string> Warnings)> CheckVerse(
        ParsedVerse verse, int translationId, int bookId, int chapter, CancellationToken ct)
    {
        var errors = new List<string>();
        var warnings = new List<string>();
        if (!await db.Books.AnyAsync(b => b.Id == bookId, ct))
            errors.Add("El libro no existe.");
        var expected = await db.ChapterCatalog.AsNoTracking()
            .Where(c => c.BookId == bookId && c.Chapter == chapter)
            .Select(c => (int?)c.VerseCount)
            .FirstOrDefaultAsync(ct);
        if (verse.Number < 1)
            errors.Add("Número de versículo inválido.");
        var localErrors = new List<string>();
        var edition = await db.Translations.AsNoTracking().Where(t => t.Id == translationId)
            .Select(t => new { t.HasOriginalText, Language = t.Language!.Code, t.Code })
            .FirstOrDefaultAsync(ct);
        var automatic = edition != null && AutomaticEditions.Codes.Contains(edition.Code);
        if (expected != null && Math.Max(verse.Number, verse.VerseEnd) > expected)
            (automatic ? warnings : errors).Add($"El catálogo de este capítulo tiene {expected} versículos.");
        ChapterValidator.Apply([verse], expected == null || verse.Number == expected && verse.Number == 1 ? 1 : null,
            localErrors, warnings, edition?.Language, edition?.HasOriginalText ?? true, allowIncomplete: automatic);
        foreach (var error in localErrors.Where(e => e.Contains("nota", StringComparison.OrdinalIgnoreCase) || e.Contains("inválido", StringComparison.OrdinalIgnoreCase)))
            errors.Add(error);
        if (string.IsNullOrWhiteSpace(TextUtil.StripMarkers(verse.Text)) && string.IsNullOrWhiteSpace(TextUtil.StripMarkers(verse.OriginalText)))
            errors.Add("El versículo necesita texto original o traducción.");
        return (errors, warnings);
    }

    private static ParsedVerse ToParsed(VerseWriteRequest request)
    {
        var verse = new ParsedVerse
        {
            Number = request.Number,
            VerseEnd = request.VerseEnd ?? 0,
            Text = request.Text ?? "",
            OriginalText = request.OriginalText ?? "",
            RedText = request.RedText ?? [],
            Footnotes = request.Footnotes ?? []
        };
        VerseNormalizer.Refresh(verse);
        return verse;
    }

    private static object VerseDto(Verse verse) => new
    {
        verse.Id,
        verse.TranslationId,
        verse.BookId,
        verse.Chapter,
        number = verse.Number, verseEnd = verse.VerseEnd,
        verse.OriginalText,
        verse.Text,
        verse.UpdatedAt,
        redText = JsonSerializer.Deserialize<List<RedTextSpan>>(verse.RedTextJson, JsonDefaults.Options) ?? [],
        footnotes = verse.Footnotes.OrderBy(f => f.Number).Select(ChapterStore.MapNote).ToList()
    };

    private async Task<string?> ValidateTranslation(TranslationRequest request, int? id, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(request.Code) || string.IsNullOrWhiteSpace(request.Name))
            return "La traducción necesita código y nombre.";
        if (request.OriginalLanguage is not (null or "" or "grc" or "he" or "mixed"))
            return "El idioma original debe ser grc, he o mixed.";
        if (!await db.Languages.AnyAsync(l => l.Id == request.LanguageId, ct))
            return "El idioma no existe.";
        var code = request.Code.Trim().ToUpperInvariant();
        if (await db.Translations.AnyAsync(t => t.Code == code && t.Id != id, ct))
            return "Ese código de traducción ya existe.";
        request.Code = code;
        return null;
    }

    private static Translation MapNew(TranslationRequest request, DateTime now) => new()
    {
        LanguageId = request.LanguageId,
        Code = request.Code.Trim().ToUpperInvariant(),
        Name = request.Name.Trim(),
        Abbreviation = string.IsNullOrWhiteSpace(request.Abbreviation) ? request.Code.Trim().ToUpperInvariant() : request.Abbreviation.Trim(),
        License = Clean(request.License),
        Description = Clean(request.Description),
        OriginalLanguage = Clean(request.OriginalLanguage),
        HasOriginalText = request.HasOriginalText,
        Status = TranslationStatuses.Draft,
        CreatedAt = now,
        UpdatedAt = now
    };

    private static object View(Translation translation) => new
    {
        translation.Id,
        translation.LanguageId,
        translation.Code,
        translation.Name,
        translation.Abbreviation,
        translation.License,
        translation.Description,
        translation.OriginalLanguage,
        translation.HasOriginalText,
        translation.Version,
        translation.Status,
        translation.PublishedAt,
        translation.UpdatedAt
    };

    private static object Snap(Translation translation) => new
    {
        translation.Name,
        translation.Abbreviation,
        translation.License,
        translation.Description,
        translation.OriginalLanguage,
        translation.HasOriginalText
    };

    private static string? Clean(string? value) => string.IsNullOrWhiteSpace(value) ? null : value.Trim();

    private static string Csv(string? value)
    {
        var text = value ?? "";
        if (text.Length > 0 && text[0] is '=' or '+' or '-' or '@')
            text = "'" + text;
        return "\"" + text.Replace("\"", "\"\"") + "\"";
    }

    private static async Task<(byte[] Bytes, string? Error)> ReadUploadAsync(IFormFile file, bool zipAllowed, CancellationToken ct)
    {
        await using var stream = file.OpenReadStream();
        using var buffer = new MemoryStream();
        await stream.CopyToAsync(buffer, ct);
        var bytes = buffer.ToArray();
        var header = new byte[Math.Min(4, bytes.Length)];
        Array.Copy(bytes, header, header.Length);
        return (bytes, DocxFilePolicy.Validate(file.FileName, file.ContentType, bytes.LongLength, header, zipAllowed));
    }
}
