namespace Bible.Api.Security;

public static class RateLimitPolicies
{
    public const string Public = "public";
    public const string Login = "login";
}

/// <summary>
/// Cabeceras de seguridad. La CSP limita los scripts del panel a este servidor y a los CDN
/// que carga index.html (jsDelivr y DataTables); si agrega otro CDN, súmelo aquí.
/// </summary>
public sealed class SecurityHeadersMiddleware(RequestDelegate next)
{
    private const string Cdn = "https://cdn.jsdelivr.net https://cdn.datatables.net";

    private static readonly string Policy = string.Join("; ",
        "default-src 'self'",
        $"script-src 'self' {Cdn}",
        $"style-src 'self' 'unsafe-inline' {Cdn}",
        $"font-src 'self' data: {Cdn}",
        "img-src 'self' data: blob:",
        "connect-src 'self'",
        "object-src 'none'",
        "base-uri 'self'",
        "form-action 'self'",
        "frame-ancestors 'none'");

    public Task InvokeAsync(HttpContext context)
    {
        context.Response.OnStarting(() =>
        {
            var headers = context.Response.Headers;
            headers["X-Content-Type-Options"] = "nosniff";
            headers["X-Frame-Options"] = "DENY";
            headers["Referrer-Policy"] = "no-referrer";
            headers["Permissions-Policy"] = "camera=(), microphone=(), geolocation=()";
            if (!context.Request.Path.StartsWithSegments("/swagger"))
                headers["Content-Security-Policy"] = Policy;
            if (context.Request.Path.StartsWithSegments("/api/admin"))
                headers.CacheControl = "no-store";
            return Task.CompletedTask;
        });
        return next(context);
    }
}
