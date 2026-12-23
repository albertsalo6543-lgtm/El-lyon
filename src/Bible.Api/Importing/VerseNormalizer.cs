using System.Globalization;
using System.Text.RegularExpressions;

namespace Bible.Api.Importing;

public static partial class VerseNormalizer
{
    public static void Refresh(ParsedVerse verse)
    {
        verse.OriginalText = TextUtil.Normalize(verse.OriginalText);
        verse.Text = TextUtil.Normalize(verse.Text);
        verse.OriginalText = RedText.Extract(verse.OriginalText, "original", verse.RedText);
        verse.Text = RedText.Extract(verse.Text, "translation", verse.RedText);
        verse.RedText = verse.RedText.Where(span => span.Anchor is "original" or "translation" && span.Start >= 0 && span.Length > 0 &&
            (long)span.Start + span.Length <= (span.Anchor == "original" ? verse.OriginalText.Length : verse.Text.Length)).ToList();
        var existing = verse.Footnotes
            .GroupBy(f => f.Number)
            .ToDictionary(g => g.Key, g => g.First());
        var result = new List<ParsedFootnote>();
        var seen = new HashSet<int>();

        void Scan(string text, string anchor)
        {
            foreach (Match match in TextUtil.MarkerRegex.Matches(text))
            {
                var number = int.Parse(match.Groups[1].Value, CultureInfo.InvariantCulture);
                if (!seen.Add(number))
                    continue;

                existing.TryGetValue(number, out var previous);
                var content = TextUtil.Normalize(previous?.Content);
                result.Add(new ParsedFootnote
                {
                    Number = number,
                    Anchor = anchor,
                    Content = content,
                    Lang = Lang(previous?.Lang, content),
                    Position = match.Index,
                    Missing = (previous == null || previous.Missing) && string.IsNullOrWhiteSpace(content)
                });
            }
        }

        Scan(verse.OriginalText, "original");
        Scan(verse.Text, "translation");
        foreach (var extra in verse.Footnotes.Where(f => !seen.Contains(f.Number)))
        {
            extra.Content = TextUtil.Normalize(extra.Content);
            extra.Lang = Lang(extra.Lang, extra.Content);
            extra.Position = -1;
            extra.Anchor = extra.Anchor is "original" or "translation" ? extra.Anchor : "translation";
            result.Add(extra);
        }

        verse.Footnotes = result;
    }

    public static string Lang(string? lang, string content) =>
        lang is "ko" or "en" or "es" or "grc" or "he" or "mixed" ? lang : TextUtil.DetectLang(content);
}

public static partial class ChapterValidator
{
    public static void VerifyAutomaticImport(IReadOnlyList<ParsedVerse> verses, List<string> errors, List<string>? warnings = null)
    {
        var hasOriginal = verses.Any(v => !string.IsNullOrWhiteSpace(TextUtil.StripMarkers(v.OriginalText)));
        foreach (var verse in verses)
        {
            if (TextUtil.IsBiblicalOriginal(verse.Text))
                errors.Add($"El original no puede ocupar el campo de traducción del versículo {verse.Number}.");
            if (string.IsNullOrWhiteSpace(TextUtil.StripMarkers(verse.Text)))
                (warnings ?? errors).Add($"Falta una traducción separada para el versículo {verse.Number}.");
            if (hasOriginal && !TextUtil.IsBiblicalOriginal(verse.OriginalText))
                (warnings ?? errors).Add($"Falta el original hebreo o griego del versículo {verse.Number}.");
        }
    }

