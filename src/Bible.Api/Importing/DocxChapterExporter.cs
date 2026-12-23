using RedTextSpan = Bible.Api.Domain.RedTextSpan;
using System.Globalization;
using DocumentFormat.OpenXml;
using DocumentFormat.OpenXml.Packaging;
using DocumentFormat.OpenXml.Wordprocessing;

namespace Bible.Api.Importing;

public static class DocxChapterExporter
{
    public static byte[] Build(string nameKo, int chapter, IReadOnlyList<ParsedVerse> verses)
    {
        using var stream = new MemoryStream();
        using var doc = WordprocessingDocument.Create(stream, WordprocessingDocumentType.Document);
        var main = doc.AddMainDocumentPart();
            var footnotes = main.AddNewPart<FootnotesPart>();
            footnotes.Footnotes = new Footnotes(
                Separator(-1, FootnoteEndnoteValues.Separator, new SeparatorMark()),
                Separator(0, FootnoteEndnoteValues.ContinuationSeparator, new ContinuationSeparatorMark()));

            var notes = verses
                .SelectMany(v => v.Footnotes)
                .Where(f => f.Number > 0)
                .GroupBy(f => f.Number)
                .Select(g => g.First())
                .OrderBy(f => f.Number);
            foreach (var note in notes)
                footnotes.Footnotes.Append(Note(note));

            var body = new Body();
            body.Append(ParagraphOf($"{nameKo} {chapter}장", rtl: false));
            foreach (var verse in verses.OrderBy(v => v.Number))
            {
                var originalRtl = TextUtil.IsMostlyHebrew(TextUtil.StripMarkers(verse.OriginalText));
                body.Append(ContentParagraph(verse.VerseEnd > verse.Number ? $"{verse.Number}–{verse.VerseEnd}" : verse.Number.ToString(CultureInfo.InvariantCulture), verse.OriginalText, originalRtl, verse.RedText.Where(s => s.Anchor == "original").ToList()));
                body.Append(ContentParagraph(null, verse.Text, rtl: false, verse.RedText.Where(s => s.Anchor == "translation").ToList()));
            }

            body.Append(new SectionProperties());
            main.Document = new Document(body);
        footnotes.Footnotes.Save();
        main.Document.Save();
        doc.Save();
        return stream.ToArray();
    }

    private static Footnote Separator(int id, FootnoteEndnoteValues type, OpenXmlElement mark) =>
        new(new Paragraph(new Run(mark))) { Type = type, Id = id };

    private static Footnote Note(ParsedFootnote note)
    {
        var footnote = new Footnote { Id = note.Number };
        var rtl = note.Lang == "he";
        var lines = string.IsNullOrEmpty(note.Content) ? [""] : note.Content.Split('\n');
        for (var i = 0; i < lines.Length; i++)
        {
            var paragraph = new Paragraph();
            if (rtl)
                paragraph.ParagraphProperties = new ParagraphProperties(new BiDi());
            if (i == 0)
                paragraph.Append(new Run(new FootnoteReferenceMark()));
            AppendText(paragraph, lines[i], rtl);
            footnote.Append(paragraph);
        }

        return footnote;
    }

    private static Paragraph ContentParagraph(string? number, string text, bool rtl, IReadOnlyList<RedTextSpan>? redText = null)
    {
        var paragraph = new Paragraph();
        if (rtl)
            paragraph.ParagraphProperties = new ParagraphProperties(new BiDi());
        if (number != null)
            AppendText(paragraph, number + ". ", rtl);

        var index = 0;
        foreach (System.Text.RegularExpressions.Match match in TextUtil.MarkerRegex.Matches(text ?? ""))
        {
            AppendStyled(paragraph, text ?? "", index, match.Index, rtl, redText);
            var id = int.Parse(match.Groups[1].Value, CultureInfo.InvariantCulture);
            var run = new Run();
            if (rtl)
                run.Append(new RunProperties(new RightToLeftText()));
            run.Append(new FootnoteReference { Id = id });
            paragraph.Append(run);
            index = match.Index + match.Length;
        }

        AppendStyled(paragraph, text ?? "", index, text?.Length ?? 0, rtl, redText);
        return paragraph;
    }

    private static void AppendStyled(Paragraph paragraph, string text, int start, int end, bool rtl, IReadOnlyList<RedTextSpan>? spans)
    {
        var cursor = start;
        foreach (var span in (spans ?? []).OrderBy(s => s.Start))
        {
            var a = Math.Max(cursor, span.Start); var b = Math.Min(end, span.Start + span.Length);
            if (a >= b) continue;
            AppendText(paragraph, text[cursor..a], rtl);
            var run = new Run(new RunProperties(new Color { Val = "FF0000" }), new Text(text[a..b]) { Space = SpaceProcessingModeValues.Preserve });
            if (rtl) run.RunProperties!.Append(new RightToLeftText());
            paragraph.Append(run); cursor = b;
        }
        AppendText(paragraph, text[cursor..end], rtl);
    }

    private static Paragraph ParagraphOf(string text, bool rtl)
    {
        var paragraph = new Paragraph();
        AppendText(paragraph, text, rtl);
        return paragraph;
    }

    private static void AppendText(Paragraph paragraph, string value, bool rtl)
    {
        if (value.Length == 0)
            return;

        var run = new Run();
        if (rtl)
            run.Append(new RunProperties(new RightToLeftText()));
        var text = new Text(value) { Space = SpaceProcessingModeValues.Preserve };
        run.Append(text);
        paragraph.Append(run);
    }
}
