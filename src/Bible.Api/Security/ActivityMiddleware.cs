using System.Text.Json;
using Bible.Api.Data;
using Bible.Api.Services;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Security;

public sealed class ActivityMiddleware(RequestDelegate next)
{
    public async Task InvokeAsync(HttpContext context, AppDbContext db, IConfiguration configuration)
    {
        if (context.User.Identity?.IsAuthenticated == true)
        {
            var idValue = context.User.FindFirst("sub")?.Value;
            if (!int.TryParse(idValue, out var id))
            {
                await Write(context, 401, "Sesión inválida.");
                return;
            }

            var user = await db.Users.FirstOrDefaultAsync(u => u.Id == id, context.RequestAborted);
            var idle = configuration.GetValue("Jwt:IdleMinutes", 20);
            if (user == null || !user.IsActive)
            {
                await Write(context, 401, "Sesión inválida.");
                return;
            }

            if (user.LastActivityAt != null && user.LastActivityAt < DateTime.UtcNow.AddMinutes(-idle))
            {
                user.RefreshTokenHash = null;
                user.RefreshTokenExpires = null;
                await db.SaveChangesAsync(context.RequestAborted);
                await Write(context, 401, "La sesión se cerró por inactividad.");
                return;
            }

            if (user.MustChangePassword && !AllowedBeforePasswordChange(context.Request.Path))
            {
                await Write(context, 403, "Debe cambiar la contraseña antes de continuar.", "password_change_required");
                return;
            }

            if (user.LastActivityAt == null || user.LastActivityAt < DateTime.UtcNow.AddSeconds(-60))
            {
                user.LastActivityAt = DateTime.UtcNow;
                await db.SaveChangesAsync(context.RequestAborted);
            }
        }

        await next(context);
    }

    private static readonly string[] PasswordChangePaths =
    [
        "/api/admin/auth/me", "/api/admin/auth/password", "/api/admin/auth/logout",
        "/api/admin/auth/ping", "/api/admin/auth/refresh"
    ];

    private static bool AllowedBeforePasswordChange(PathString path) =>
        PasswordChangePaths.Any(p => path.Equals(p, StringComparison.OrdinalIgnoreCase));

    private static Task Write(HttpContext context, int status, string error, string? code = null)
    {
        context.Response.StatusCode = status;
        context.Response.ContentType = "application/json";
        return context.Response.WriteAsync(JsonSerializer.Serialize(new { error, code }, JsonDefaults.Options));
    }
}