    public static void Apply(IReadOnlyList<ParsedVerse> verses, int? expected, List<string> errors, List<string> warnings,
        string? translationLanguage = "ko", bool expectOriginal = true, bool allowIncomplete = false)
    {
        if (verses.Count == 0)
        {
            errors.Add("El capítulo no contiene versículos.");
            return;
        }

        if (verses.Count > 200)
            errors.Add("Un capítulo no puede tener más de 200 versículos.");

        foreach (var duplicate in verses.GroupBy(v => v.Number).Where(g => g.Count() > 1))
            errors.Add($"El versículo {duplicate.Key} está duplicado.");

        foreach (var verse in verses.Where(v => v.VerseEnd != 0 && (v.VerseEnd < v.Number || v.VerseEnd > 200)))
            errors.Add($"El rango del versículo {verse.Number} es inválido.");
        var coverage = verses.Where(v => v.Number > 0 && Math.Max(v.Number, v.VerseEnd) <= 200)
            .SelectMany(v => Enumerable.Range(v.Number, Math.Max(v.Number, v.VerseEnd) - v.Number + 1)).ToList();
        foreach (var overlap in coverage.GroupBy(n => n).Where(g => g.Count() > 1))
            if (verses.Count(v => v.Number == overlap.Key) < 2)
                errors.Add($"Los rangos se superponen en el versículo {overlap.Key}.");
        var numbers = coverage.ToHashSet();
        if (verses.Any(v => v.Number < 1))
            errors.Add("Los números de versículo deben ser mayores que cero.");

        var incomplete = allowIncomplete ? warnings : errors;
        var positive = numbers.Where(n => n > 0).ToList();
        if (positive.Count > 0)
        {
            if (!numbers.Contains(1))
                incomplete.Add("Los versículos deben empezar en 1.");
            var max = positive.Max();
            for (var i = 1; i <= max; i++)
            {
                if (!numbers.Contains(i))
                    incomplete.Add($"Falta el versículo {i}.");
            }

            if (expected != null && (max != expected || numbers.Count != expected))
                (allowIncomplete ? warnings : errors).Add($"El catálogo indica {expected} versículos y el capítulo cubre {numbers.Count} (hasta el {max}).");
        }

        foreach (var verse in verses.OrderBy(v => v.Number))
        {
            var original = TextUtil.StripMarkers(verse.OriginalText);
            var translation = TextUtil.StripMarkers(verse.Text);
            if (expectOriginal && string.IsNullOrWhiteSpace(original))
                warnings.Add($"El versículo {verse.Number} no tiene texto original.");
            else if (!string.IsNullOrWhiteSpace(original) && !TextUtil.IsMostlyGreek(original) && !TextUtil.IsMostlyHebrew(original))
                warnings.Add($"El original del versículo {verse.Number} no es mayoritariamente griego ni hebreo.");

            if (string.IsNullOrWhiteSpace(translation))
                warnings.Add($"El versículo {verse.Number} no tiene traducción.");
            else if (translationLanguage == "ko" && !TextUtil.IsMostlyHangul(translation))
                warnings.Add($"La traducción del versículo {verse.Number} no es mayoritariamente coreana.");

            if (TextUtil.HasDisallowedControl(verse.OriginalText) || TextUtil.HasDisallowedControl(verse.Text))
                warnings.Add($"El versículo {verse.Number} contiene caracteres de control.");

            var refs = Refs(verse.OriginalText).Concat(Refs(verse.Text)).ToList();
            foreach (var duplicate in refs.GroupBy(x => x).Where(g => g.Count() > 1))
                warnings.Add($"La nota {duplicate.Key} está referenciada más de una vez en el versículo {verse.Number}.");

            var refSet = refs.ToHashSet();
            foreach (var id in refSet)
            {
                var note = verse.Footnotes.FirstOrDefault(f => f.Number == id);
                if (note == null || note.Missing || string.IsNullOrWhiteSpace(note.Content))
                    (allowIncomplete ? warnings : errors).Add($"La nota {id} del versículo {verse.Number} no existe o no tiene contenido.");
            }

            foreach (var note in verse.Footnotes)
            {
                if (note.Number < 1)
                    errors.Add($"La nota {note.Number} del versículo {verse.Number} tiene un número inválido.");
                if (!refSet.Contains(note.Number))
                    warnings.Add($"La nota {note.Number} del versículo {verse.Number} no está referenciada.");
                if (note.Anchor is not ("original" or "translation"))
                    errors.Add($"La nota {note.Number} tiene un ancla inválida.");
                if (note.Lang is not ("ko" or "en" or "es" or "grc" or "he" or "mixed"))
                    errors.Add($"La nota {note.Number} tiene un idioma inválido.");
                if (!string.IsNullOrWhiteSpace(note.Content))
                {
                    var detected = TextUtil.DetectLang(note.Content, note.Lang);
                    if (detected != note.Lang)
                        warnings.Add($"La nota {note.Number} está marcada como {note.Lang} y el texto parece {detected}.");
                }

                if (TextUtil.HasDisallowedControl(note.Content))
                    warnings.Add($"La nota {note.Number} contiene caracteres de control.");
            }
        }
    }

    private static IEnumerable<int> Refs(string text) =>
        TextUtil.MarkerRegex.Matches(text).Select(m => int.Parse(m.Groups[1].Value, System.Globalization.CultureInfo.InvariantCulture));
}
