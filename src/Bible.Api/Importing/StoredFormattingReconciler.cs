using Bible.Api.Domain;

namespace Bible.Api.Importing;

/// <summary>Recovers only formatting from a stored import whose destination was already reviewed.</summary>
public static class StoredFormattingReconciler
{
    public static List<(Verse Target, ParsedVerse Source)> MatchExactChapter(
        IReadOnlyList<Verse> target, IReadOnlyList<ParsedVerse> source)
    {
        if (target.Count == 0 || target.Count != source.Count || target.Select(v => v.Number).Distinct().Count() != target.Count)
            return [];
        var ordered = target.OrderBy(v => v.Number).ToList();
        var result = new List<(Verse, ParsedVerse)>();
        for (var i = 0; i < source.Count; i++)
        {
            var current = ordered[i]; var word = source[i];
            if (current.Text != word.Text || current.OriginalText != word.OriginalText || current.VerseEnd != word.VerseEnd)
                return [];
            var a = current.Footnotes.OrderBy(n => n.Number).Select(n => (n.Number,n.Anchor,n.Content,n.Lang,n.Position));
            var b = word.Footnotes.OrderBy(n => n.Number).Select(n => (n.Number,n.Anchor,n.Content,n.Lang,n.Position));
            if (!a.SequenceEqual(b)) return [];
            if (word.RedText.Any(span => span.Anchor is not ("original" or "translation") || span.Start < 0 || span.Length <= 0 ||
                (long)span.Start + span.Length > (span.Anchor == "original" ? current.OriginalText.Length : current.Text.Length)))
                return [];
            result.Add((current,word));
        }
        return result;
    }
}
