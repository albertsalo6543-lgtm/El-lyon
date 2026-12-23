using Bible.Api.Domain;
using Microsoft.EntityFrameworkCore;

namespace Bible.Api.Data;

/// <summary>
/// Modelo común. La aplicación usa una de las dos subclases según Database:Provider,
/// porque cada proveedor tiene su propia carpeta de migraciones.
/// </summary>
public abstract class AppDbContext(DbContextOptions options) : DbContext(options)
{
    public DbSet<Language> Languages => Set<Language>();
    public DbSet<Translation> Translations => Set<Translation>();
    public DbSet<Book> Books => Set<Book>();
    public DbSet<ChapterCatalog> ChapterCatalog => Set<ChapterCatalog>();
    public DbSet<Verse> Verses => Set<Verse>();
    public DbSet<Footnote> Footnotes => Set<Footnote>();
    public DbSet<ContentVersion> ContentVersions => Set<ContentVersion>();
    public DbSet<Role> Roles => Set<Role>();
    public DbSet<UserAccount> Users => Set<UserAccount>();
    public DbSet<AuditLog> AuditLogs => Set<AuditLog>();
    public DbSet<AppSetting> AppSettings => Set<AppSetting>();
    public DbSet<DeviceToken> DeviceTokens => Set<DeviceToken>();
    public DbSet<ImportJob> ImportJobs => Set<ImportJob>();
    public DbSet<PushNotification> PushNotifications => Set<PushNotification>();

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        modelBuilder.Entity<Language>(e =>
        {
            e.ToTable("languages");
            e.Property(x => x.Code).HasMaxLength(16);
            e.Property(x => x.Name).HasMaxLength(80);
            e.Property(x => x.NativeName).HasMaxLength(80);
            e.Property(x => x.TextDirection).HasMaxLength(3);
            e.HasIndex(x => x.Code).IsUnique();
        });

        modelBuilder.Entity<Translation>(e =>
        {
            e.ToTable("translations");
            e.Property(x => x.Code).HasMaxLength(32);
            e.Property(x => x.Name).HasMaxLength(200);
            e.Property(x => x.Abbreviation).HasMaxLength(32);
            e.Property(x => x.License).HasMaxLength(500);
            e.Property(x => x.OriginalLanguage).HasMaxLength(8);
            e.Property(x => x.Status).HasMaxLength(16);
            e.HasIndex(x => x.Code).IsUnique();
            e.HasOne(x => x.Language).WithMany(x => x.Translations).HasForeignKey(x => x.LanguageId).OnDelete(DeleteBehavior.Restrict);
        });

        modelBuilder.Entity<Book>(e =>
        {
            e.ToTable("books");
            e.Property(x => x.Testament).HasMaxLength(2);
            e.Property(x => x.Abbreviation).HasMaxLength(16);
            e.Property(x => x.NameEn).HasMaxLength(80);
            e.Property(x => x.NameKo).HasMaxLength(80);
            e.HasIndex(x => x.Number).IsUnique();
            e.HasIndex(x => x.NameKo).IsUnique();
        });

        modelBuilder.Entity<ChapterCatalog>(e =>
        {
            e.ToTable("chapter_catalog");
            e.HasIndex(x => new { x.BookId, x.Chapter }).IsUnique();
            e.HasOne(x => x.Book).WithMany(x => x.Chapters).HasForeignKey(x => x.BookId).OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<Verse>(e =>
        {
            e.ToTable("verses");
            e.Property(x => x.Number).HasColumnName("verse");
            e.HasIndex(x => new { x.TranslationId, x.BookId, x.Chapter, x.Number }).IsUnique();
            e.HasIndex(x => new { x.TranslationId, x.BookId, x.Chapter });
            e.HasOne(x => x.Translation).WithMany(x => x.Verses).HasForeignKey(x => x.TranslationId).OnDelete(DeleteBehavior.Cascade);
            e.HasOne(x => x.Book).WithMany().HasForeignKey(x => x.BookId).OnDelete(DeleteBehavior.Restrict);
        });

        modelBuilder.Entity<Footnote>(e =>
        {
            e.ToTable("footnotes");
            e.Property(x => x.Anchor).HasMaxLength(16);
            e.Property(x => x.Lang).HasMaxLength(8);
            e.HasIndex(x => new { x.VerseId, x.Number }).IsUnique();
            e.HasOne(x => x.Verse).WithMany(x => x.Footnotes).HasForeignKey(x => x.VerseId).OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<ContentVersion>(e =>
        {
            e.ToTable("content_versions");
            e.Property(x => x.Checksum).HasMaxLength(64);
            e.HasIndex(x => new { x.TranslationId, x.Version }).IsUnique();
            e.HasOne(x => x.Translation).WithMany(x => x.ContentVersions).HasForeignKey(x => x.TranslationId).OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<Role>(e =>
        {
            e.ToTable("roles");
            e.Property(x => x.Code).HasMaxLength(32);
            e.Property(x => x.Name).HasMaxLength(80);
            e.HasAlternateKey(x => x.Code);
        });

        modelBuilder.Entity<UserAccount>(e =>
        {
            e.ToTable("users");
            e.Property(x => x.Username).HasMaxLength(80);
            e.Property(x => x.Email).HasMaxLength(200);
            e.Property(x => x.Role).HasMaxLength(32);
            e.HasIndex(x => x.Username).IsUnique();
            e.HasOne<Role>().WithMany().HasForeignKey(x => x.Role).HasPrincipalKey(x => x.Code).OnDelete(DeleteBehavior.Restrict);
        });

        modelBuilder.Entity<AuditLog>(e =>
        {
            e.ToTable("audit_logs");
            e.Property(x => x.EntityType).HasMaxLength(40);
            e.Property(x => x.EntityId).HasMaxLength(80);
            e.Property(x => x.Action).HasMaxLength(40);
            e.HasIndex(x => x.CreatedAt);
            e.HasOne(x => x.User).WithMany().HasForeignKey(x => x.UserId).OnDelete(DeleteBehavior.SetNull);
        });

        modelBuilder.Entity<AppSetting>(e =>
        {
            e.ToTable("app_settings");
            e.HasKey(x => x.Key);
            e.Property(x => x.Key).HasMaxLength(80);
        });

        modelBuilder.Entity<DeviceToken>(e =>
        {
            e.ToTable("device_tokens");
            e.Property(x => x.Token).HasMaxLength(4096);
            e.Property(x => x.Platform).HasMaxLength(16);
            e.Property(x => x.AppVersion).HasMaxLength(32);
            e.Property(x => x.Locale).HasMaxLength(16);
            e.HasIndex(x => x.Token).IsUnique();
        });

        modelBuilder.Entity<ImportJob>(e =>
        {
            e.ToTable("import_jobs");
            e.Property(x => x.FileName).HasMaxLength(260);
            e.Property(x => x.Status).HasMaxLength(16);
            e.Property(x => x.Mode).HasMaxLength(16);
            e.Property(x => x.BatchKey).HasMaxLength(64);
            e.HasIndex(x => x.BatchKey);
        });

        modelBuilder.Entity<PushNotification>(e =>
        {
            e.ToTable("push_notifications");
            e.Property(x => x.Title).HasMaxLength(200);
            e.Property(x => x.Status).HasMaxLength(32);
        });
    }
}
