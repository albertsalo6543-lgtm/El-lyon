using Bible.Api.Security;

namespace Bible.Api.Services;

public sealed class FileStorage
{
    public FileStorage(IConfiguration configuration, IWebHostEnvironment environment)
    {
        Root = ResolveRoot(configuration, environment);
        Directory.CreateDirectory(Root);
    }

    public static string ResolveRoot(IConfiguration configuration, IHostEnvironment environment)
    {
        var configured = configuration["Storage:Path"];
        return string.IsNullOrWhiteSpace(configured)
            ? Path.Combine(environment.ContentRootPath, "uploads")
            : configured;
    }

    public string Root { get; }

    public string Full(string relative)
    {
        var root = Path.GetFullPath(Root);
        var full = Path.GetFullPath(Path.Combine(root, relative.Replace('/', Path.DirectorySeparatorChar)));
        var prefix = root.EndsWith(Path.DirectorySeparatorChar) ? root : root + Path.DirectorySeparatorChar;
        if (!full.StartsWith(prefix, StringComparison.OrdinalIgnoreCase) && !full.Equals(root, StringComparison.OrdinalIgnoreCase))
            throw new AppException(400, "Ruta de archivo inválida.");
        return full;
    }
}
