using System.Globalization;
using System.Text.RegularExpressions;
using Bible.Api.Domain;

namespace Bible.Api.Importing;

public static partial class ImportDraftBuilder
{
    private static readonly Regex FileRegex = FileRegexFactory();

    public static ChapterDraft Build(
        DocxParseResult raw,
        string? fileName,
        IReadOnlyList<Book> books,
        IReadOnlyDictionary<(int BookId, int Chapter), int> catalog,
        bool suppressFileChapterWarning = false,
        string? translationLanguage = "ko",
        bool expectOriginal = true,
        bool verifyDestination = false)
    {
        var draft = new ChapterDraft
        {
            FileName = string.IsNullOrWhiteSpace(fileName) ? null : Path.GetFileName(fileName),
            Verses = raw.Verses,
            Warnings = [.. raw.Warnings],
            Errors = [.. raw.Errors]
        };

        foreach (var verse in draft.Verses)
            VerseNormalizer.Refresh(verse);

        var (fileBook, fileChapter) = ReadFileName(fileName);
        var fromFile = fileBook != null ? Find(books, fileBook) : null;
        Book? matched = null;
        int? chapter = null;
        if (!string.IsNullOrWhiteSpace(raw.TitleBookName))
        {
            matched = Find(books, raw.TitleBookName);
            if (matched == null)
                draft.Warnings.Add($"El título «{raw.TitleBookName}» no coincide con el catálogo de libros.");
            else
                chapter = raw.TitleChapter;
        }

        if (matched == null && fileBook != null)
        {
            matched = fromFile;
            if (matched != null)
            {
                chapter = fileChapter;
                draft.BookMatchedByFileName = true;
                draft.Warnings.Add("El libro y el capítulo se tomaron del nombre del archivo.");
            }
        }

        if (!verifyDestination && matched != null && raw.TitleChapter != null && fileChapter != null && raw.TitleChapter != fileChapter && !draft.BookMatchedByFileName && !suppressFileChapterWarning)
            draft.Warnings.Add($"El capítulo del título ({raw.TitleChapter}) no coincide con el del archivo ({fileChapter}). Se usa el título.");

        if (verifyDestination && raw.TitleBookName != null &&
            (draft.BookMatchedByFileName || (!suppressFileChapterWarning && fromFile != null && matched != null &&
                (fromFile.Id != matched.Id || fileChapter != raw.TitleChapter))))
            draft.Errors.Add("El destino del título no coincide con el nombre del archivo. Corregí el libro y el capítulo.");

        if (matched != null)
        {
            draft.BookId = matched.Id;
            draft.BookNameKo = matched.NameKo;
            draft.BookNameEn = matched.NameEn;
            draft.Chapter = chapter;
            if (chapter == null)
                draft.NeedsBookSelection = true;
            else if (chapter < 1 || chapter > matched.ChaptersCount)
                draft.Errors.Add($"El capítulo {chapter} está fuera de rango para {matched.NameKo} (1–{matched.ChaptersCount}).");
        }
        else
        {
            draft.NeedsBookSelection = true;
            draft.Chapter = raw.TitleChapter ?? fileChapter;
        }

        int? expected = null;
        if (draft.BookId != null && draft.Chapter != null &&
            catalog.TryGetValue((draft.BookId.Value, draft.Chapter.Value), out var count))
            expected = count;
        else if (draft.BookId != null && draft.Chapter != null && draft.Errors.All(e => !e.Contains("fuera de rango", StringComparison.Ordinal)))
            draft.Warnings.Add("No hay versificación de catálogo para este capítulo.");

        draft.ExpectedVerses = expected;
        ChapterValidator.Apply(draft.Verses, expected, draft.Errors, draft.Warnings, translationLanguage, expectOriginal, allowIncomplete: verifyDestination);
        return draft;
    }

    public static (string? Name, int? Chapter) ReadFileName(string? fileName)
    {
        if (string.IsNullOrWhiteSpace(fileName))
            return (null, null);

        var match = FileRegex.Match(Path.GetFileName(fileName));
        if (!match.Success)
            return (null, null);

        return (
            match.Groups[1].Value.Normalize(System.Text.NormalizationForm.FormC),
            int.Parse(match.Groups[2].Value, CultureInfo.InvariantCulture));
    }

    private static Book? Find(IReadOnlyList<Book> books, string name)
    {
        var wanted = name.Normalize(System.Text.NormalizationForm.FormC);
        return books.FirstOrDefault(b => Names(b).Any(name => Same(name, wanted)));
    }

    public static IEnumerable<string> Names(Book book) =>
        new[] { book.NameKo, book.NameEn, book.Abbreviation, Canon.SpanishName(book.Number) }
            .Concat(book.Number == 66 ? ["계시록"] : book.Number == 43 ? ["요힌복음"] : book.Number == 27 ? ["다니엘서"] : Array.Empty<string>());

    private static bool Same(string value, string wanted) =>
        value.Normalize(System.Text.NormalizationForm.FormC).Equals(wanted, StringComparison.OrdinalIgnoreCase);

    [GeneratedRegex(@"^(.+?)[_\s]+([0-9]{1,3})\s*(?:장)?(?:\s*(?:-\d+|\([^)]*\)))*\.docx$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex FileRegexFactory();
}
