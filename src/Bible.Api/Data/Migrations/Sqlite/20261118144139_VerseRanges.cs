using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Bible.Api.Data.Migrations.Sqlite
{
    /// <inheritdoc />
    public partial class VerseRanges : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<int>(
                name: "verse_end",
                table: "verses",
                type: "INTEGER",
                nullable: false,
                defaultValue: 0);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "verse_end",
                table: "verses");
        }
    }
}
