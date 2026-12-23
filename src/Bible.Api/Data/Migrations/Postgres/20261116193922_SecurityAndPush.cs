using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Bible.Api.Data.Migrations.Postgres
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
                type: "boolean",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<int>(
                name: "failure_count",
                table: "push_notifications",
                type: "integer",
                nullable: false,
                defaultValue: 0);

            migrationBuilder.AddColumn<int>(
                name: "success_count",
                table: "push_notifications",
                type: "integer",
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
