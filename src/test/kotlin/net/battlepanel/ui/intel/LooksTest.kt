package net.battlepanel.ui.intel

import com.google.gson.JsonParser
import net.battlepanel.ui.shared.HudLayout
import net.battlepanel.ui.shared.Slide
import net.battlepanel.ui.shared.WidgetInteractionHandler
import net.battlepanel.ui.shared.Words
import net.battlepanel.UIUtils
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.minecraft.text.OrderedText
import net.minecraft.text.StringVisitable
import net.minecraft.util.Language
import java.io.File

class LooksTest {
    @AfterEach
    fun putBack() {
        IntelView.Colors.theme = Theme.NAVY
        IntelView.Colors.colorblind = false
        HudLayout.locked = false
        HudLayout.snap = false
    }

    private fun light(color: Int) = listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722).sumOf { (shift, share) ->
        val value = (color shr shift and 0xFF) / 255.0
        share * if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
    }
    private fun contrast(a: Int, b: Int) = (maxOf(light(a), light(b)) + 0.05) / (minOf(light(a), light(b)) + 0.05)

    @Test
    fun `every theme can be read`() {
        for (theme in Theme.entries) for (colorblind in listOf(false, true)) with(IntelView.Colors) {
            this.theme = theme
            this.colorblind = colorblind
            for (back in listOf(PANEL, HEADER, CARD, CARD_HOVER, ACCENT_DARK, LINE)) assertTrue(contrast(TEXT, back) >= 4.5, "$theme text")
            for (back in listOf(PANEL, CARD, HEADER)) assertTrue(contrast(DIM, back) >= 4.5, "$theme dim text")
            val ladder = listOf(GOOD, GOOD_SOFT, WARN, BAD_SOFT, BAD)
            assertEquals(5, ladder.toSet().size)
            for (color in ladder + GOLD + ACCENT) assertTrue(contrast(color, PANEL) >= 4.5 && contrast(color, CARD_HOVER) >= 3, "$theme colours")
            for (color in listOf(PLATE_GOOD, PLATE_BAD, plate.text)) assertTrue(contrast(color, plate.panel) >= 4.5, "$theme icons")
        }
    }

    @Test
    fun `themes and languages can be looked at`() {
        val folder = File(javaClass.getResource("/assets/cobblemon_battle_panel/lang/en_us.json")!!.toURI()).parentFile
        val usual = Language.getInstance()
        val everything = Theme.entries.map { it to "en_us" } + listOf("es_es", "fr_fr", "de_de", "pt_br").map { Theme.NAVY to it }
        try {
            for ((theme, language) in everything) {
                IntelView.Colors.theme = theme
                val words = JsonParser.parseString(File(folder, "$language.json").readText()).asJsonObject
                Language.setInstance(object : Language() {
                    override fun get(key: String, fallback: String) = words[key]?.asString ?: fallback
                    override fun hasTranslation(key: String) = words.has(key)
                    override fun isRightToLeft() = false
                    override fun reorder(text: StringVisitable): OrderedText = OrderedText.EMPTY
                })
                IntelViewTest().everything("${theme.name.lowercase()}-$language")
            }
        } finally {
            Language.setInstance(usual)
        }
    }

    @Test
    fun `boxes snap near the edges and the middle only`() {
        HudLayout.snap = true
        fun at(x: Int, y: Int) = HudLayout.snapped(x, y, 160, 80, 533, 300)
        assertEquals(4 to 4, at(0, 9))
        assertEquals(369 to 216, at(373, 212))
        assertEquals(186 to 110, at(190, 110))
        assertEquals(60 to 60, at(60, 60))
        // Nearly as wide as the screen: left alone.
        assertEquals(3 to 60, HudLayout.snapped(3, 60, 510, 80, 533, 300))
        HudLayout.snap = false
        assertEquals(0 to 9, at(0, 9))
    }

    @Test
    fun `a click does not move a box and a locked box stays put`() {
        HudLayout.snap = true
        val handler = WidgetInteractionHandler(UIUtils.ActivePanel.INTEL_PANEL)
        handler.startDrag(20, 12, 8, 8)
        assertEquals(8 to 8, handler.updateDrag(20, 12, 533, 300, 160, 80))
        assertEquals(4 to 4, handler.updateDrag(19, 12, 533, 300, 160, 80))
        HudLayout.locked = true
        assertNull(handler.updateDrag(200, 100, 533, 300, 160, 80))
        // Still a click, which folds the field box.
        handler.startDrag(20, 12, 8, 8)
        assertFalse(handler.endDrag())
        handler.startResize(168, 88, UIUtils.ResizeZone.BOTTOM_RIGHT, 8, 8, 160, 80)
        assertFalse(handler.isResizing)
        handler.releaseAll()
    }

    @Test
    fun `opening is gradual, reversible and can be off`() {
        val ms = 1_000_000L
        val slide = Slide()
        assertEquals(0f, slide.step(false, 0, true))
        val steps = (1..10).map { slide.step(true, it * 16 * ms, true) }
        assertTrue(steps.first() in 0.001f..0.2f && steps.zipWithNext().all { (a, b) -> b >= a }, "$steps")
        assertEquals(1f, steps.last())
        assertTrue(slide.step(false, 200 * ms, true) < 1f)
        assertEquals(1f, slide.step(true, 260 * ms, true))
        assertEquals(0f, slide.step(false, 261 * ms, false))
        // Away for a while, for example between two battles.
        assertEquals(1f, slide.step(true, 5_000 * ms, true))
        assertEquals(0f, Slide.opening(0))
        assertEquals(1f, Slide.opening(150 * ms))
    }

    @Test
    fun `every language is complete and fits`() {
        val folder = File(javaClass.getResource("/assets/cobblemon_battle_panel/lang/en_us.json")!!.toURI()).parentFile
        fun read(file: File) = JsonParser.parseString(file.readText()).asJsonObject.entrySet().associate { it.key to it.value.asString }
        val english = read(File(folder, "en_us.json"))
        val files = folder.listFiles()!!.filter { it.name != "en_us.json" }
        assertEquals(13, files.size)
        fun marks(text: String) = Regex("%(\\d\\$)?s|%%").findAll(text).map { it.value }.sorted().toList()
        for (file in files) {
            val words = read(file)
            assertEquals(english.keys, words.keys, file.name)
            english.forEach { (key, text) -> assertEquals(marks(text), marks(words.getValue(key)), "${file.name} $key") }
            // The bottom row of buttons, at its usual width.
            val canvas = ImageCanvas(10, 10, 3)
            val row = listOf("Lock position", "Simple", "Advanced").sumOf { Math.ceil(canvas.textWidth(words.getValue(Words.key(it))) * 2 / 3.0).toInt() + 6 }
            assertTrue(row <= 150, "${file.name}: buttons are $row wide")
        }
    }

    @Test
    fun `every text of the panel is in the language file`() {
        val english = JsonParser.parseString(javaClass.getResource("/assets/cobblemon_battle_panel/lang/en_us.json")!!.readText()).asJsonObject
        val found = File("src/main/kotlin").walk().filter { it.extension == "kt" }
            .flatMap { Regex("\\btr\\(\"([^\"$]+)\"").findAll(it.readText()).map { hit -> hit.groupValues[1] } }.toSet()
        assertTrue(found.size > 60, "only ${found.size}")
        for (text in found + IntelTab.entries.map { it.title }) assertEquals(text.lowercase(), english[Words.key(text)]?.asString?.lowercase(), text)
        for (theme in Theme.entries) assertEquals(theme.title, english["cobblemon_battle_panel.config.theme.${theme.name.lowercase()}"]?.asString)
    }
}
