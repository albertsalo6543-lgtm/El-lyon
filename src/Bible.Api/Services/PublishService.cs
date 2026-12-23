using System.Collections.Concurrent;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Bible.Api.Publishing;
using Bible.Api.Security;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed record PublishResult(int Version, string Checksum, long Size, string? NotificationStatus);

public sealed class PublishService(AppDbContext db, FileStorage storage, AuditService audit, NotificationService notifications)
{
    public async Task<BiblePackage> BuildSnapshotAsync(Translation translation, int version, CancellationToken ct)
    {
        var books = await db.Books.AsNoTracking().OrderBy(b => b.Number).ToListAsync(ct);
        var numbers = books.ToDictionary(b => b.Id, b => b.Number);
        var verses = await db.Verses.AsNoTracking()
            .Where(v => v.TranslationId == translation.Id)
            .Include(v => v.Footnotes)
            .AsSplitQuery()
            .ToListAsync(ct);
        var originalLanguage = translation.OriginalLanguage;
        var hasOriginal = translation.HasOriginalText;
        if (AutomaticEditions.Codes.Contains(translation.Code))
        {
            var greek = verses.Any(v => TextUtil.IsMostlyGreek(v.OriginalText));
            var hebrew = verses.Any(v => TextUtil.IsMostlyHebrew(v.OriginalText));
            hasOriginal = greek || hebrew;
            originalLanguage = greek && hebrew ? "mixed" : greek ? "grc" : hebrew ? "he" : null;
        }

        var snapshot = new BiblePackage
        {
            TranslationId = translation.Id,
            Code = translation.Code,
            Name = translation.Name,
            Abbreviation = translation.Abbreviation,
            Language = translation.Language?.Code ?? "",
            Status = translation.Status,
            Version = version,
            GeneratedAt = DateTime.UtcNow,
            HasOriginalText = hasOriginal,
            OriginalLanguage = originalLanguage,
            License = translation.License,
            Books = books.Select(b => new PackageBook
            {
                Id = b.Id,
                Number = b.Number,
                Testament = b.Testament,
                Abbreviation = b.Abbreviation,
                NameEn = b.NameEn,
                NameKo = b.NameKo,
                ChaptersCount = b.ChaptersCount
            }).ToList(),
            Verses = verses
                .OrderBy(v => numbers[v.BookId])
                .ThenBy(v => v.Chapter)
                .ThenBy(v => v.Number)
                .Select(v => new PackageVerse
                {
                    BookId = v.BookId,
                    BookNumber = numbers[v.BookId],
                    Chapter = v.Chapter,
                    Verse = v.Number,
                    VerseEnd = v.VerseEnd,
                    Text = v.Text,
                    OriginalText = v.OriginalText,
                    RedText = System.Text.Json.JsonSerializer.Deserialize<List<RedTextSpan>>(v.RedTextJson, JsonDefaults.Options) ?? [],
                    Footnotes = v.Footnotes.OrderBy(f => f.Number).Select(f => new PackageFootnote
                    {
                        Number = f.Number,
                        Anchor = f.Anchor,
                        Content = f.Content,
                        Lang = f.Lang,
                        Position = f.Position
                    }).ToList()
                }).ToList()
        };
        snapshot.Chapters = PackageCoverage.Build(snapshot.Books, snapshot.Verses);
        return snapshot;
    }

    // Una publicación a la vez por traducción. Dos revisores que publican a la vez ya no
    // pueden sobrescribir el paquete del otro con un checksum que no coincide con la base.
    private static readonly ConcurrentDictionary<int, SemaphoreSlim> PublishLocks = new();

    public Task<PublishResult> PublishAsync(int translationId, int userId, string? changelog, bool notify, CancellationToken ct)
        => PublishAsync(translationId, userId, changelog, notify, fromImport: false, ct);

    public async Task PublishImportedEditionAsync(int translationId, int userId, string batchKey, int jobId, CancellationToken ct, bool currentImported = false)
    {
        var ready = await db.Translations.AsNoTracking().AnyAsync(t => t.Id == translationId &&
            t.Status == TranslationStatuses.Draft && AutomaticEditions.Codes.Contains(t.Code), ct);
        if (!ready || await db.ImportJobs.AnyAsync(j => j.BatchKey == batchKey && j.Id != jobId &&
                (j.Status == "queued" || j.Status == "running"), ct))
            return;
        // A rejected file must not prevent the valid chapters in the same batch
        // from reaching readers. Only publish if this batch actually imported data.
        if (!currentImported && !await db.ImportJobs.AnyAsync(j => j.BatchKey == batchKey && j.Status == "completed", ct)) return;
        var authorized = await db.Users.AnyAsync(u => u.Id == userId && u.IsActive &&
            (u.Role == Roles.Admin || u.Role == Roles.Reviewer), ct);
        if (authorized)
            await PublishAsync(translationId, userId, "Importación desde el panel", notify: false, fromImport: true, ct);
    }

