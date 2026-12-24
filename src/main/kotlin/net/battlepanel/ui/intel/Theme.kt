package net.battlepanel.ui.intel

/** The boxes' colours. A light theme also needs darker greens and reds. */
enum class Theme(
    val title: String, panel: Long, header: Long, card: Long, cardHover: Long, line: Long, border: Long, track: Long, accent: Long, accentDark: Long, text: Long, dim: Long, gold: Long,
    val light: Boolean = false
) {
    NAVY("Navy", 0xE8121A2A, 0xFF22304C, 0xFF1B263C, 0xFF283857, 0xFF31425F, 0xFF3A4D70, 0xFF0E1522, 0xFF5CC8F0, 0xFF33688F, 0xFFF0F4FA, 0xFF9FB0CA, 0xFFFFD876),
    MIDNIGHT("Midnight", 0xE8101012, 0xFF222226, 0xFF1A1A1D, 0xFF2C2C31, 0xFF36363C, 0xFF4A4A52, 0xFF0A0A0B, 0xFFC4CDD9, 0xFF55555F, 0xFFF2F2F4, 0xFFA8A8B0, 0xFFFFD876),
    LIGHT("Light", 0xF4F3F5F8, 0xFFD5DCE8, 0xFFE6EAF1, 0xFFD3DBE8, 0xFFC3CCDA, 0xFF8794A8, 0xFFCDD4DF, 0xFF1B62A3, 0xFF9CC4E8, 0xFF1B2433, 0xFF46536A, 0xFF6E4A00, light = true),
    CRIMSON("Crimson", 0xE81A0E12, 0xFF4A1620, 0xFF28141A, 0xFF3E1E27, 0xFF552A34, 0xFF7F3743, 0xFF100709, 0xFFFF7A80, 0xFF8F2A36, 0xFFFAF0F0, 0xFFD0ABAF, 0xFFFFD876),
    STONE("Stone", 0xE8282B30, 0xFF41464D, 0xFF33373D, 0xFF434850, 0xFF4E545D, 0xFF7A818D, 0xFF1A1C1F, 0xFF7FD8F7, 0xFF41687B, 0xFFF7F8FA, 0xFFBCC3CD, 0xFFFFD876),
    FOREST("Forest", 0xE80F1D16, 0xFF1D3A2B, 0xFF172A20, 0xFF25422F, 0xFF2F4F3C, 0xFF3F6B50, 0xFF0A140F, 0xFF6FE3A1, 0xFF2B6A4A, 0xFFF0FAF3, 0xFFA3C7B2, 0xFFFFD876),
    GRAPE("Grape", 0xE81A1230, 0xFF35235C, 0xFF261A42, 0xFF3A2A62, 0xFF463470, 0xFF5E4795, 0xFF100A1E, 0xFFC39BFF, 0xFF6A4AA8, 0xFFF5F0FF, 0xFFB8A8D8, 0xFFFFD876);

    val panel = panel.toInt()
    val header = header.toInt()
    val card = card.toInt()
    val cardHover = cardHover.toInt()
    val line = line.toInt()
    val border = border.toInt()
    val track = track.toInt()
    val accent = accent.toInt()
    val accentDark = accentDark.toInt()
    val text = text.toInt()
    val dim = dim.toInt()
    val gold = gold.toInt()
}
