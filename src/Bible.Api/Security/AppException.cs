namespace Bible.Api.Security;

public sealed class AppException(int status, string message) : Exception(message)
{
    public int Status { get; } = status;
}

public static class CurrentUser
{
    public static int Id(System.Security.Claims.ClaimsPrincipal user)
    {
        var value = user.FindFirst("sub")?.Value;
        if (!int.TryParse(value, out var id))
            throw new AppException(401, "Sesión inválida.");
        return id;
    }

    public static string Role(System.Security.Claims.ClaimsPrincipal user) =>
        user.FindFirst("role")?.Value ?? "";
}
