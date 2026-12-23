using System.Threading.RateLimiting;
using Bible.Api.Data;
using Bible.Api.Domain;
using Bible.Api.Security;
using Bible.Api.Services;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.AspNetCore.HttpOverrides;
using Microsoft.AspNetCore.Identity;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;
using Microsoft.IdentityModel.Tokens;
using System.Net;
using System.Text;
using Microsoft.AspNetCore.DataProtection;

var builder = WebApplication.CreateBuilder(args);
var jwtKey = builder.Configuration["Jwt:Key"] ?? "";
if (jwtKey.Length < 32 || (!builder.Environment.IsDevelopment() &&
    (jwtKey.Contains("DEV-ONLY", StringComparison.Ordinal) || jwtKey.Contains("replace-with", StringComparison.Ordinal) ||
     jwtKey.Contains("CHANGE_ME", StringComparison.Ordinal))))
{
    throw new InvalidOperationException("Configure Jwt:Key con un secreto propio de al menos 32 caracteres.");
}

if (!builder.Environment.IsDevelopment() &&
    (builder.Configuration["Database:ConnectionString"] ?? "").Contains("CHANGE_ME", StringComparison.Ordinal))
{
    throw new InvalidOperationException("Defina la contraseña real de la base en Database:ConnectionString (variable Database__ConnectionString).");
}

builder.Services.AddBibleDatabase(builder.Configuration);

builder.Services.AddSingleton<PasswordHasher<UserAccount>>();
builder.Services.AddSingleton<ImportQueue>();
builder.Services.Configure<DownloadOptions>(builder.Configuration.GetSection("Downloads"));
builder.Services.AddSingleton<DownloadGate>();
builder.Services.AddSingleton<DeltaWork>();
builder.Services.AddScoped<FileStorage>();
builder.Services.AddScoped<AuthService>();
builder.Services.AddScoped<AuditService>();
builder.Services.AddScoped<ChapterStore>();
builder.Services.AddScoped<ImportService>();
builder.Services.AddScoped<NotificationService>();
builder.Services.AddScoped<PublishService>();
builder.Services.AddScoped<FcmCredentialStore>();
builder.Services.AddSingleton<FcmClient>();
builder.Services.AddSingleton<LoginThrottle>();
builder.Services.AddMemoryCache();
builder.Services.AddHostedService<ImportWorker>();
builder.Services.AddHttpClient(FcmClient.HttpClientName, client => client.Timeout = TimeSpan.FromSeconds(30));

// Las claves de Data Protection cifran la credencial de Firebase. Viven junto a los archivos
// subidos (Storage:Path/keys): respáldelas junto con la base, o habrá que volver a cargar el JSON.
var keysPath = Path.Combine(FileStorage.ResolveRoot(builder.Configuration, builder.Environment), "keys");
Directory.CreateDirectory(keysPath);
builder.Services.AddDataProtection()
    .SetApplicationName("bible-api")
    .PersistKeysToFileSystem(new DirectoryInfo(keysPath));

builder.Services.Configure<ForwardedHeadersOptions>(options =>
{
    options.ForwardedHeaders = ForwardedHeaders.XForwardedFor | ForwardedHeaders.XForwardedProto;
    // Por defecto solo se confía en un proxy en 127.0.0.1 (nginx en el mismo servidor).
    // Si nginx está en otro contenedor o equipo, indique su IP en ForwardedHeaders:KnownProxies.
    foreach (var proxy in (builder.Configuration["ForwardedHeaders:KnownProxies"] ?? "")
                 .Split(new[] { ',', ';', ' ' }, StringSplitOptions.RemoveEmptyEntries))
    {
        if (IPAddress.TryParse(proxy, out var address))
            options.KnownProxies.Add(address);
    }
});
builder.Services.AddResponseCompression(options =>
{
    options.EnableForHttps = true;
    options.Providers.Add<Microsoft.AspNetCore.ResponseCompression.GzipCompressionProvider>();
});
builder.Services.Configure<Microsoft.AspNetCore.Http.Json.JsonOptions>(options => JsonDefaults.Apply(options.SerializerOptions));
builder.Services.Configure<Microsoft.AspNetCore.Mvc.JsonOptions>(options => JsonDefaults.Apply(options.JsonSerializerOptions));
builder.Services.Configure<Microsoft.AspNetCore.Http.Features.FormOptions>(options =>
{
    options.MultipartBodyLengthLimit = 80 * 1024 * 1024;
});
builder.WebHost.ConfigureKestrel(options => options.Limits.MaxRequestBodySize = 80 * 1024 * 1024);

