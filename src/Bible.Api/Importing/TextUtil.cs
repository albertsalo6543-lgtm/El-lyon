using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Bible.Api.Importing;

public static partial class TextUtil
{
    public static readonly Regex MarkerRegex = MarkerRegexFactory();
    public static readonly Regex SentinelRegex = SentinelRegexFactory();

    public static string Normalize(string? value)
    {
        if (string.IsNullOrEmpty(value))
            return "";

        var text = value.Normalize(NormalizationForm.FormC);
        text = text.Replace('\t', ' ').Replace('\r', ' ').Replace('\n', ' ').Trim();
        return Spaces().Replace(text, " ");
    }

    public static string StripMarkers(string? value) =>
        MarkerRegex.Replace(value ?? "", "");

    public static string ApplyMarkers(string text, IEnumerable<(int Position, int Id)> notes)
    {
        var ordered = notes.OrderBy(n => n.Position).ThenBy(n => n.Id).ToList();
        var sb = new StringBuilder();
        var cursor = 0;
        foreach (var note in ordered)
        {
            var pos = Math.Clamp(note.Position, 0, text.Length);
            if (pos < cursor)
                pos = cursor;
            sb.Append(text, cursor, pos - cursor);
            sb.Append('\uE000').Append(note.Id.ToString(CultureInfo.InvariantCulture)).Append('\uE001');
            cursor = pos;
        }

        sb.Append(text, cursor, text.Length - cursor);
        return SentinelRegex.Replace(Normalize(sb.ToString()), "{{fn:$1}}");
    }

    public static bool IsGreek(char c) => c is >= '\u0370' and <= '\u03FF' or >= '\u1F00' and <= '\u1FFF';

    public static bool IsHangul(char c) =>
        c is >= '\uAC00' and <= '\uD7AF' or >= '\u1100' and <= '\u11FF' or >= '\u3130' and <= '\u318F';

    public static bool IsHebrew(char c) => c is >= '\u0590' and <= '\u05FF' or >= '\uFB1D' and <= '\uFB4F';

    public static bool IsSyriac(char c) => c is >= '\u0700' and <= '\u074F';

    public static bool IsLatin(char c) =>
        c is (>= 'A' and <= 'Z') or (>= 'a' and <= 'z') or (>= '\u00C0' and <= '\u024F');

    public static bool IsMostlyGreek(string? text) => Majority(text, IsGreek);

    public static bool IsMostlyHebrew(string? text) => Majority(text, c => IsHebrew(c) || IsSyriac(c));

    public static bool IsBiblicalOriginal(string? text) => IsMostlyGreek(text) || IsMostlyHebrew(text);

    public static bool IsMostlyHangul(string? text) => Majority(text, IsHangul);

    public static string DetectLang(string? content, string? fallback = null)
    {
        var ko = 0;
        var grc = 0;
        var he = 0;
        foreach (var c in content ?? "")
        {
            if (IsHangul(c)) ko++;
            else if (IsGreek(c)) grc++;
            else if (IsHebrew(c) || IsSyriac(c)) he++;
        }

        var kinds = (ko > 0 ? 1 : 0) + (grc > 0 ? 1 : 0) + (he > 0 ? 1 : 0);
        if (kinds > 1) return "mixed";
        if (he > 0) return "he";
        if (grc > 0) return "grc";
        return ko == 0 && fallback is ("en" or "es") ? fallback : "ko";
    }

    public static bool HasDisallowedControl(string? text) =>
        text?.Any(c => char.IsControl(c)) == true;

    public static string Snippet(string? text)
    {
        var value = (text ?? "").Trim().Replace('\n', ' ');
        return value.Length <= 48 ? value : value[..48] + "…";
    }

    private static bool Majority(string? text, Func<char, bool> match)
    {
        var hits = 0;
        var other = 0;
        foreach (var c in StripMarkers(text))
        {
            if (match(c)) hits++;
            else if (IsHangul(c) || IsGreek(c) || IsHebrew(c) || IsSyriac(c) || IsLatin(c)) other++;
        }

        return hits > 0 && hits > other;
    }

    [GeneratedRegex(@"\{\{fn:(\d+)\}\}", RegexOptions.CultureInvariant)]
    private static partial Regex MarkerRegexFactory();

    [GeneratedRegex("\uE000(\\d+)\uE001", RegexOptions.CultureInvariant)]
    private static partial Regex SentinelRegexFactory();

    [GeneratedRegex("[ ]{2,}", RegexOptions.CultureInvariant)]
    private static partial Regex Spaces();
}
