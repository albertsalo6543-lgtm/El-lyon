using Bible.Api.Data;
using Bible.Api.Security;
using Bible.Api.Services;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Controllers;

public sealed class LoginRequest
{
    public string Username { get; set; } = "";
    public string Password { get; set; } = "";
}

public sealed class RefreshRequest
{
    /// <summary>Opcional: clientes que no usan cookies pueden mandarlo aquí.</summary>
    public string? RefreshToken { get; set; }
}

public sealed class PasswordRequest
{
    public string CurrentPassword { get; set; } = "";
    public string NextPassword { get; set; } = "";
}

[ApiController]
[Authorize]
[Route("api/admin/auth")]
public sealed class AuthController(AuthService auth, AppDbContext db) : ControllerBase
{
    [AllowAnonymous]
    [EnableRateLimiting(RateLimitPolicies.Login)]
    [HttpPost("login")]
    public async Task<ActionResult<AuthResponse>> Login([FromBody] LoginRequest request, CancellationToken ct)
    {
        var ip = HttpContext.Connection.RemoteIpAddress?.ToString() ?? "unknown";
        return Ok(Issue(await auth.LoginAsync(request.Username, request.Password, ip, ct)));
    }

    [AllowAnonymous]
    [EnableRateLimiting(RateLimitPolicies.Login)]
    [HttpPost("refresh")]
    public async Task<ActionResult<AuthResponse>> Refresh([FromBody] RefreshRequest? request, CancellationToken ct)
    {
        var token = Request.Cookies[RefreshCookie.Name];
        if (string.IsNullOrEmpty(token))
            token = request?.RefreshToken;
        try
        {
            return Ok(Issue(await auth.RefreshAsync(token ?? "", ct)));
        }
        catch (AppException)
        {
            RefreshCookie.Clear(Response, Request);
            throw;
        }
    }

    [HttpPost("logout")]
    public async Task<IActionResult> Logout(CancellationToken ct)
    {
        await auth.LogoutAsync(CurrentUser.Id(User), ct);
        RefreshCookie.Clear(Response, Request);
        return NoContent();
    }

    [HttpGet("me")]
    public async Task<IActionResult> Me(CancellationToken ct)
    {
        var id = CurrentUser.Id(User);
        var user = await db.Users.AsNoTracking().FirstAsync(u => u.Id == id, ct);
        return Ok(auth.ToUser(user));
    }

    [HttpPost("ping")]
    public IActionResult Ping() => NoContent();

    [HttpPost("password")]
    public async Task<ActionResult<AuthResponse>> Password([FromBody] PasswordRequest request, CancellationToken ct) =>
        Ok(Issue(await auth.ChangePasswordAsync(CurrentUser.Id(User), request.CurrentPassword, request.NextPassword, ct)));

    private AuthResponse Issue(AuthResult result)
    {
        RefreshCookie.Write(Response, Request, result.RefreshToken, result.RefreshExpires);
        return result.Response;
    }
}

public static class RefreshCookie
{
    public const string Name = "bible_refresh";
    private const string Path = "/api/admin/auth";

    public static void Write(HttpResponse response, HttpRequest request, string token, DateTime expires) =>
        response.Cookies.Append(Name, token, Options(request, expires));

    public static void Clear(HttpResponse response, HttpRequest request) =>
        response.Cookies.Delete(Name, Options(request, DateTime.UnixEpoch));

    private static CookieOptions Options(HttpRequest request, DateTime expires) => new()
    {
        HttpOnly = true,
        Secure = request.IsHttps,
        SameSite = SameSiteMode.Strict,
        Path = Path,
        Expires = expires,
        IsEssential = true
    };
}
