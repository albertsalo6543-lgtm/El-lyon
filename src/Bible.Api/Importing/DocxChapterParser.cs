using System.Globalization;
using System.IO.Packaging;
using System.Text;
using System.Text.RegularExpressions;
using DocumentFormat.OpenXml;
using DocumentFormat.OpenXml.Packaging;
using DocumentFormat.OpenXml.Wordprocessing;

namespace Bible.Api.Importing;

public static partial class DocxChapterParser
{
    private static readonly Regex TitleRegex = TitleRegexFactory();
    private static readonly Regex WesternTitleRegex = WesternTitleRegexFactory();
    private static readonly Regex ChapterOnlyRegex = ChapterOnlyRegexFactory();
    private static readonly Regex VerseRegex = VerseRegexFactory();

    public static DocxParseResult Parse(Stream input)
    {
        var chapters = ParseChapters(input, null, null);
        return chapters.Count == 0
            ? DocxParseResult.Fail("El DOCX no tiene contenido.")
            : chapters[0];
    }

    public static List<DocxParseResult> ParseChapters(Stream input, IReadOnlyCollection<string>? bookNames, string? initialBook,
        bool translationOnly = false, bool detectOriginal = false)
    {
        try
        {
            using var buffer = new MemoryStream();
            input.CopyTo(buffer);
            buffer.Position = 0;
            using var doc = WordprocessingDocument.Open(buffer, false);
            var main = doc.MainDocumentPart;
            if (main == null)
                return [DocxParseResult.Fail("El DOCX no tiene documento.")];
            if (main.VbaProjectPart != null)
                return [DocxParseResult.Fail("El archivo contiene macros y fue rechazado.")];

            var body = main.Document?.Body;
            if (body == null)
                return [DocxParseResult.Fail("El DOCX no tiene cuerpo.")];

            var notes = ReadFootnotes(main);
            var blocks = ExtractBlocks(body, main.StyleDefinitionsPart?.Styles);
            return Split(blocks, notes, bookNames, initialBook, translationOnly, detectOriginal);
        }
        catch (Exception ex) when (ex is IOException or InvalidDataException or OpenXmlPackageException or FileFormatException)
        {
            return [DocxParseResult.Fail("No se pudo abrir el DOCX. Verifique que no esté dañado.")];
        }
    }

    private static List<DocxParseResult> Split(List<Block> blocks, Dictionary<int, string> notes, IReadOnlyCollection<string>? bookNames,
        string? initialBook, bool translationOnly, bool detectOriginal)
    {
        var known = new HashSet<string>(StringComparer.Ordinal);
        if (bookNames != null)
        {
            foreach (var name in bookNames)
            {
                if (!string.IsNullOrWhiteSpace(name))
                    known.Add(name.Normalize(System.Text.NormalizationForm.FormC));
            }
        }

        var sections = new List<Section>();
        Section? current = null;
        var carryBook = string.IsNullOrWhiteSpace(initialBook)
            ? null
            : initialBook.Normalize(System.Text.NormalizationForm.FormC);

        foreach (var block in blocks)
        {
            if (IsBlank(block))
            {
                current?.Blocks.Add(block);
                continue;
            }

            var trimmed = block.Text.Trim().Normalize(System.Text.NormalizationForm.FormC);
            if (!VerseRegex.IsMatch(trimmed))
            {
                var title = TitleRegex.Match(trimmed);
                if (title.Success)
                {
                    carryBook = title.Groups[1].Value.Normalize(System.Text.NormalizationForm.FormC);
                    current = new Section(carryBook, int.Parse(title.Groups[2].Value, CultureInfo.InvariantCulture));
                    sections.Add(current);
                    continue;
                }

                var westernTitle = WesternTitleRegex.Match(trimmed);
                if (westernTitle.Success && IsKnownBook(westernTitle.Groups[1].Value, known))
                {
                    carryBook = westernTitle.Groups[1].Value;
                    current = new Section(carryBook, int.Parse(westernTitle.Groups[2].Value, CultureInfo.InvariantCulture));
                    sections.Add(current);
                    continue;
                }

                var chapterOnly = ChapterOnlyRegex.Match(trimmed);
                if (chapterOnly.Success && carryBook != null)
                {
                    current = new Section(carryBook, int.Parse(chapterOnly.Groups["chapter"].Value, CultureInfo.InvariantCulture));
                    sections.Add(current);
                    continue;
                }

                if (IsKnownBook(trimmed, known))
                {
                    carryBook = trimmed;
                    continue;
                }
            }

            if (current == null)
            {
                current = new Section(null, null);
                sections.Add(current);
            }

            current.Blocks.Add(block);
        }

        if (sections.Count == 0)
            return [DocxParseResult.Fail("El DOCX no tiene contenido.")];

        var used = new HashSet<int>();
        var results = sections.Select(section => Build(section, notes, used, translationOnly, detectOriginal)).ToList();
        if (results.Count > 0)
        {
            foreach (var id in notes.Keys.Where(id => !used.Contains(id)).Order())
                results[0].Warnings.Add($"La nota {id} no está referenciada en el capítulo.");
        }

        return results;
    }

