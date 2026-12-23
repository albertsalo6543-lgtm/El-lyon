using System.Data;
using System.Data.Common;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.EntityFrameworkCore.Migrations;

namespace Bible.Api.Data;

/// <summary>
/// Aplica las migraciones pendientes. Las bases creadas por versiones anteriores con EnsureCreated
/// no tienen historial de migraciones: si ya existen las tablas, se registra InitialCreate como
/// aplicada (su esquema es el mismo) y luego se aplican solo las migraciones nuevas.
/// </summary>
public static class DatabaseMigrator
{
    public static async Task MigrateAsync(AppDbContext db, ILogger logger, CancellationToken ct = default)
    {
        var migrations = db.Database.GetMigrations().ToList();
        if (migrations.Count == 0)
            throw new InvalidOperationException("No hay migraciones para este proveedor de base de datos.");

        var history = db.GetService<IHistoryRepository>();
        if (!await history.ExistsAsync(ct) && await TableExistsAsync(db, "users", ct))
        {
            var initial = migrations[0];
            logger.LogWarning("Base creada sin migraciones: se registra {Migration} como aplicada y se continúa con las siguientes.", initial);
            await db.Database.ExecuteSqlRawAsync(history.GetCreateIfNotExistsScript(), ct);
            var version = typeof(DbContext).Assembly
                .GetCustomAttributes(typeof(System.Reflection.AssemblyInformationalVersionAttribute), false)
                .OfType<System.Reflection.AssemblyInformationalVersionAttribute>()
                .FirstOrDefault()?.InformationalVersion.Split('+')[0] ?? "8.0.0";
            await db.Database.ExecuteSqlRawAsync(history.GetInsertScript(new HistoryRow(initial, version)), ct);
        }

        var pending = (await db.Database.GetPendingMigrationsAsync(ct)).ToList();
        if (pending.Count > 0)
        {
            logger.LogInformation("Aplicando migraciones: {Migrations}", string.Join(", ", pending));
            await db.Database.MigrateAsync(ct);
        }
    }

    private static async Task<bool> TableExistsAsync(AppDbContext db, string table, CancellationToken ct)
    {
        var connection = db.Database.GetDbConnection();
        var opened = false;
        if (connection.State != ConnectionState.Open)
        {
            await connection.OpenAsync(ct);
            opened = true;
        }

        try
        {
            await using DbCommand command = connection.CreateCommand();
            command.CommandText = db.Database.IsNpgsql()
                ? "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = current_schema() AND table_name = @name"
                : "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = @name";
            var parameter = command.CreateParameter();
            parameter.ParameterName = "@name";
            parameter.Value = table;
            command.Parameters.Add(parameter);
            var result = await command.ExecuteScalarAsync(ct);
            return Convert.ToInt64(result) > 0;
        }
        finally
        {
            if (opened)
                await connection.CloseAsync();
        }
    }
}
