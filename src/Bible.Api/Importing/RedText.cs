using System.Text;
using Bible.Api.Domain;

namespace Bible.Api.Importing;

public static class RedText
{
    public const char Open = '\uE010', Close = '\uE011';
    public static string Extract(string text, string anchor, List<RedTextSpan> spans)
    {
        if (!text.Contains(Open) && !text.Contains(Close)) return text;
        spans.RemoveAll(s => s.Anchor == anchor);
        var output = new StringBuilder();
        var start = -1;
        foreach (var c in text)
        {
            if (c == Open) { start = output.Length; continue; }
            if (c == Close)
            {
                if (start >= 0 && output.Length > start) spans.Add(new() { Anchor = anchor, Start = start, Length = output.Length - start });
                start = -1; continue;
            }
            output.Append(c);
        }
        return output.ToString();
    }
}
