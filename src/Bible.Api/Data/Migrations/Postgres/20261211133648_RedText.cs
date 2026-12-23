using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Bible.Api.Data.Migrations.Postgres
{
    /// <inheritdoc />
    public partial class RedText : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "red_text_json",
                table: "verses",
                type: "text",
                nullable: false,
                defaultValue: "[]");
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "red_text_json",
                table: "verses");
        }
    }
}
