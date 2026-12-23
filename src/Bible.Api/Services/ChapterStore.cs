using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Importing;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed class VerseSnapshot
{
    public int Id { get; set; }
    public int TranslationId { get; set; }
    public int BookId { get; set; }
    public int Chapter { get; set; }
    public int Number { get; set; }
    public int VerseEnd { get; set; }
    public string Text { get; set; } = "";
    public string OriginalText { get; set; } = "";
    public List<RedTextSpan> RedText { get; set; } = [];
    public List<ParsedFootnote> Footnotes { get; set; } = [];
}

public sealed class ChapterStore(AppDbContext db)
{
    public async Task<List<Verse>> LoadAsync(int translationId, int bookId, int chapter, CancellationToken ct) =>
        await db.Verses
            .Include(v => v.Footnotes)
            .Where(v => v.TranslationId == translationId && v.BookId == bookId && v.Chapter == chapter)
            .OrderBy(v => v.Number)
            .ToListAsync(ct);

    public static VerseSnapshot Snap(Verse verse) => new()
    {
        Id = verse.Id,
        TranslationId = verse.TranslationId,
        BookId = verse.BookId,
        Chapter = verse.Chapter,
        Number = verse.Number,
        VerseEnd = verse.VerseEnd,
        Text = verse.Text,
        OriginalText = verse.OriginalText,
        RedText = JsonSerializer.Deserialize<List<RedTextSpan>>(verse.RedTextJson, JsonDefaults.Options) ?? [],
        Footnotes = verse.Footnotes.OrderBy(f => f.Number).Select(MapNote).ToList()
    };

    public static ParsedFootnote MapNote(Footnote note) => new()
    {
        Number = note.Number,
        Anchor = note.Anchor,
        Content = note.Content,
        Lang = note.Lang,
        Position = note.Position
    };

    public void Replace(int translationId, int bookId, int chapter, IReadOnlyList<ParsedVerse> verses)
    {
        var existing = db.Verses.Local
            .Where(v => v.TranslationId == translationId && v.BookId == bookId && v.Chapter == chapter)
            .ToList();
        db.Verses.RemoveRange(existing);
        foreach (var verse in verses.OrderBy(v => v.Number))
            db.Verses.Add(Create(translationId, bookId, chapter, verse));
    }

    public async Task RemoveChapterAsync(int translationId, int bookId, int chapter, CancellationToken ct)
    {
        var existing = await db.Verses
            .Where(v => v.TranslationId == translationId && v.BookId == bookId && v.Chapter == chapter)
            .ToListAsync(ct);
        db.Verses.RemoveRange(existing);
    }

    public static Verse Create(int translationId, int bookId, int chapter, ParsedVerse source)
    {
        var verse = new Verse
        {
            TranslationId = translationId,
            BookId = bookId,
            Chapter = chapter,
            Number = source.Number,
            UpdatedAt = DateTime.UtcNow
        };
        Apply(verse, source);
        return verse;
    }

    public static void Apply(Verse verse, ParsedVerse source)
    {
        verse.VerseEnd = source.VerseEnd;
        verse.Text = source.Text;
        verse.OriginalText = source.OriginalText;
        verse.RedTextJson = JsonSerializer.Serialize(source.RedText, JsonDefaults.Options);
        verse.SearchText = TextUtil.StripMarkers(source.Text).Trim();
        verse.OriginalSearchText = TextUtil.StripMarkers(source.OriginalText).Trim();
        verse.UpdatedAt = DateTime.UtcNow;
        verse.Footnotes.Clear();
        foreach (var note in source.Footnotes)
        {
            verse.Footnotes.Add(new Footnote
            {
                Number = note.Number,
                Anchor = note.Anchor,
                Content = note.Content,
                Lang = note.Lang,
                Position = note.Position
            });
        }
    }

    public static bool Same(Verse current, ParsedVerse source)
    {
        if (current.VerseEnd != source.VerseEnd || current.Text != source.Text || current.OriginalText != source.OriginalText ||
            current.RedTextJson != JsonSerializer.Serialize(source.RedText, JsonDefaults.Options))
            return false;
        var left = current.Footnotes.OrderBy(f => f.Number).ToList();
        var right = source.Footnotes.OrderBy(f => f.Number).ToList();
        if (left.Count != right.Count)
            return false;
        for (var i = 0; i < left.Count; i++)
        {
            if (left[i].Number != right[i].Number || left[i].Anchor != right[i].Anchor ||
                left[i].Content != right[i].Content || left[i].Lang != right[i].Lang || left[i].Position != right[i].Position)
                return false;
        }

        return true;
    }

    public async Task TouchDraftAsync(int translationId, CancellationToken ct)
    {
        var translation = await db.Translations.FirstOrDefaultAsync(t => t.Id == translationId, ct);
        if (translation == null)
            return;
        if (translation.Status != TranslationStatuses.Draft)
            translation.Status = TranslationStatuses.Draft;
        translation.UpdatedAt = DateTime.UtcNow;
    }
}
