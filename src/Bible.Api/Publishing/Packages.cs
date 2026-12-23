using Bible.Api.Domain;
using System.Security.Cryptography;
using System.Text.Json;
using Bible.Api.Services;

namespace Bible.Api.Publishing;

public sealed class PackageBook
{
    public int Id { get; set; }
    public int Number { get; set; }
    public string Testament { get; set; } = "";
    public string Abbreviation { get; set; } = "";
    public string NameEn { get; set; } = "";
    public string NameKo { get; set; } = "";
    public int ChaptersCount { get; set; }
}

public sealed class PackageFootnote
{
    public int Number { get; set; }
    public string Anchor { get; set; } = "translation";
    public string Content { get; set; } = "";
    public string Lang { get; set; } = "ko";
    public int Position { get; set; }
}

public sealed class PackageVerse
{
    public int BookId { get; set; }
    public int BookNumber { get; set; }
    public int Chapter { get; set; }
    public int Verse { get; set; }
    public int VerseEnd { get; set; }
    public string OriginalText { get; set; } = "";
    public List<RedTextSpan> RedText { get; set; } = [];
    public string Text { get; set; } = "";
    public List<PackageFootnote> Footnotes { get; set; } = [];
}

public sealed record PackageChapter(int BookId, int Chapter, int ExpectedVerses, int TranslatedVerses, string Status);

public static class PackageCoverage
{
    public static List<PackageChapter> Build(IEnumerable<PackageBook> books, IEnumerable<PackageVerse> verses)
    {
        var allVerses = verses.ToList();
        var translated = allVerses.Where(v => !string.IsNullOrWhiteSpace(v.Text))
            .GroupBy(v => (v.BookId, v.Chapter)).ToDictionary(g => g.Key,
                g => g.SelectMany(v => Enumerable.Range(v.Verse, Math.Max(v.Verse, v.VerseEnd) - v.Verse + 1)).ToHashSet());
        return books.SelectMany(book => Enumerable.Range(1, book.ChaptersCount).Select(chapter =>
        {
            var expected = Math.Max(Bible.Api.Domain.Canon.ExpectedVerses(book.Number, chapter) ?? 0,
                allVerses.Where(v => v.BookId == book.Id && v.Chapter == chapter).Select(v => Math.Max(v.Verse,v.VerseEnd)).DefaultIfEmpty().Max());
            var count = translated.GetValueOrDefault((book.Id, chapter))?.Count ?? 0;
            var status = count == 0 ? "not_translated" : count >= expected ? "translated" : "partial";
            return new PackageChapter(book.Id, chapter, expected, count, status);
        })).ToList();
    }
}

public sealed class BiblePackage
{
    public int TranslationId { get; set; }
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
    public string Abbreviation { get; set; } = "";
    public string Language { get; set; } = "";
    public string Status { get; set; } = "";
    public int Version { get; set; }
    public DateTime GeneratedAt { get; set; }
    public bool HasOriginalText { get; set; }
    public string? OriginalLanguage { get; set; }
    public string? License { get; set; }
    public List<PackageBook> Books { get; set; } = [];
    public List<PackageVerse> Verses { get; set; } = [];
    public List<PackageChapter> Chapters { get; set; } = [];
}

public sealed record PackageDelete(int BookId, int BookNumber, int Chapter, int Verse);

public sealed class DeltaPackage
{
    public int TranslationId { get; set; }
    public int FromVersion { get; set; }
    public int ToVersion { get; set; }
    public List<PackageVerse> Upserts { get; set; } = [];
    public List<PackageDelete> Deletes { get; set; } = [];
}

public static class PackageDiffer
{
    public static bool SameOriginalMetadata(BiblePackage older, BiblePackage newer) =>
        older.HasOriginalText == newer.HasOriginalText && older.OriginalLanguage == newer.OriginalLanguage;

    public static DeltaPackage Diff(BiblePackage older, BiblePackage newer)
    {
        var oldMap = older.Verses.ToDictionary(Key);
        var newMap = newer.Verses.ToDictionary(Key);
        var delta = new DeltaPackage
        {
            TranslationId = newer.TranslationId,
            FromVersion = older.Version,
            ToVersion = newer.Version
        };

        foreach (var (key, verse) in newMap)
        {
            if (!oldMap.TryGetValue(key, out var previous) || !Same(previous, verse))
                delta.Upserts.Add(verse);
        }

        foreach (var (key, verse) in oldMap)
        {
            if (!newMap.ContainsKey(key))
                delta.Deletes.Add(new PackageDelete(verse.BookId, verse.BookNumber, verse.Chapter, verse.Verse));
        }

        return delta;
    }

    public static string Key(PackageVerse verse) => $"{verse.BookId}:{verse.Chapter}:{verse.Verse}";

    private static bool Same(PackageVerse left, PackageVerse right)
    {
        if (left.VerseEnd != right.VerseEnd || left.Text != right.Text || left.OriginalText != right.OriginalText ||
            JsonSerializer.Serialize(left.RedText, JsonDefaults.Options) != JsonSerializer.Serialize(right.RedText, JsonDefaults.Options))
            return false;

        var a = left.Footnotes.OrderBy(f => f.Number).ThenBy(f => f.Position).ToList();
        var b = right.Footnotes.OrderBy(f => f.Number).ThenBy(f => f.Position).ToList();
        if (a.Count != b.Count)
            return false;

        for (var i = 0; i < a.Count; i++)
        {
            if (a[i].Number != b[i].Number || a[i].Anchor != b[i].Anchor || a[i].Content != b[i].Content ||
                a[i].Lang != b[i].Lang || a[i].Position != b[i].Position)
                return false;
        }

        return true;
    }
}

public static class PackageFiles
{
    public static async Task<(string Checksum, long Size)> WriteGzipAsync(string path, object payload, CancellationToken ct = default)
    {
        var directory = Path.GetDirectoryName(path);
        if (!string.IsNullOrEmpty(directory))
            Directory.CreateDirectory(directory);

        await using (var file = File.Create(path))
        await using (var gzip = new System.IO.Compression.GZipStream(file, System.IO.Compression.CompressionLevel.SmallestSize))
        {
            await JsonSerializer.SerializeAsync(gzip, payload, JsonDefaults.Options, ct);
        }

        var bytes = await File.ReadAllBytesAsync(path, ct);
        var checksum = Convert.ToHexString(SHA256.HashData(bytes)).ToLowerInvariant();
        return (checksum, bytes.LongLength);
    }

    public static byte[] Gzip(object payload)
    {
        using var buffer = new MemoryStream();
        using (var gzip = new System.IO.Compression.GZipStream(buffer, System.IO.Compression.CompressionLevel.SmallestSize, leaveOpen: true))
        {
            JsonSerializer.Serialize(gzip, payload, JsonDefaults.Options);
        }

        return buffer.ToArray();
    }

    public static async Task<T> ReadAsync<T>(string path, CancellationToken ct = default)
    {
        await using var file = File.OpenRead(path);
        await using var gzip = new System.IO.Compression.GZipStream(file, System.IO.Compression.CompressionMode.Decompress);
        return (await JsonSerializer.DeserializeAsync<T>(gzip, JsonDefaults.Options, ct))
            ?? throw new InvalidDataException("El paquete está vacío.");
    }
}
