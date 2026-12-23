namespace Bible.Api.Importing;

public static class DocxFilePolicy
{
    public const long MaxDocxBytes = 40 * 1024 * 1024;
    public const long MaxZipBytes = 80 * 1024 * 1024;

    public static string? Validate(string fileName, string? contentType, long length, ReadOnlySpan<byte> header, bool zipAllowed)
    {
        var ext = Path.GetExtension(fileName).ToLowerInvariant();
        if (ext is ".doc" or ".docm")
            return "Solo se aceptan archivos .docx. Los formatos .doc y .docm están rechazados.";

        if (ext == ".zip" && !zipAllowed)
            return "La vista previa admite un .docx. Use la carga por lote para un .zip.";

        if (ext != ".docx" && ext != ".zip")
            return "El archivo debe ser .docx.";

        if (length <= 0)
            return "El archivo está vacío.";

        if (ext == ".docx" && length > MaxDocxBytes)
            return "El archivo supera el máximo de 40 MB.";

        if (ext == ".zip" && length > MaxZipBytes)
            return "El ZIP supera el máximo de 80 MB.";

        if (header.Length < 4 || header[0] != 0x50 || header[1] != 0x4B)
            return "La firma del archivo no es un ZIP válido.";

        // Browser MIME values depend on the installed office software (for example
        // Hancom reports application/haansoftdocx). They are client-supplied hints,
        // not proof of content. The worker opens the actual OpenXML package and
        // rejects malformed documents and macros before committing any verses.
        return null;
    }
}