    private static bool IsKnownBook(string text, HashSet<string> known) =>
        known.Contains(text) || known.Any(name => name.Equals(text, StringComparison.OrdinalIgnoreCase));

    private static DocxParseResult Build(Section section, Dictionary<int, string> notes, HashSet<int> used,
        bool translationOnly, bool detectOriginal)
    {
        var result = new DocxParseResult
        {
            TitleBookName = section.Book,
            TitleChapter = section.Chapter
        };
        var blocks = section.Blocks;

        ParsedVerse? current = null;
        void Close()
        {
            if (current == null)
                return;
            VerseNormalizer.Refresh(current);
            result.Verses.Add(current);
            current = null;
        }

        for (var i = 0; i < blocks.Count; i++)
        {
            var block = blocks[i];
            if (IsBlank(block))
                continue;

            if (Regex.IsMatch(block.Text, @"^\s*[0-9０-９]+[.．]?\s*$") && blocks.Skip(i + 1).All(IsBlank))
            {
                result.Warnings.Add("Se ignoró un número final sin texto ni traducción.");
                continue;
            }
            if (TryNumberedVerse(block, notes, used, result, translationOnly, detectOriginal, current?.Number, out var verse))
            {
                if (current != null && current.Number == verse.Number && current.VerseEnd == verse.VerseEnd &&
                    current.Text.Length == 0 && current.OriginalText.Length > 0 && current.OriginalText == verse.OriginalText)
                {
                    result.Warnings.Add($"El original del versículo {verse.Number} estaba repetido antes de su traducción.");
                    current = verse;
                    continue;
                }
                if (current != null && current.Number == verse.Number && current.VerseEnd == verse.VerseEnd &&
                    current.Text.Length == 0 && current.OriginalText.Length > 0 && verse.OriginalText.Length == 0)
                {
                    current.Text = verse.Text;
                    current.Footnotes.AddRange(verse.Footnotes);
                    continue;
                }
                Close();
                current = verse;
                continue;
            }

            if (current == null)
            {
                var orphan = Render(block, "translation", notes, used, result);
                result.Warnings.Add($"Párrafo ignorado antes del primer versículo: {TextUtil.Snippet(orphan.Text)}");
                continue;
            }

            // Word may wrap the source in the same paragraph before switching to the translation.
            if (detectOriginal && current.Text.Length == 0 &&
                current.OriginalText.Length > 0 && TextUtil.IsBiblicalOriginal(block.Text))
            {
                var continuation = Render(block, "original", notes, used, result);
                current.OriginalText += " " + continuation.Text;
                current.Footnotes.AddRange(continuation.Footnotes);
                continue;
            }

            if (detectOriginal && current.Text.Length > 0 && TextUtil.IsBiblicalOriginal(block.Text))
            {
                var expectedNumber = Math.Max(current.Number, current.VerseEnd) + 1;
                var nextHeader = blocks.Skip(i + 1).Select(b => VerseRegex.Match(b.Text)).FirstOrDefault(m => m.Success);
                var nextNumber = nextHeader == null ? 0 :
                    int.Parse(nextHeader.Groups["start"].Value.Normalize(NormalizationForm.FormKC), CultureInfo.InvariantCulture);
                if (nextNumber == expectedNumber || nextNumber == expectedNumber + 1)
                {
                    Close();
                    var original = Render(block, "original", notes, used, result);
                    current = new ParsedVerse { Number = expectedNumber, OriginalText = original.Text, Footnotes = original.Footnotes };
                    result.Warnings.Add($"El número {expectedNumber} se dedujo del orden de los párrafos bilingües y la numeración siguiente.");
                    continue;
                }
            }

            var rendered = Render(block, "translation", notes, used, result);
            if (string.IsNullOrEmpty(current.Text))
            {
                current.Text = rendered.Text;
            }
            else
            {
                if (!block.ContinuesParagraph)
                    result.Warnings.Add($"Párrafo adicional unido al versículo {current.Number}.");
                current.Text = current.Text + " " + rendered.Text;
            }

            current.Footnotes.AddRange(rendered.Footnotes);
        }

        Close();
        return result;
    }

