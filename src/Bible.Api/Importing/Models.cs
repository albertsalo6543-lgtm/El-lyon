using Bible.Api.Domain;
namespace Bible.Api.Importing;

public sealed class ParsedFootnote
{
    public int Number { get; set; }
    public string Anchor { get; set; } = "translation";
    public string Content { get; set; } = "";
    public string Lang { get; set; } = "ko";
    public int Position { get; set; }
    public bool Missing { get; set; }
}

public sealed class ParsedVerse
{
    public int Number { get; set; }
    public int VerseEnd { get; set; }
    public string OriginalText { get; set; } = "";
    public List<RedTextSpan> RedText { get; set; } = [];
    public string Text { get; set; } = "";
    public List<ParsedFootnote> Footnotes { get; set; } = [];
}

public sealed class DocxParseResult
{
    public string? TitleBookName { get; set; }
    public int? TitleChapter { get; set; }
    public List<ParsedVerse> Verses { get; set; } = [];
    public List<string> Warnings { get; set; } = [];
    public List<string> Errors { get; set; } = [];

    public static DocxParseResult Fail(string error) => new() { Errors = [error] };
}

public sealed class ChapterDraft
{
    public string? FileName { get; set; }
    public int? BookId { get; set; }
    public string? BookNameKo { get; set; }
    public string? BookNameEn { get; set; }
    public int? Chapter { get; set; }
    public bool NeedsBookSelection { get; set; }
    public bool BookMatchedByFileName { get; set; }
    public bool? ChapterExists { get; set; }
    public int? ExpectedVerses { get; set; }
    public List<ParsedVerse> Verses { get; set; } = [];
    public List<string> Warnings { get; set; } = [];
    public List<string> Errors { get; set; } = [];
    public int VerseCount => Verses.Sum(v => Math.Max(v.Number, v.VerseEnd) - v.Number + 1);
    public int FootnoteCount => Verses.Sum(v => v.Footnotes.Count);
    public bool CanSave => Errors.Count == 0 && BookId != null && Chapter != null && Verses.Count > 0;
}

public sealed class DocumentDraft
{
    public string? FileName { get; set; }
    public List<ChapterDraft> Chapters { get; set; } = [];
}

public sealed class ImportCommitRequest
{
    public int TranslationId { get; set; }
    public int BookId { get; set; }
    public int Chapter { get; set; }
    public string Mode { get; set; } = "replace";
    public string? FileName { get; set; }
    public List<ParsedVerse> Verses { get; set; } = [];
}

public sealed class ImportSaveResult
{
    public bool Saved { get; set; }
    public bool CanSave { get; set; }
    public string Status { get; set; } = "";
    public int? JobId { get; set; }
    public int? BookId { get; set; }
    public int? Chapter { get; set; }
    public bool ChapterExists { get; set; }
    public int? ExpectedVerses { get; set; }
    public int VersesCount { get; set; }
    public int FootnotesCount { get; set; }
    public List<ParsedVerse> Verses { get; set; } = [];
    public List<string> Warnings { get; set; } = [];
    public List<string> Errors { get; set; } = [];
}
