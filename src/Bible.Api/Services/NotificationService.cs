using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Security;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Services;

public sealed class NotificationService(AppDbContext db, FcmCredentialStore credentials, FcmClient fcm)
{
    public async Task<PushNotification> SendAsync(int userId, string title, string body, CancellationToken ct)
    {
        var tokens = await db.DeviceTokens.AsNoTracking().Select(t => t.Token).ToListAsync(ct);
        // "install:" son identificadores de instalación sin token de Firebase: no reciben push.
        var pushTokens = tokens.Where(token => !token.StartsWith("install:", StringComparison.Ordinal)).Distinct().ToList();
        var note = new PushNotification
        {
            Title = title.Trim(),
            Body = body.Trim(),
            UserId = userId,
            CreatedAt = DateTime.UtcNow,
            TargetCount = pushTokens.Count,
            Status = "queued"
        };

        FcmServiceAccount? account = null;
        try
        {
            account = await credentials.LoadAsync(ct);
        }
        catch (AppException ex)
        {
            note.Status = "invalid_key";
            note.Error = ex.Message;
        }

        if (note.Status == "invalid_key")
            note.FailureCount = pushTokens.Count;
        else if (account == null)
        {
            note.Status = "not_configured";
            note.Error = "FCM no está configurado. Cargue el JSON de la cuenta de servicio en Configuración.";
        }
        else if (pushTokens.Count == 0)
        {
            note.Status = "no_devices";
        }
        else
        {
            try
            {
                var result = await fcm.SendAsync(account, pushTokens, note.Title, note.Body, ct);
                note.SuccessCount = result.Success;
                note.FailureCount = result.Failure;
                note.Status = result.Failure == 0 ? "sent" : result.Success > 0 ? "partial" : "error";
                note.Error = result.FirstError ?? (result.InvalidTokens.Count > 0
                    ? $"Se quitaron {result.InvalidTokens.Count} dispositivos que ya no están registrados."
                    : null);
                if (result.InvalidTokens.Count > 0)
                {
                    var stale = result.InvalidTokens.ToList();
                    await db.DeviceTokens.Where(d => stale.Contains(d.Token)).ExecuteDeleteAsync(ct);
                }
            }
            catch (Exception ex) when (ex is InvalidOperationException or HttpRequestException or TaskCanceledException)
            {
                note.Status = "error";
                note.FailureCount = pushTokens.Count;
                note.Error = ex.Message;
            }
        }

        if (note.Error is { Length: > 500 })
            note.Error = note.Error[..500];
        db.PushNotifications.Add(note);
        await db.SaveChangesAsync(ct);
        return note;
    }
}