    private async Task<PublishResult> PublishAsync(int translationId, int userId, string? changelog, bool notify, bool fromImport, CancellationToken ct)
    {
        var gate = PublishLocks.GetOrAdd(translationId, _ => new SemaphoreSlim(1, 1));
        if (!await gate.WaitAsync(TimeSpan.Zero, ct))
            throw new AppException(409, "Esta traducción ya se está publicando. Espere a que termine.");

        var temporary = new List<string>();
        PublishResult result;
        Translation translation;
        int nextVersion;
        try
        {
            translation = await db.Translations.Include(t => t.Language).FirstOrDefaultAsync(t => t.Id == translationId, ct)
                ?? throw new AppException(404, "La traducción no existe.");
            var expectedStatus = fromImport ? TranslationStatuses.Draft : TranslationStatuses.Review;
            if (translation.Status != expectedStatus)
                throw new AppException(400, "Solo se puede publicar una traducción en revisión.");

            nextVersion = translation.Version + 1;
            var snapshot = await BuildSnapshotAsync(translation, nextVersion, ct);
            snapshot.Status = TranslationStatuses.Published;
            if (snapshot.Verses.Count == 0)
                throw new AppException(400, "No hay versículos para publicar.");

            // Se escribe primero a archivos temporales; solo pasan a su nombre final si la base acepta la versión.
            var stamp = Guid.NewGuid().ToString("N");
            var relative = $"packages/{translation.Id}/v{nextVersion}.json.gz";
            var packageTemp = storage.Full($"{relative}.tmp-{stamp}");
            temporary.Add(packageTemp);
            var (checksum, size) = await PackageFiles.WriteGzipAsync(packageTemp, snapshot, ct);

            string? deltaRelative = null;
            string? deltaTemp = null;
            var previous = await db.ContentVersions
                .Where(v => v.TranslationId == translation.Id)
                .OrderByDescending(v => v.Version)
                .FirstOrDefaultAsync(ct);
            if (previous != null && File.Exists(storage.Full(previous.PackagePath)))
            {
                var older = await PackageFiles.ReadAsync<BiblePackage>(storage.Full(previous.PackagePath), ct);
                if (PackageDiffer.SameOriginalMetadata(older, snapshot))
                {
                    var delta = PackageDiffer.Diff(older, snapshot);
                    deltaRelative = $"packages/{translation.Id}/v{nextVersion}.delta.json.gz";
                    deltaTemp = storage.Full($"{deltaRelative}.tmp-{stamp}");
                    temporary.Add(deltaTemp);
                    await PackageFiles.WriteGzipAsync(deltaTemp, delta, ct);
                }
            }

            var now = DateTime.UtcNow;
            var before = new { translation.Status, translation.Version, translation.PublishedAt };
            translation.Version = nextVersion;
            translation.Status = TranslationStatuses.Published;
            translation.HasOriginalText = snapshot.HasOriginalText;
            translation.OriginalLanguage = snapshot.OriginalLanguage;
            translation.PublishedAt = now;
            translation.UpdatedAt = now;
            db.ContentVersions.Add(new ContentVersion
            {
                TranslationId = translation.Id,
                Version = nextVersion,
                CreatedAt = now,
                Changelog = string.IsNullOrWhiteSpace(changelog) ? null : changelog.Trim(),
                PackageUrl = $"/api/v1/translations/{translation.Id}/package",
                PackagePath = relative,
                DeltaPath = deltaRelative,
                Checksum = checksum,
                SizeBytes = size
            });
            audit.Add(userId, "translation", translation.Id.ToString(), "publish", before, new { status = translation.Status, version = nextVersion });

            await using var transaction = await db.Database.BeginTransactionAsync(ct);
            try
            {
                await db.SaveChangesAsync(ct);
            }
            catch (DbUpdateException)
            {
                throw new AppException(409, "Otra publicación de esta traducción terminó antes. Recargue y vuelva a intentar.");
            }

            var moved = new List<string>();
            try
            {
                File.Move(packageTemp, storage.Full(relative), overwrite: true);
                moved.Add(storage.Full(relative));
                if (deltaTemp != null && deltaRelative != null)
                {
                    File.Move(deltaTemp, storage.Full(deltaRelative), overwrite: true);
                    moved.Add(storage.Full(deltaRelative));
                }

                await transaction.CommitAsync(ct);
            }
            catch
            {
                foreach (var path in moved)
                    TryDelete(path);
                throw;
            }

            result = new PublishResult(nextVersion, checksum, size, null);
        }
        finally
        {
            foreach (var path in temporary)
                TryDelete(path);
            gate.Release();
        }

        if (!notify)
            return result;

        var note = await notifications.SendAsync(
            userId,
            "Nueva traducción disponible",
            $"{translation.Name} ({translation.Code}) versión {nextVersion}",
            ct);
        return result with { NotificationStatus = note.Status };
    }

    private static void TryDelete(string path)
    {
        try
        {
            if (File.Exists(path))
                File.Delete(path);
        }
        catch (IOException)
        {
            // Un temporal que quede no afecta: nunca se sirve.
        }
    }
}
