package com.bible.reader

import androidx.compose.ui.graphics.Color

data class ReadPalette(
    val paper: Color,
    val ink: Color,
    val original: Color,
    val verse: Color,
    val accent: Color,
    val wash: Color,
    val line: Color,
    val chrome: Color,
    val dark: Boolean
)

fun paletteFor(name: String): ReadPalette = when (name) {
    "sepia" -> ReadPalette(
        paper = Color(0xFFF3E6C8),
        ink = Color(0xFF2C2416),
        original = Color(0xFF5C4E38),
        verse = Color(0xFF7A5B2E),
        accent = Color(0xFF6E4B1F),
        wash = Color(0xFFE7D7B0),
        line = Color(0xFFE4D3AE),
        chrome = Color(0xFFF7EED8),
        dark = false
    )
    "noche" -> ReadPalette(
        paper = Color(0xFF17191B),
        ink = Color(0xFFE7E4DF),
        original = Color(0xFFB7C0C8),
        verse = Color(0xFF8FB4D4),
        accent = Color(0xFF8FB4D4),
        wash = Color(0xFF2A3440),
        line = Color(0xFF2C3034),
        chrome = Color(0xFF121416),
        dark = true
    )
    else -> ReadPalette(
        paper = Color(0xFFFFFFFF),
        ink = Color(0xFF1C1C1C),
        original = Color(0xFF3D4A57),
        verse = Color(0xFF1E4D73),
        accent = Color(0xFF1E4D73),
        wash = Color(0xFFE4EEF5),
        line = Color(0xFFE6E8EB),
        chrome = Color(0xFFF7F8F9),
        dark = false
    )
}