builder.Services.AddSingleton(sp =>
{
    var key = sp.GetRequiredService<IConfiguration>()["Jwt:Key"] ?? "";
    return new SymmetricSecurityKey(Encoding.UTF8.GetBytes(key)) { KeyId = "bible-admin" };
});
builder.Services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme)
    .AddJwtBearer();
builder.Services.AddOptions<JwtBearerOptions>(JwtBearerDefaults.AuthenticationScheme)
    .Configure<SymmetricSecurityKey, IConfiguration>((options, signingKey, configuration) =>
    {
        options.MapInboundClaims = false;
        options.TokenValidationParameters = new TokenValidationParameters
        {
            ValidateIssuer = true,
            ValidateAudience = true,
            ValidateLifetime = true,
            ValidateIssuerSigningKey = true,
            ValidIssuer = configuration["Jwt:Issuer"],
            ValidAudience = configuration["Jwt:Audience"],
            IssuerSigningKey = signingKey,
            TryAllIssuerSigningKeys = true,
            ClockSkew = TimeSpan.FromSeconds(30),
            RoleClaimType = "role",
            NameClaimType = "unique_name"
        };
    });
builder.Services.AddAuthorization(options =>
{
    options.FallbackPolicy = new Microsoft.AspNetCore.Authorization.AuthorizationPolicyBuilder()
        .RequireAuthenticatedUser()
        .Build();
});
builder.Services.AddRateLimiter(options =>
{
    options.RejectionStatusCode = StatusCodes.Status429TooManyRequests;
    options.OnRejected = async (context, ct) =>
    {
        context.HttpContext.Response.Headers.RetryAfter = "60";
        await context.HttpContext.Response.WriteAsJsonAsync(
            new { error = "Demasiadas solicitudes. Espere un momento e intente de nuevo." }, JsonDefaults.Options, ct);
    };
    options.AddPolicy(RateLimitPolicies.Public, context => PerIp(context, builder.Configuration.GetValue("RateLimit:PublicPerMinute", 300)));
    options.AddPolicy(RateLimitPolicies.Login, context => PerIp(context, builder.Configuration.GetValue("RateLimit:LoginPerMinute", 10)));
});
builder.Services.AddCors(options =>
{
    options.AddPolicy("public", policy => policy.AllowAnyOrigin().AllowAnyHeader().AllowAnyMethod());
});
builder.Services.AddControllers();
builder.Services.AddEndpointsApiExplorer();
builder.Services.AddSwaggerGen();

var app = builder.Build();

app.UseExceptionHandler(handler => handler.Run(async context =>
{
    var feature = context.Features.Get<Microsoft.AspNetCore.Diagnostics.IExceptionHandlerFeature>();
    var exception = feature?.Error;
    if (exception is AppException appException)
    {
        context.Response.StatusCode = appException.Status;
        await context.Response.WriteAsJsonAsync(new { error = appException.Message }, JsonDefaults.Options);
        return;
    }

    var logger = context.RequestServices.GetRequiredService<ILoggerFactory>().CreateLogger("Bible");
    logger.LogError(exception, "Error no controlado");
    context.Response.StatusCode = StatusCodes.Status500InternalServerError;
    await context.Response.WriteAsJsonAsync(new { error = "Error interno del servidor." }, JsonDefaults.Options);
}));
app.UseForwardedHeaders();
if (!app.Environment.IsDevelopment())
    app.UseHsts();
app.UseMiddleware<SecurityHeadersMiddleware>();
app.UseResponseCompression();
if (app.Environment.IsDevelopment())
{
    app.UseSwagger();
    app.UseSwaggerUI();
}

