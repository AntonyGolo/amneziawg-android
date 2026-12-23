package org.amnezia.awg.util

import android.content.Context
import android.content.res.Configuration

data class GoloAiPalette(
    val bg: Int,
    val card: Int,
    val cardStroke: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accent: Int,
    val onAccent: Int,
    val chipBg: Int,
    val chipText: Int,
    val badgeBg: Int,
    val badgeText: Int,
    val enabledBg: Int,
    val enabledText: Int,
    val disabledBg: Int,
    val disabledText: Int,
    val headerStart: Int,
    val headerEnd: Int,
    val onHeader: Int,
    val onHeaderSoft: Int
)

object GoloAiTheme {
    private val dark = GoloAiPalette(
        bg = 0xFF101216.toInt(),
        card = 0xFF1A1D24.toInt(),
        cardStroke = 0xFF2A2F3A.toInt(),
        textPrimary = 0xFFF2F4F8.toInt(),
        textSecondary = 0xFFA6AEBD.toInt(),
        accent = 0xFF4C8DFF.toInt(),
        onAccent = 0xFF08111F.toInt(),
        chipBg = 0xFF232A36.toInt(),
        chipText = 0xFFC7D0E0.toInt(),
        badgeBg = 0xFF1D2B45.toInt(),
        badgeText = 0xFF9CC0FF.toInt(),
        enabledBg = 0xFF163D2A.toInt(),
        enabledText = 0xFF4ADE80.toInt(),
        disabledBg = 0xFF23262D.toInt(),
        disabledText = 0xFF8B93A1.toInt(),
        headerStart = 0xFF1E3A8A.toInt(),
        headerEnd = 0xFF4C1D95.toInt(),
        onHeader = 0xFFFFFFFF.toInt(),
        onHeaderSoft = 0xFFD5D9F5.toInt()
    )

    private val light = GoloAiPalette(
        bg = 0xFFF6F7FB.toInt(),
        card = 0xFFFFFFFF.toInt(),
        cardStroke = 0xFFE3E6EE.toInt(),
        textPrimary = 0xFF14171C.toInt(),
        textSecondary = 0xFF5B6472.toInt(),
        accent = 0xFF1F6FEB.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        chipBg = 0xFFEEF1F7.toInt(),
        chipText = 0xFF3B4452.toInt(),
        badgeBg = 0xFFE8F0FE.toInt(),
        badgeText = 0xFF1F5FCC.toInt(),
        enabledBg = 0xFFE3F6EA.toInt(),
        enabledText = 0xFF1B7F3A.toInt(),
        disabledBg = 0xFFF0F1F4.toInt(),
        disabledText = 0xFF8A9099.toInt(),
        headerStart = 0xFF1F6FEB.toInt(),
        headerEnd = 0xFF6D28D9.toInt(),
        onHeader = 0xFFFFFFFF.toInt(),
        onHeaderSoft = 0xFFE3E8FF.toInt()
    )

    fun palette(context: Context): GoloAiPalette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) dark else light
    }
}
