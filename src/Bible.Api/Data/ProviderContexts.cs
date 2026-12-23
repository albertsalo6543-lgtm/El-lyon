using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Design;

namespace Bible.Api.Data;

public sealed class SqliteAppDbContext(DbContextOptions<SqliteAppDbContext> options) : AppDbContext(options);

public sealed class PostgresAppDbContext(DbContextOptions<PostgresAppDbContext> options) : AppDbContext(options);

public static class DatabaseSetup
{
    public static bool IsPostgres(IConfiguration configuration) =>
        (configuration["Database:Provider"] ?? "Sqlite").Equals("Postgres", StringComparison.OrdinalIgnoreCase);

    public static IServiceCollection AddBibleDatabase(this IServiceCollection services, IConfiguration configuration)
    {
        var connectionString = configuration["Database:ConnectionString"] ?? "Data Source=bible.db";
        if (IsPostgres(configuration))
            services.AddDbContext<AppDbContext, PostgresAppDbContext>(options => ConfigurePostgres(options, connectionString));
        else
            services.AddDbContext<AppDbContext, SqliteAppDbContext>(options => ConfigureSqlite(options, connectionString));
        return services;
    }

    public static void ConfigureSqlite(DbContextOptionsBuilder options, string connectionString) =>
        options.UseSqlite(connectionString).UseSnakeCaseNamingConvention();

    public static void ConfigurePostgres(DbContextOptionsBuilder options, string connectionString) =>
        options.UseNpgsql(connectionString).UseSnakeCaseNamingConvention();
}

// Usadas solo por "dotnet ef migrations add". No se conectan a ninguna base al generar migraciones.
public sealed class SqliteDesignFactory : IDesignTimeDbContextFactory<SqliteAppDbContext>
{
    public SqliteAppDbContext CreateDbContext(string[] args)
    {
        var builder = new DbContextOptionsBuilder<SqliteAppDbContext>();
        DatabaseSetup.ConfigureSqlite(builder, "Data Source=design.db");
        return new SqliteAppDbContext(builder.Options);
    }
}

public sealed class PostgresDesignFactory : IDesignTimeDbContextFactory<PostgresAppDbContext>
{
    public PostgresAppDbContext CreateDbContext(string[] args)
    {
        var builder = new DbContextOptionsBuilder<PostgresAppDbContext>();
        DatabaseSetup.ConfigurePostgres(builder, "Host=localhost;Database=bible;Username=bible");
        return new PostgresAppDbContext(builder.Options);
    }
}
