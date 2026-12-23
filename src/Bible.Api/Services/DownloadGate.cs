using Microsoft.Extensions.Options;

namespace Bible.Api.Services;

public enum DownloadLane
{
    Package,
    Delta
}

public enum DownloadWait
{
    Admitted,
    QueueFull,
    TimedOut
}

public sealed class DownloadOptions
{
    public int PackageSlots { get; set; } = 8;
    public int PackageQueue { get; set; } = 500;
    public int PackageWaitSeconds { get; set; } = 300;
    public int DeltaSlots { get; set; } = 1;
    public int DeltaQueue { get; set; } = 80;
    public int DeltaWaitSeconds { get; set; } = 300;
}

public sealed class DownloadRejectedException(DownloadWait reason, int retryAfterSeconds) : Exception
{
    public DownloadWait Reason { get; } = reason;
    public int RetryAfterSeconds { get; } = retryAfterSeconds;
}

public sealed record DeltaPayload(byte[] Bytes, string Checksum);

public sealed class DownloadAdmission : IDisposable
{
    private DownloadTicket? _ticket;
    public bool IsAdmitted => _ticket != null;
    public DownloadWait Reason { get; private init; }
    public int RetryAfterSeconds { get; private init; }

    public static DownloadAdmission Admit(DownloadTicket ticket) =>
        new() { _ticket = ticket, Reason = DownloadWait.Admitted };

    public static DownloadAdmission Reject(DownloadWait reason, int retryAfterSeconds) =>
        new() { Reason = reason, RetryAfterSeconds = retryAfterSeconds };

    public void Dispose() => _ticket?.Dispose();
}

public sealed class DownloadTicket : IDisposable
{
    private readonly Action _release;
    private int _disposed;

    public DownloadTicket(Action release) => _release = release;

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _disposed, 1) == 0)
            _release();
    }
}

public sealed class DownloadGate
{
    private readonly Lane _package;
    private readonly Lane _delta;
    private readonly ILogger<DownloadGate> _logger;

    public DownloadGate(IOptions<DownloadOptions> options, ILogger<DownloadGate> logger)
    {
        var value = options.Value;
        _package = Lane.Create(value.PackageSlots, value.PackageQueue, value.PackageWaitSeconds);
        _delta = Lane.Create(value.DeltaSlots, value.DeltaQueue, value.DeltaWaitSeconds);
        _logger = logger;
    }

    public async Task<DownloadAdmission> EnterAsync(DownloadLane lane, CancellationToken ct)
    {
        var state = lane == DownloadLane.Package ? _package : _delta;
        var admitted = Interlocked.Increment(ref state.InSystem);
        if (admitted > state.QueueLimit)
        {
            Interlocked.Decrement(ref state.InSystem);
            _logger.LogWarning("Cola de {Lane} llena ({Limit}).", lane, state.QueueLimit);
            return DownloadAdmission.Reject(DownloadWait.QueueFull, state.RetryAfterSeconds);
        }

        try
        {
            if (!await state.Slots.WaitAsync(state.Wait, ct))
            {
                Interlocked.Decrement(ref state.InSystem);
                _logger.LogWarning("Una descarga de {Lane} agotó la espera de {Seconds}s.", lane, (int)state.Wait.TotalSeconds);
                return DownloadAdmission.Reject(DownloadWait.TimedOut, state.RetryAfterSeconds);
            }
        }
        catch
        {
            Interlocked.Decrement(ref state.InSystem);
            throw;
        }

        return DownloadAdmission.Admit(new DownloadTicket(() =>
        {
            state.Slots.Release();
            Interlocked.Decrement(ref state.InSystem);
        }));
    }

    private sealed class Lane
    {
        public SemaphoreSlim Slots { get; private init; } = null!;
        public int QueueLimit { get; private init; }
        public TimeSpan Wait { get; private init; }
        public int RetryAfterSeconds { get; private init; }
        public int InSystem;

        public static Lane Create(int slots, int queue, int waitSeconds)
        {
            slots = Math.Max(1, slots);
            queue = Math.Max(slots, queue);
            waitSeconds = Math.Max(1, waitSeconds);
            return new Lane
            {
                Slots = new SemaphoreSlim(slots, slots),
                QueueLimit = queue,
                Wait = TimeSpan.FromSeconds(waitSeconds),
                RetryAfterSeconds = Math.Clamp(waitSeconds / 10, 10, 60)
            };
        }
    }
}

public sealed class DeltaWork(DownloadGate downloads)
{
    private const int MaxEntries = 2;
    private const int MaxCachedBytes = 32 * 1024 * 1024;
    private readonly object _sync = new();
    private readonly Dictionary<string, DeltaPayload> _done = [];
    private readonly Dictionary<string, Task<DeltaPayload>> _inflight = [];
    private readonly LinkedList<string> _order = new();

    public Task<DeltaPayload> GetAsync(string key, Func<CancellationToken, Task<DeltaPayload>> factory, CancellationToken ct)
    {
        lock (_sync)
        {
            if (_done.TryGetValue(key, out var cached))
            {
                Touch(key);
                return Task.FromResult(cached);
            }

            if (_inflight.TryGetValue(key, out var pending))
                return pending.WaitAsync(ct);

            var source = new TaskCompletionSource<DeltaPayload>(TaskCreationOptions.RunContinuationsAsynchronously);
            _inflight[key] = source.Task;
            _ = Run(key, factory, ct, source);
            return source.Task;
        }
    }

    private async Task Run(string key, Func<CancellationToken, Task<DeltaPayload>> factory, CancellationToken ct, TaskCompletionSource<DeltaPayload> source)
    {
        try
        {
            var admission = await downloads.EnterAsync(DownloadLane.Delta, ct);
            if (!admission.IsAdmitted)
                throw new DownloadRejectedException(admission.Reason, admission.RetryAfterSeconds);

            using (admission)
            {
                var payload = await factory(CancellationToken.None);
                lock (_sync)
                    Remember(key, payload);
                source.TrySetResult(payload);
            }
        }
        catch (Exception ex)
        {
            lock (_sync)
                _inflight.Remove(key);
            source.TrySetException(ex);
        }
    }

    private void Remember(string key, DeltaPayload payload)
    {
        _inflight.Remove(key);
        if (payload.Bytes.Length > MaxCachedBytes)
            return;

        _done[key] = payload;
        _order.AddLast(key);
        while (_order.Count > MaxEntries)
        {
            var oldest = _order.First!.Value;
            _order.RemoveFirst();
            _done.Remove(oldest);
        }
    }

    private void Touch(string key)
    {
        var node = _order.Find(key);
        if (node == null)
            return;
        _order.Remove(node);
        _order.AddLast(node);
    }
}
