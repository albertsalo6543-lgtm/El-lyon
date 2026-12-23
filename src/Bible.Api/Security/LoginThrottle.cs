using Microsoft.Extensions.Caching.Memory;

namespace Bible.Api.Services;

/// <summary>
/// Cuenta los intentos fallidos por usuario + IP en memoria. Tras Jwt:MaxFailed fallos,
/// esa IP no puede intentar con ese usuario durante Jwt:LockoutMinutes.
/// Así un atacante no bloquea la cuenta para todos, solo para sí mismo.
/// </summary>
public sealed class LoginThrottle(IMemoryCache cache, IConfiguration configuration)
{
    private sealed class Counter
    {
        public int Failures;
        public DateTime? BlockedUntil;
    }

    public bool IsBlocked(string username, string ip)
    {
        if (!cache.TryGetValue(Key(username, ip), out Counter? counter) || counter == null)
            return false;
        lock (counter)
            return counter.BlockedUntil != null && counter.BlockedUntil > DateTime.UtcNow;
    }

    public void RegisterFailure(string username, string ip)
    {
        var window = TimeSpan.FromMinutes(configuration.GetValue("Jwt:LockoutMinutes", 15));
        var counter = cache.GetOrCreate(Key(username, ip), entry =>
        {
            entry.AbsoluteExpirationRelativeToNow = window;
            entry.Size = 1;
            return new Counter();
        })!;

        lock (counter)
        {
            counter.Failures++;
            if (counter.Failures >= configuration.GetValue("Jwt:MaxFailed", 5))
            {
                counter.BlockedUntil = DateTime.UtcNow.Add(window);
                // La entrada debe durar al menos lo que dura el bloqueo.
                cache.Set(Key(username, ip), counter, new MemoryCacheEntryOptions { AbsoluteExpirationRelativeToNow = window, Size = 1 });
            }
        }
    }

    public void Reset(string username, string ip) => cache.Remove(Key(username, ip));

    private static string Key(string username, string ip) => $"login:{username}|{ip}";
}