    private static bool TryNumberedVerse(
        Block block,
        Dictionary<int, string> notes,
        HashSet<int> used,
        DocxParseResult result,
        bool translationOnly,
        bool detectOriginal,
        int? translationNumber,
        out ParsedVerse verse)
    {
        verse = new ParsedVerse();
        var match = VerseRegex.Match(block.Text);
        if (!match.Success)
            return false;

        var body = match.Groups["body"].Value;
        if (!match.Groups["separator"].Value.Any(c => c is '.' or '．' or ',' or '，' or ':' or '：' or ')') && !translationOnly && !TextUtil.IsBiblicalOriginal(body) &&
            int.Parse(match.Groups["start"].Value.Normalize(NormalizationForm.FormKC), CultureInfo.InvariantCulture) != translationNumber)
            return false;
        var prefix = match.Groups["body"].Index;
        var shifted = block.Notes.Where(n => n.Position >= prefix).Select(n => (n.Position - prefix, n.Id));
        var text = StyledText(block, prefix);
        var hasOriginal = detectOriginal ? TextUtil.IsBiblicalOriginal(text) : !translationOnly;
        verse = new ParsedVerse
        {
            Number = int.Parse(match.Groups["start"].Value.Normalize(NormalizationForm.FormKC), CultureInfo.InvariantCulture),
            VerseEnd = match.Groups["end"].Success ? int.Parse(match.Groups["end"].Value.Normalize(NormalizationForm.FormKC), CultureInfo.InvariantCulture) : 0,
            OriginalText = hasOriginal ? text : "",
            Text = hasOriginal ? "" : text,
            Footnotes = Materialize(text, hasOriginal ? "original" : "translation", notes, used, result)
        };
        return true;
    }

    private static ParsedVerse Render(
        Block block,
        string anchor,
        Dictionary<int, string> notes,
        HashSet<int> used,
        DocxParseResult result)
    {
        var text = StyledText(block, 0);
        return new ParsedVerse
        {
            Text = text,
            Footnotes = Materialize(text, anchor, notes, used, result)
        };
    }

    private static List<ParsedFootnote> Materialize(
        string text,
        string anchor,
        Dictionary<int, string> notes,
        HashSet<int> used,
        DocxParseResult result)
    {
        var list = new List<ParsedFootnote>();
        foreach (Match match in TextUtil.MarkerRegex.Matches(text))
        {
            var number = int.Parse(match.Groups[1].Value, CultureInfo.InvariantCulture);
            used.Add(number);
            var known = notes.TryGetValue(number, out var content);
            if (!known)
                result.Errors.Add($"La nota {number} está referenciada pero no existe en el documento.");

            list.Add(new ParsedFootnote
            {
                Number = number,
                Anchor = anchor,
                Content = content ?? "",
                Lang = TextUtil.DetectLang(content),
                Position = match.Index,
                Missing = !known
            });
        }

        return list;
    }

    private static Dictionary<int, string> ReadFootnotes(MainDocumentPart main)
    {
        var map = new Dictionary<int, string>();
        if (main.FootnotesPart?.Footnotes == null)
            return map;

        foreach (var footnote in main.FootnotesPart.Footnotes.Elements<Footnote>())
        {
            var type = footnote.Type?.Value;
            if (type == FootnoteEndnoteValues.Separator || type == FootnoteEndnoteValues.ContinuationSeparator)
                continue;
            if (footnote.Id?.Value is not long id || id <= 0)
                continue;
            map[(int)id] = ExtractFootnoteText(footnote);
        }

        return map;
    }

    private static string ExtractFootnoteText(Footnote footnote)
    {
        var sb = new StringBuilder();
        foreach (var paragraph in footnote.Elements<Paragraph>())
        {
            var text = new StringBuilder();
            Walk(paragraph, text, null, () => { text.Append(' '); });
            if (text.Length == 0)
                continue;
            if (sb.Length > 0)
                sb.Append(' ');
            sb.Append(text);
        }

        return TextUtil.Normalize(sb.ToString());
    }

    private static List<Block> ExtractBlocks(Body body, Styles? styles)
    {
        var blocks = new List<Block>();
        foreach (var paragraph in body.Elements<Paragraph>())
        {
            var sb = new StringBuilder();
            var notes = new List<(int Position, int Id)>();
            var reds = new List<(int Start, int End)>();
            var continuesParagraph = false;
            void Flush()
            {
                if (sb.Length == 0 && notes.Count == 0)
                    return;
                blocks.Add(new Block(sb.ToString(), notes.ToList(), continuesParagraph, reds.ToList()));
                continuesParagraph = true;
                sb.Clear();
                notes.Clear();
                reds.Clear();
            }

            Walk(paragraph, sb, notes, Flush, reds, styles);
            Flush();
        }

        return blocks;
    }

