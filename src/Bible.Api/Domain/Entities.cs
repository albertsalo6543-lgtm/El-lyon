namespace Bible.Api.Domain;

public static class Roles
{
    public const string Admin = "Admin";
    public const string Editor = "Editor";
    public const string Reviewer = "Reviewer";
    public const string Reader = "Reader";
    public const string Editors = "Admin,Editor,Reviewer";
    public const string Publishers = "Admin,Reviewer";
    public static readonly string[] All = [Admin, Editor, Reviewer, Reader];
}

public static class TranslationStatuses
{
    public const string Draft = "draft";
    public const string Review = "review";
    public const string Published = "published";
}

public static class AutomaticEditions
{
    public static readonly string[] Codes = ["BIBLIA-KO", "BIBLIA-EN", "BIBLIA-ES"];
}

public static class SettingKeys
{
    public const string MinAppVersion = "min_app_version";
    public const string ForceUpdateMessage = "force_update_message";
    public const string ApiBaseUrl = "api_base_url";
    public const string TermsUrl = "terms_url";
    public const string PrivacyUrl = "privacy_url";
    public const string PrivacyContact = "privacy_contact_email";
    /// <summary>JSON de la cuenta de servicio de Firebase (FCM HTTP v1), guardado cifrado.</summary>
    public const string FcmServiceAccount = "fcm_service_account";

    /// <summary>Clave del API heredado de FCM, que Google apagó. Se borra al arrancar.</summary>
    public const string LegacyFcmServerKey = "fcm_server_key";

    public static readonly string[] All =
    [
        MinAppVersion, ForceUpdateMessage, ApiBaseUrl, TermsUrl, PrivacyUrl, PrivacyContact, FcmServiceAccount
    ];
}

public class Language
{
    public int Id { get; set; }
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
    public string NativeName { get; set; } = "";
    public string TextDirection { get; set; } = "ltr";
    public bool IsActive { get; set; } = true;
    public List<Translation> Translations { get; set; } = [];
}

public class Translation
{
    public int Id { get; set; }
    public int LanguageId { get; set; }
    public Language? Language { get; set; }
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
    public string Abbreviation { get; set; } = "";
    public string? License { get; set; }
    public string? Description { get; set; }
    public string? OriginalLanguage { get; set; }
    public bool HasOriginalText { get; set; }
    public int Version { get; set; }
    public string Status { get; set; } = TranslationStatuses.Draft;
    public DateTime? PublishedAt { get; set; }
    public DateTime CreatedAt { get; set; }
    public DateTime UpdatedAt { get; set; }
    public List<Verse> Verses { get; set; } = [];
    public List<ContentVersion> ContentVersions { get; set; } = [];
}

public class Book
{
    public int Id { get; set; }
    public int Number { get; set; }
    public string Testament { get; set; } = "OT";
    public string Abbreviation { get; set; } = "";
    public string NameEn { get; set; } = "";
    public string NameKo { get; set; } = "";
    public int ChaptersCount { get; set; }
    public List<ChapterCatalog> Chapters { get; set; } = [];
}

public class ChapterCatalog
{
    public int Id { get; set; }
    public int BookId { get; set; }
    public Book? Book { get; set; }
    public int Chapter { get; set; }
    public int VerseCount { get; set; }
}

public sealed class RedTextSpan
{
    public string Anchor { get; set; } = "translation";
    public int Start { get; set; }
    public int Length { get; set; }
}

public class Verse
{
    public int Id { get; set; }
    public int TranslationId { get; set; }
    public Translation? Translation { get; set; }
    public int BookId { get; set; }
    public Book? Book { get; set; }
    public int Chapter { get; set; }
    public int Number { get; set; }
    public int VerseEnd { get; set; }
    public string Text { get; set; } = "";
    public string OriginalText { get; set; } = "";
    public string SearchText { get; set; } = "";
    public string OriginalSearchText { get; set; } = "";
    public string RedTextJson { get; set; } = "[]";
    public DateTime UpdatedAt { get; set; }
    public List<Footnote> Footnotes { get; set; } = [];
}

public class Footnote
{
    public int Id { get; set; }
    public int VerseId { get; set; }
    public Verse? Verse { get; set; }
    public int Number { get; set; }
    public string Anchor { get; set; } = "translation";
    public string Content { get; set; } = "";
    public string Lang { get; set; } = "ko";
    public int Position { get; set; }
}

public class ContentVersion
{
    public int Id { get; set; }
    public int TranslationId { get; set; }
    public Translation? Translation { get; set; }
    public int Version { get; set; }
    public DateTime CreatedAt { get; set; }
    public string? Changelog { get; set; }
    public string PackageUrl { get; set; } = "";
    public string PackagePath { get; set; } = "";
    public string? DeltaPath { get; set; }
    public string Checksum { get; set; } = "";
    public long SizeBytes { get; set; }
    public int DownloadCount { get; set; }
}

public class Role
{
    public int Id { get; set; }
    public string Code { get; set; } = "";
    public string Name { get; set; } = "";
}

public class UserAccount
{
    public int Id { get; set; }
    public string Username { get; set; } = "";
    public string Email { get; set; } = "";
    public string PasswordHash { get; set; } = "";
    public string Role { get; set; } = Roles.Reader;
    public bool IsActive { get; set; } = true;
    public int FailedAttempts { get; set; }
    public DateTime? LockoutEnd { get; set; }
    public DateTime? LastActivityAt { get; set; }
    public string? RefreshTokenHash { get; set; }
    public DateTime? RefreshTokenExpires { get; set; }
    public bool MustChangePassword { get; set; }
    public DateTime CreatedAt { get; set; }
}

public class AuditLog
{
    public int Id { get; set; }
    public int? UserId { get; set; }
    public UserAccount? User { get; set; }
    public string EntityType { get; set; } = "";
    public string EntityId { get; set; } = "";
    public string Action { get; set; } = "";
    public string? BeforeJson { get; set; }
    public string? AfterJson { get; set; }
    public DateTime CreatedAt { get; set; }
}

public class AppSetting
{
    public string Key { get; set; } = "";
    public string Value { get; set; } = "";
}

public class DeviceToken
{
    public int Id { get; set; }
    public string Token { get; set; } = "";
    public string Platform { get; set; } = "";
    public string? AppVersion { get; set; }
    public string? Locale { get; set; }
    public DateTime CreatedAt { get; set; }
    public DateTime LastSeenAt { get; set; }
}

public class ImportJob
{
    public int Id { get; set; }
    public string? BatchKey { get; set; }
    public string FileName { get; set; } = "";
    public string? StoredPath { get; set; }
    public int? TranslationId { get; set; }
    public int? BookId { get; set; }
    public int? Chapter { get; set; }
    public string Status { get; set; } = "queued";
    public int Progress { get; set; }
    public string Mode { get; set; } = "replace";
    public int VersesCount { get; set; }
    public int FootnotesCount { get; set; }
    public string? WarningsJson { get; set; }
    public string? ErrorsJson { get; set; }
    public int? UserId { get; set; }
    public DateTime CreatedAt { get; set; }
    public DateTime? CompletedAt { get; set; }
}

public class PushNotification
{
    public int Id { get; set; }
    public string Title { get; set; } = "";
    public string Body { get; set; } = "";
    public int? UserId { get; set; }
    public DateTime CreatedAt { get; set; }
    public string Status { get; set; } = "queued";
    public int TargetCount { get; set; }
    public int SuccessCount { get; set; }
    public int FailureCount { get; set; }
    public string? Error { get; set; }
}