app.UseDefaultFiles();
app.UseStaticFiles();
app.UseCors();
app.UseAuthentication();
app.UseAuthorization();
app.UseRateLimiter();
app.UseMiddleware<ActivityMiddleware>();
app.MapControllers();
app.MapGet("/", () => Results.Redirect("/admin/")).AllowAnonymous();
app.MapGet("/health", () => Results.Ok(new { status = "ok" })).AllowAnonymous();

using (var scope = app.Services.CreateScope())
{
    var db = scope.ServiceProvider.GetRequiredService<AppDbContext>();
    _ = scope.ServiceProvider.GetRequiredService<FileStorage>();
    await DatabaseMigrator.MigrateAsync(db, app.Logger);
    if (!DatabaseSetup.IsPostgres(app.Configuration))
        await db.Database.ExecuteSqlRawAsync("PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA foreign_keys=ON;");
    else
    {
        try
        {
            await db.Database.ExecuteSqlRawAsync("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
            await db.Database.ExecuteSqlRawAsync("CREATE INDEX IF NOT EXISTS ix_verses_search_trgm ON verses USING gin (search_text gin_trgm_ops);");
            await db.Database.ExecuteSqlRawAsync("CREATE INDEX IF NOT EXISTS ix_verses_original_trgm ON verses USING gin (original_search_text gin_trgm_ops);");
        }
        catch (Exception ex)
        {
            app.Logger.LogWarning(ex, "No se pudo crear el índice de búsqueda de PostgreSQL.");
        }
    }

    var (initialPassword, source) = InitialAdminPassword(app.Configuration, app.Environment);
    var seeded = await DbSeeder.SeedAsync(db, scope.ServiceProvider.GetRequiredService<PasswordHasher<UserAccount>>(), initialPassword);
    if (seeded)
    {
        if (source == "generated")
            app.Logger.LogWarning("Usuario inicial creado: {User}. Contraseña temporal: {Password} (solo se muestra esta vez; deberá cambiarla al entrar).",
                DbSeeder.InitialUser, initialPassword);
        else if (source == "development")
            app.Logger.LogWarning("Usuario inicial creado: {User} / {Password}. Deberá cambiarla al entrar.", DbSeeder.InitialUser, initialPassword);
        else
            app.Logger.LogWarning("Usuario inicial creado: {User} con la contraseña de Seed:AdminPassword. Deberá cambiarla al entrar.", DbSeeder.InitialUser);
    }

    var queue = scope.ServiceProvider.GetRequiredService<ImportQueue>();
    var pending = await db.ImportJobs.Where(j => j.Status == "queued" || j.Status == "running").ToListAsync();
    foreach (var job in pending)
    {
        job.Status = "queued";
        queue.Jobs.Writer.TryWrite(job.Id);
    }

    await db.SaveChangesAsync();
}

app.Run();

static RateLimitPartition<string> PerIp(HttpContext context, int perMinute) =>
    RateLimitPartition.GetFixedWindowLimiter(
        context.Connection.RemoteIpAddress?.ToString() ?? "unknown",
        _ => new FixedWindowRateLimiterOptions
        {
            PermitLimit = Math.Max(1, perMinute),
            Window = TimeSpan.FromMinutes(1),
            QueueLimit = 0
        });

static (string Password, string Source) InitialAdminPassword(IConfiguration configuration, IWebHostEnvironment environment)
{
    var configured = configuration["Seed:AdminPassword"];
    if (!string.IsNullOrWhiteSpace(configured))
    {
        var error = AuthService.ValidatePassword(configured);
        if (error != null)
            throw new InvalidOperationException("Seed:AdminPassword no es válida: " + error);
        return (configured, "configured");
    }

    if (environment.IsDevelopment())
        return (DbSeeder.DevelopmentPassword, "development");

    const string alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    var chars = System.Security.Cryptography.RandomNumberGenerator.GetItems<char>(alphabet, 18);
    // Garantiza letras y números para cumplir la política.
    return (new string(chars) + "a7", "generated");
}

public partial class Program;
