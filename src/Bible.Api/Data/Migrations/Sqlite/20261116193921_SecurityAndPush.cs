using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Bible.Api.Data.Migrations.Sqlite
{
    /// <inheritdoc />
    public partial class SecurityAndPush : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<bool>(
                name: "must_change_password",
                table: "users",
                type: "INTEGER",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<int>(
                name: "failure_count",
                table: "push_notifications",
                type: "INTEGER",
                nullable: false,
                defaultValue: 0);

            migrationBuilder.AddColumn<int>(
                name: "success_count",
                table: "push_notifications",
                type: "INTEGER",
                nullable: false,
                defaultValue: 0);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "must_change_password",
                table: "users");

            migrationBuilder.DropColumn(
                name: "failure_count",
                table: "push_notifications");

            migrationBuilder.DropColumn(
                name: "success_count",
                table: "push_notifications");
        }
    }
}
