using System.IO.Compression;
using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed class ImportQueue
{
    public System.Threading.Channels.Channel<int> Jobs { get; } =
        System.Threading.Channels.Channel.CreateUnbounded<int>();
}

public sealed class ImportWorker(
    IServiceScopeFactory scopes,
    ImportQueue queue,
    ILogger<ImportWorker> logger) : BackgroundService
{
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        await foreach (var jobId in queue.Jobs.Reader.ReadAllAsync(stoppingToken))
        {
            try
            {
                using var scope = scopes.CreateScope();
                await ProcessAsync(scope.ServiceProvider, jobId, stoppingToken);
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                logger.LogError(ex, "Falló la importación {JobId}", jobId);
                await MarkFailedAsync(jobId, ex.Message);
            }
        }
    }

    private async Task ProcessAsync(IServiceProvider services, int jobId, CancellationToken ct)
    {
        var db = services.GetRequiredService<AppDbContext>();
        var storage = services.GetRequiredService<FileStorage>();
        var imports = services.GetRequiredService<ImportService>();
        var job = await db.ImportJobs.FirstOrDefaultAsync(j => j.Id == jobId, ct);
        if (job == null || job.Status is "completed" or "failed" or "skipped")
            return;

        job.Status = "running";
        job.Progress = 20;
        await db.SaveChangesAsync(ct);

        if (string.IsNullOrWhiteSpace(job.StoredPath) || job.TranslationId == null || job.UserId == null)
            throw new InvalidOperationException("El trabajo de importación está incompleto.");

        await using var stream = File.OpenRead(storage.Full(job.StoredPath));
        var drafts = await imports.ReadDraftsAsync(stream, job.FileName, job.TranslationId, ct);
        var blocked = drafts.Where(d => !d.CanSave || d.BookId == null || d.Chapter == null).ToList();
        if (blocked.Count > 0)
        {
            await FinishBatchAsync(services, job, ct);
            job.Status = "failed";
            job.Progress = 100;
            job.BookId = drafts.Select(d => d.BookId).Distinct().Count() == 1 ? drafts[0].BookId : null;
            job.Chapter = drafts.Count == 1 ? drafts[0].Chapter : null;
            job.VersesCount = drafts.Sum(d => d.VerseCount);
            job.FootnotesCount = drafts.Sum(d => d.FootnoteCount);
            job.WarningsJson = JsonSerializer.Serialize(drafts.SelectMany(d => d.Warnings), JsonDefaults.Options);
            job.ErrorsJson = JsonSerializer.Serialize(blocked.SelectMany(d =>
                d.Errors.DefaultIfEmpty($"No se pudo ubicar {d.BookNameKo ?? "un capítulo"} {d.Chapter}")), JsonDefaults.Options);
            job.CompletedAt = DateTime.UtcNow;
            await db.SaveChangesAsync(ct);
            return;
        }

        var statuses = new List<string>();
        var errors = new List<string>();
        foreach (var draft in drafts)
        {
            var saved = await imports.CommitAsync(new ImportCommitRequest
            {
                TranslationId = job.TranslationId.Value,
                BookId = draft.BookId!.Value,
                Chapter = draft.Chapter!.Value,
                Mode = job.Mode,
                FileName = job.FileName,
                Verses = draft.Verses
            }, job.UserId.Value, null, ct, recordJob: false);
            statuses.Add(saved.Status);
            if (!saved.Saved)
                errors.AddRange(saved.Errors);
        }

        await FinishBatchAsync(services, job, ct, errors.Count == 0 && statuses.Any(s => s == "completed"));
        job.Status = errors.Count > 0 ? "failed" : statuses.All(s => s == "skipped") ? "skipped" : "completed";
        job.Progress = 100;
        job.BookId = drafts.Select(d => d.BookId).Distinct().Count() == 1 ? drafts[0].BookId : null;
        job.Chapter = drafts.Count == 1 ? drafts[0].Chapter : null;
        job.VersesCount = drafts.Sum(d => d.VerseCount);
        job.FootnotesCount = drafts.Sum(d => d.FootnoteCount);
        job.WarningsJson = JsonSerializer.Serialize(drafts.SelectMany(d => d.Warnings), JsonDefaults.Options);
        job.ErrorsJson = JsonSerializer.Serialize(errors, JsonDefaults.Options);
        job.CompletedAt = DateTime.UtcNow;
        await db.SaveChangesAsync(ct);
    }

    private static Task FinishBatchAsync(IServiceProvider services, ImportJob job, CancellationToken ct, bool currentImported = false) =>
        job.BatchKey is { Length: > 0 } batchKey && job.TranslationId != null && job.UserId != null
            ? services.GetRequiredService<PublishService>().PublishImportedEditionAsync(job.TranslationId.Value, job.UserId.Value, batchKey, job.Id, ct, currentImported)
            : Task.CompletedTask;

    private async Task MarkFailedAsync(int jobId, string message)
    {
        try
        {
            using var scope = scopes.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<AppDbContext>();
            var job = await db.ImportJobs.FirstOrDefaultAsync(j => j.Id == jobId);
            if (job == null)
                return;
            await FinishBatchAsync(scope.ServiceProvider, job, default);
            job.Status = "failed";
            job.Progress = 100;
            job.ErrorsJson = JsonSerializer.Serialize(new[] { message }, JsonDefaults.Options);
            job.CompletedAt = DateTime.UtcNow;
            await db.SaveChangesAsync();
        }
        catch (Exception ex)
        {
            logger.LogError(ex, "No se pudo marcar como fallido el trabajo {JobId}", jobId);
        }
    }

    /// <summary>Límite de lo que puede ocupar un ZIP una vez descomprimido (defensa contra "bombas zip").</summary>
    public const long MaxZipExtractedBytes = 400L * 1024 * 1024;

    public const int MaxZipEntries = 1000;
    public const int MaxZipChapters = 200;

    public static async Task<List<string>> ExtractDocxEntriesAsync(Stream zipStream, string batchDirectory, CancellationToken ct)
    {
        var paths = new List<string>();
        using var archive = new ZipArchive(zipStream, ZipArchiveMode.Read, leaveOpen: true);
        if (archive.Entries.Count > MaxZipEntries)
            throw new InvalidOperationException($"El ZIP tiene más de {MaxZipEntries} archivos.");

        var maxDocxMb = DocxFilePolicy.MaxDocxBytes / (1024 * 1024);
        var count = 0;
        long totalExtracted = 0;
        try
        {
            foreach (var entry in archive.Entries)
            {
                if (entry.FullName.Contains("..", StringComparison.Ordinal) || string.IsNullOrEmpty(entry.Name))
                    continue;
                if (!entry.Name.EndsWith(".docx", StringComparison.OrdinalIgnoreCase))
                    continue;
                if (entry.Name.StartsWith("~$", StringComparison.Ordinal))
                    continue;

                count++;
                if (count > MaxZipChapters)
                    throw new InvalidOperationException($"El ZIP tiene más de {MaxZipChapters} capítulos.");

                // El tamaño declarado se revisa antes de descomprimir, y el real mientras se copia.
                if (entry.Length > DocxFilePolicy.MaxDocxBytes)
                    throw new InvalidOperationException($"«{entry.Name}» supera {maxDocxMb} MB.");

                var target = Path.Combine(batchDirectory, $"{Guid.NewGuid():N}.docx");
                paths.Add(target + "|" + entry.Name);
                await using var input = entry.Open();
                await using var output = File.Create(target);
                var buffer = new byte[81920];
                long total = 0;
                int read;
                while ((read = await input.ReadAsync(buffer, ct)) > 0)
                {
                    total += read;
                    totalExtracted += read;
                    if (total > DocxFilePolicy.MaxDocxBytes)
                        throw new InvalidOperationException($"«{entry.Name}» supera {maxDocxMb} MB.");
                    if (totalExtracted > MaxZipExtractedBytes)
                        throw new InvalidOperationException($"El contenido del ZIP supera {MaxZipExtractedBytes / (1024 * 1024)} MB descomprimido.");
                    await output.WriteAsync(buffer.AsMemory(0, read), ct);
                }
            }
        }
        catch
        {
            // No deja a medias los archivos ya extraídos del lote rechazado.
            foreach (var item in paths)
            {
                var file = item[..item.IndexOf('|')];
                try { File.Delete(file); } catch (IOException) { }
            }

            throw;
        }

        return paths;
    }
}