    private static void Walk(OpenXmlElement element, StringBuilder sb, List<(int Position, int Id)>? notes, Action flush, List<(int Start, int End)>? reds = null, Styles? styles = null)
    {
        foreach (var child in element.ChildElements)
        {
            switch (child)
            {
                case DeletedRun:
                case DeletedText:
                case ParagraphProperties:
                case RunProperties:
                case ProofError:
                case BookmarkStart:
                case BookmarkEnd:
                case FootnoteReferenceMark:
                case EndnoteReference:
                case EndnoteReferenceMark:
                    continue;
                case Text text:
                    if (reds != null && IsRed(text, styles)) reds.Add((sb.Length, sb.Length + text.Text.Length));
                    sb.Append(text.Text);
                    continue;
                case TabChar:
                    sb.Append(' ');
                    continue;
                case Break:
                case CarriageReturn:
                    flush();
                    continue;
                case FootnoteReference reference when notes != null && reference.Id?.Value is long id && id > 0:
                    notes.Add((sb.Length, (int)id));
                    continue;
                default:
                    Walk(child, sb, notes, flush, reds, styles);
                    continue;
            }
        }
    }

    private static bool IsRed(OpenXmlElement text, Styles? styles)
    {
        var run = text.Ancestors<Run>().FirstOrDefault();
        var paragraph = text.Ancestors<Paragraph>().FirstOrDefault();
        var candidates = new List<OpenXmlElement?> { run?.RunProperties };
        void AddStyle(string? id)
        {
            var seen = new HashSet<string>();
            while (id != null && seen.Add(id))
            {
                var style = styles?.Elements<Style>().FirstOrDefault(s => s.StyleId?.Value == id);
                if (style == null) break;
                candidates.Add(style.StyleRunProperties);
                id = style.BasedOn?.Val?.Value;
            }
        }
        AddStyle(run?.RunProperties?.RunStyle?.Val?.Value);
        AddStyle(paragraph?.ParagraphProperties?.ParagraphStyleId?.Val?.Value);
        candidates.Add(styles?.Elements<Style>().FirstOrDefault(s => s.Default?.Value == true && s.Type?.Value == StyleValues.Paragraph)?.StyleRunProperties);
        foreach (var properties in candidates.Where(p => p != null))
        {
            if (properties!.GetFirstChild<Highlight>()?.Val?.Value == HighlightColorValues.Red) return true;
            var color = properties.GetFirstChild<Color>()?.Val?.Value;
            if (color == null) continue;
            if (color.Length != 6 || !int.TryParse(color, NumberStyles.HexNumber, CultureInfo.InvariantCulture, out var rgb)) return false;
            var r = (rgb >> 16) & 255; var g = (rgb >> 8) & 255; var b = rgb & 255;
            return r >= 128 && r > g * 1.5 && r > b * 1.5;
        }
        return false;
    }

    private static string StyledText(Block block, int prefix)
    {
        var sb = new StringBuilder();
        var red = false;
        for (var i = prefix; i <= block.Text.Length; i++)
        {
            var next = i < block.Text.Length && block.Reds.Any(r => r.Start <= i && r.End > i);
            if (next != red) { sb.Append(next ? RedText.Open : RedText.Close); red = next; }
            foreach (var note in block.Notes.Where(n => n.Position == i)) sb.Append("{{fn:").Append(note.Id).Append("}}");
            if (i < block.Text.Length) sb.Append(block.Text[i]);
        }
        return TextUtil.Normalize(sb.ToString());
    }

    private static bool IsBlank(Block block) =>
        string.IsNullOrWhiteSpace(block.Text) && block.Notes.Count == 0;

    private sealed record Block(string Text, List<(int Position, int Id)> Notes, bool ContinuesParagraph, List<(int Start, int End)> Reds);

    private sealed class Section(string? book, int? chapter)
    {
        public string? Book { get; } = book;
        public int? Chapter { get; } = chapter;
        public List<Block> Blocks { get; } = [];
    }

    [GeneratedRegex(@"^(\S+)\s+([0-9]{1,3})\s*장", RegexOptions.CultureInvariant)]
    private static partial Regex TitleRegexFactory();

    [GeneratedRegex(@"^(.+?)\s+(?:(?:chapter|cap[ií]tulo)\s+)?([0-9]{1,3})\s*:?$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex WesternTitleRegexFactory();

    [GeneratedRegex(@"^(?:(?<chapter>[0-9]{1,3})\s*장|(?:chapter|cap[ií]tulo)\s+(?<chapter>[0-9]{1,3}))\s*:?$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex ChapterOnlyRegexFactory();

    [GeneratedRegex(@"^\s*(?<start>[0-9０-９]{1,3})(?:\s*[-–—~－]\s*(?<end>[0-9０-９]{1,3}))?(?<separator>\s*[.．,，:：)]\s*|\s+|(?=[\p{IsGreek}\p{IsGreekExtended}]))(?<body>.*)$", RegexOptions.Singleline | RegexOptions.CultureInvariant)]
    private static partial Regex VerseRegexFactory();
}
