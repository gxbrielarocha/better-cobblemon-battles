package net.battlepanel.ui.intel

import net.battlepanel.calc.*
import net.battlepanel.tracking.*
import net.battlepanel.ui.FieldAndBoosts
import net.battlepanel.ui.shared.LayoutRect
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.math.ceil

/** Draws like the game does, using Minecraft's own font sheet, and records where text landed. */
internal class ImageCanvas(width: Int, height: Int, private val gui: Int) : IntelCanvas {
    val image = BufferedImage(width * gui, height * gui, BufferedImage.TYPE_INT_ARGB)
    private val pen = image.createGraphics()
    val texts = mutableListOf<Pair<String, LayoutRect>>()
    private val sheet = ImageCanvas::class.java.getResourceAsStream("/assets/minecraft/textures/font/ascii.png")?.use(ImageIO::read)

    override fun fill(x: Int, y: Int, width: Int, height: Int, color: Int) {
        pen.color = Color(color, true)
        pen.fillRect(x * gui, y * gui, width * gui, height * gui)
    }

    override fun text(text: String, x: Int, y: Int, color: Int, scale: Float, shadow: Boolean) {
        texts += text to LayoutRect(x, y, ceil(textWidth(text) * scale).toInt(), ceil(7 * scale).toInt())
        if (shadow) draw(text, x + scale, y + scale, (color and 0xFCFCFC) shr 2, scale)
        draw(text, x.toFloat(), y.toFloat(), color and 0xFFFFFF, scale)
    }

    private fun draw(text: String, x: Float, y: Float, rgb: Int, scale: Float) {
        val font = sheet ?: return
        var left = x
        text.forEach { char ->
            val code = if (char.code < 128) char.code else if (char == 'é') 'e'.code else '?'.code
            val size = scale * gui
            for (row in 0 until 8) for (column in 0 until 8) {
                if ((font.getRGB(code % 16 * 8 + column, code / 16 * 8 + row) ushr 24) < 128) continue
                pen.color = Color(rgb)
                val px = Math.round(left * gui + column * size)
                val py = Math.round(y * gui + row * size)
                pen.fillRect(px, py, Math.round(left * gui + (column + 1) * size) - px, Math.round(y * gui + (row + 1) * size) - py)
            }
            left += advance(char) * scale
        }
    }

    private fun advance(char: Char): Int {
        if (char == ' ') return 4
        val font = sheet ?: return 6
        val code = if (char.code < 128) char.code else 'e'.code
        val last = (7 downTo 0).firstOrNull { column ->
            (0 until 8).any { row -> (font.getRGB(code % 16 * 8 + column, code / 16 * 8 + row) ushr 24) >= 128 }
        } ?: 0
        return last + 2
    }

    override fun textWidth(text: String) = text.sumOf(::advance)
    override fun typeColor(typeName: String) = when (typeName.lowercase()) {
        "dragon" -> 0xFF7E56F0; "ground" -> 0xFFD8B06A; "ice" -> 0xFF7FD6E8; "fire" -> 0xFFF0793A; "flying" -> 0xFFA6B8F2
        "steel" -> 0xFFA7B7C7; "poison" -> 0xFFB15BC9; "ghost" -> 0xFF7A64A8; "electric" -> 0xFFF5CF3B; else -> 0xFFB8B8A0
    }.toInt()
}

class IntelViewTest {
    private fun pokemon(name: String, types: List<String>, hp: Int, exact: Boolean, revealed: List<String> = emptyList()) = CalcPokemonSnapshot(
        UUID.nameUUIDFromBytes(name.toByteArray()), name, name.lowercase(), name.lowercase(), name, null, 75, hp, if (exact) 241 else 100, exact,
        null, types, null, null, null, revealed, emptyMap(), emptyList(), CalcStats(108, 130, 95, 80, 85, 102), CalcStats(241, 200, 160, 120, 150, 178),
        false, legalAbilities = if (exact) emptyList() else listOf("Sand Veil", "Rough Skin")
    )

    private fun move(name: String, type: String?, low: Double?, high: Double?, label: String, outcome: CalcMoveOutcome, chance: Double = 0.0, guessed: Boolean = false, hits: IntRange = 1..1, reason: String? = null) =
        DamageEstimate(
            moveId = name, moveName = name, typeName = type, minDamage = low?.toInt(), maxDamage = high?.toInt(), minPercent = low, maxPercent = high,
            koLabel = label, koChance = chance, confidence = DamageConfidence.MEDIUM, warnings = listOfNotNull(reason), supported = reason == null,
            guessed = guessed, minHits = hits.first, maxHits = hits.last, outcome = outcome
        )

    private fun model(seen: Boolean, preview: Boolean = false): CalcRenderModel {
        val you = pokemon("Glaceon", listOf("ice"), 241, true)
        val them = pokemon("Garchomp", listOf("dragon", "ground"), 100, false, if (seen) listOf("Dragon Claw", "Earthquake") else emptyList())
        val snapshot = CalcBattleSnapshot(
            UUID(0, 1), 12, null, null, CalcSideState(emptyMap()), CalcSideState(emptyMap()), listOf(you), listOf(them), you.uuid, them.uuid, you, them, null
        )
        val base = CalcStats(108, 130, 95, 80, 85, 102)
        val set = OpponentInferenceService({ it }, { it }).infer(them, null, wild = false, choice = ScoutChoice(item = "Choice Scarf"))
        fun tab(name: String, hp: Int, selected: Boolean = false) = CalcPreviewTab(UUID.nameUUIDFromBytes(name.toByteArray()), name, hp, selected, selected, hp == 0)
        assertEquals("Fast attacker", BuildProfiles.forSpecies(base, false).first().label)
        return CalcRenderModel(
            snapshot, you, them,
            listOf(tab("Glaceon", 100, true), tab("Corviknight", 100), tab("Ogerpon-Hearthflame", 45), tab("Toxapex", 0), tab("Dragonite", 100), tab("Iron Valiant", 12)),
            listOf(tab("Garchomp", 100, true), tab("Tapu Koko", 100)),
            preview, set,
            listOf(
                move("Ice Fang", "ice", 86.0, 101.0, "6% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.06),
                move("Icicle Spear", "ice", 48.0, 140.9, "30% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.3, hits = 2..5),
                move("Shadow Ball", "ghost", 18.1, 21.6, "4+ hits", CalcMoveOutcome.FOUR_HKO_PLUS),
                move("Toxic", "poison", null, null, "Status", CalcMoveOutcome.STATUS)
            ),
            if (!seen) emptyList() else listOf(
                move("Dragon Claw", "dragon", 41.0, 48.9, "3HKO", CalcMoveOutcome.THREE_HKO),
                move("Earthquake", "ground", 104.0, 122.4, "OHKO", CalcMoveOutcome.GUARANTEED_OHKO, 1.0),
                move("Stone Edge", "rock", 88.0, 104.0, "25% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.25, guessed = true),
                move("Fissure", "ground", null, null, "--", CalcMoveOutcome.UNSUPPORTED, reason = "All-or-nothing knockout move")
            ),
            SpeedOutlook(SpeedVerdict.THEY_LIKELY, 122, 119, 249, 249),
            listOf(TypeThreat("ground", 1.0), TypeThreat("dragon", 1.0)), 241, if (preview) "Stealth Rock -25%" else null,
            listOf("Their stats are a guess: Fast attacker")
        )
    }

    private fun draw(name: String, model: CalcRenderModel, tab: IntelTab, collapsed: Boolean, width: Int = 160, scale: Float = 1f, gui: Int = 3): IntelView =
        check(name, width, scale, gui) { x, y, full ->
            val inner = full - 8
            var top = header(model, x, y, full, collapsed)
            if (model.fairPlay) top = moveHint(hint, x + 4, top, inner)
            when {
                !collapsed -> content(tab, model, x + 4, tabs(tab, x + 4, top, inner, IntelTab.available(model.fairPlay)), inner)
                model.fairPlay -> top
                else -> summary(model, x + 4, top, inner)
            }
        }

    private val hint = MoveHint("High Jump Kick", "fighting", listOf("Garchomp" to 0.5))
    private val field = listOf(
        FieldGroup("Whole field", listOf(FieldLine("Electric Terrain", "4-7 turns left"))),
        FieldGroup("Your side", listOf(FieldLine("Toxic Spikes", "2 of 2 layers", true), FieldLine("Light Screen", "4-7 turns left"))),
        FieldGroup("Their side", emptyList())
    )

    /** Draws a section, saves a picture, and checks that nothing overlaps or sticks out. */
    private fun check(name: String, width: Int, scale: Float, gui: Int = 3, section: IntelView.(Int, Int, Int) -> Int): IntelView {
        val canvas = ImageCanvas(IntelScale(scale, gui).width(width) + 20, IntelScale(scale, gui).width(430), gui)
        val view = IntelView(canvas, IntelOptions(scale = scale, field = field, gui = gui))
        val full = IntelScale(scale, gui).width(width)
        val draw: IntelView.() -> Int = { section(10, 10, full) }
        val bottom = view.measure(draw)
        assertTrue(canvas.texts.isEmpty(), "measuring must not draw")
        view.frame(10, 10, full, bottom - 10 + 1)
        assertEquals(bottom, view.draw(), "drawn height must match measured height")

        File("build/preview").mkdirs()
        ImageIO.write(canvas.image.getSubimage(0, 0, canvas.image.width, minOf(canvas.image.height, (bottom + 10) * gui)), "png", File("build/preview/$name.png"))

        canvas.texts.forEach { (text, area) ->
            assertTrue(area.x >= 10 && area.right <= 10 + full && area.bottom <= bottom, "$name: '$text' leaves the panel: $area")
        }
        canvas.texts.forEachIndexed { index, (text, a) ->
            canvas.texts.drop(index + 1).forEach { (other, b) ->
                val overlaps = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom
                assertTrue(!overlaps, "$name: '$text' overlaps '$other'")
            }
        }
        view.hits.forEach { assertTrue(it.area.x >= 10 && it.area.right <= 10 + full, "$name: ${it.action} is outside the panel") }
        return view
    }

    /** Every tab in the current theme and language, at three sizes. */
    internal fun everything(name: String) {
        for ((scale, gui) in listOf(1f to 3, 1f to 2, 1.4f to 3)) {
            val size = if (scale == 1f && gui == 3) "" else "-$scale-$gui"
            for (tab in IntelTab.entries) draw("looks-$name-${tab.name.lowercase()}$size", model(true), tab, false, scale = scale, gui = gui)
            draw("looks-$name-folded$size", model(true), IntelTab.FIGHT, true, scale = scale, gui = gui)
            check("looks-$name-sample$size", 160, scale, gui) { x, y, full -> themeSample("Azul-marinho", x, y, full) }
            draw("looks-$name-fair$size", fair(), IntelTab.TEAM, false, scale = scale, gui = gui)
        }
    }

    @Test fun `fight tab`() { draw("fight", model(true), IntelTab.FIGHT, false) }
    @Test fun `fight tab before anything is seen`() { draw("fight-new", model(false, preview = true), IntelTab.FIGHT, false) }
    @Test fun `scout tab`() {
        val actions = draw("scout", model(true), IntelTab.SCOUT, false).hits.map { it.action }
        assertTrue(IntelAction.Clear(ScoutRow.ITEM) in actions)
        assertTrue(IntelAction.Step(ScoutRow.BUILD, 1) in actions && IntelAction.Step(ScoutRow.BUILD, -1) in actions)
    }
    @Test fun `team tab`() { draw("team", model(true), IntelTab.TEAM, false) }
    @Test fun `folded`() { draw("folded", model(true), IntelTab.FIGHT, true) }

    @Test
    fun `stays small`() {
        fun height(collapsed: Boolean): Int = IntelView(ImageCanvas(200, 200, 1), IntelOptions()).run {
            val top = header(model(true), 0, 0, 160, collapsed)
            if (collapsed) summary(model(true), 4, top, 152) else content(IntelTab.FIGHT, model(true), 4, tabs(IntelTab.FIGHT, 4, top, 152), 152)
        }
        assertTrue(height(true) <= 30, "folded: ${height(true)}")
        assertTrue(height(false) <= 135, "open: ${height(false)}")
    }

    @Test
    fun `every size stays tidy`() {
        for (width in listOf(130, 150, 230, 320)) for (scale in listOf(0.75f, 1f, 1.5f, 2f)) for (tab in IntelTab.entries) {
            draw("sizes", model(true, preview = true), tab, false, width, scale)
            draw("sizes", model(false), tab, true, width, scale)
        }
        for (gui in listOf(1, 2, 4, 5)) for (tab in IntelTab.entries) draw("gui$gui", model(true, preview = true), tab, false, gui = gui)
    }

    @Test
    fun `text always lands on whole screen pixels`() {
        for (gui in 1..6) for (font in listOf(0.75f, 0.85f, 1f, 1.1f, 1.5f, 2f)) {
            val scale = IntelScale(font, gui)
            for (size in listOf(scale.body, scale.small)) assertEquals(Math.round(size * gui).toFloat(), size * gui, 0.001f)
            assertTrue(scale.small <= scale.body && scale.small * gui >= minOf(2, gui))
        }
        assertEquals(1f, IntelScale(1f, 3).body)
        assertEquals(1f, IntelScale(1f, 3).layout)
    }

    private fun fair() = model(true).copy(yourMoves = emptyList(), opponentMoves = emptyList(), speed = null, threats = emptyList(), notes = emptyList(), fairPlay = true)

    @Test
    fun `fair play shows no estimates and nothing to preview`() {
        assertEquals(listOf(IntelTab.TEAM, IntelTab.FIELD), IntelTab.available(true))
        draw("fair-folded", fair(), IntelTab.TEAM, true)
        val actions = draw("fair-team", fair(), IntelTab.TEAM, false).hits.map { it.action }
        assertTrue(actions.none { it is IntelAction.ViewYours || it is IntelAction.ViewTheirs || it is IntelAction.Step })
        assertEquals(2, actions.count { it is IntelAction.Inspect })
        draw("fair-field", fair(), IntelTab.FIELD, false)
    }

    @Test
    fun `no calculator button when the server turned it off`() {
        fun actions(allowed: Boolean) = IntelView(ImageCanvas(200, 200, 1), IntelOptions(calcAllowed = allowed)).run {
            header(fair(), 0, 0, 160, true)
            hits.map { it.action }
        }
        assertTrue(IntelAction.ToggleCalc in actions(true))
        assertEquals(listOf<IntelAction>(IntelAction.ToggleCollapsed), actions(false))
    }

    @Test
    fun `simple mode has no calculator and can be switched back`() {
        fun actions(on: Boolean) = IntelView(ImageCanvas(200, 300, 1), IntelOptions(advanced = on)).run {
            content(IntelTab.TEAM, fair(), 4, header(fair(), 0, 0, 160, false), 152)
            hits.map { it.action }
        }
        assertTrue(IntelAction.ToggleCalc in actions(true))
        assertTrue(IntelAction.ToggleCalc !in actions(false))
        for (on in listOf(true, false)) assertTrue(actions(on).containsAll(listOf(IntelAction.SetAdvanced(true), IntelAction.SetAdvanced(false))))
        IntelPanelState.setCalcOpen(true)
        IntelPanelState.setAdvanced(false)
        assertEquals(false, IntelPanelState.calcOpen)
        IntelPanelState.setAdvanced(true)
    }

    @Test
    fun `matchup wording`() {
        assertEquals(
            listOf("No effect", "Not very effective", "Not very effective", "Neutral", "Super effective", "Super effective x4"),
            listOf(0.0, 0.25, 0.5, 1.0, 2.0, 4.0).map { effectivenessLabel(it).first }
        )
    }

    @Test
    fun `cards, calculator and recap stay tidy at every size`() {
        val foe = FoeNote(
            UUID(0, 9), "Ogerpon-Hearthflame", 100, listOf("dragon", "ground"), 37, true, "Badly poisoned", "Choice Scarf (knocked off)", null,
            listOf("Dragon Claw x3", "High Horsepower", "Stone Edge"), listOf(FieldAndBoosts.Boost("x2 Atk", true), FieldAndBoosts.Boost("x0.67 SpD", false)),
            listOf("Leech Seed", "Taunt (2 left)")
        )
        fun row(field: CalcField, label: String, value: String?, stat: String = "", seen: Boolean = false) = CalcRow(CalcKey(field, stat), label, value, seen)
        val rows = listOf(
            row(CalcField.YOURS, "Yours", "Ogerpon-Hearthflame"), row(CalcField.THEIRS, "Theirs", "Garchomp Lv100"), row(CalcField.MOVE, "Move", "Ivy Cudgel"),
            row(CalcField.YOUR_BOOST, "Your Atk", "+2", "atk").copy(whatIf = true), row(CalcField.THEIR_BOOST, "Their Def", "-1", "def"),
            row(CalcField.EV, "HP EVs", "252", "hp"), row(CalcField.EV, "Def EVs", null, "def"), row(CalcField.NATURE, "Def nature", "Lowered", "def"),
            row(CalcField.IV, "IVs", "31"), row(CalcField.ABILITY, "Ability", "Rough Skin", seen = true), row(CalcField.ITEM, "Item", "Heavy-Duty Boots")
        )
        val answer = move("Ivy Cudgel", "grass", 48.0, 140.9, "30% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.3)
        val recap = RecapSummary(
            true, true, 24,
            (1..12).map { RecapKnockout(it * 2, "Ogerpon-Hearthflame", if (it == 3) null else "Iron Valiant", if (it == 3) null else "High Horsepower", it % 2 == 0) },
            RecapHit(3, "Iron Valiant", "Ogerpon-Hearthflame", "High Horsepower", 100f, true), RecapHit(4, "Garchomp", "Iron Valiant", "Earthquake", 88.4f, false),
            listOf("Iron Valiant" to 310f, "Glaceon" to 42f)
        )
        for (scale in listOf(1f, 0.75f, 1.5f, 2f)) {
            val tag = if (scale == 1f) "" else "-sizes"
            check("foe$tag", 130, scale) { x, y, full -> foeCard(foe, x, y, full) }
            check("calc-blank$tag", 160, scale) { x, y, full -> calculator(CalcSheet(true, rows, listOf(CalcField.EV, CalcField.ABILITY, CalcField.ITEM), answer.copy(outcome = CalcMoveOutcome.THREE_HKO), knockouts = "30% OHKO" to "3HKO", targetHp = 37, bestCase = CalcMoveOutcome.LIKELY_OHKO), x, y, full) }
            check("calc-answer$tag", 160, scale) { x, y, full -> calculator(CalcSheet(false, rows, emptyList(), answer, edited = true), x, y, full) }
                .let { assertTrue(it.hits.any { hit -> hit.action == IntelAction.CalcReset }) }
            for (yours in listOf(true, false)) outcomes.forEachIndexed { index, (low, high, label, outcome) ->
                check("outcome-${if (yours) "yours" else "theirs"}-$index$tag", 160, scale) { x, y, full ->
                    calculator(CalcSheet(yours, rows.take(3), emptyList(), move("Ivy Cudgel", "grass", low as Double, high as Double, label as String, outcome as CalcMoveOutcome)), x, y, full)
                }
            }
            check("recap$tag", 180, scale) { x, y, full -> recap(recap, x, y, full) }
            check("hint-two$tag", 160, scale) { x, y, full -> moveHint(MoveHint("Dragon Claw", "dragon", listOf("Garchomp (Bob)" to 2.0, "Garchomp (Cat)" to 2.0)), x + 4, y, full - 8) }
            check("recap-line$tag", 180, scale) { x, y, full -> recapLine(recap, x, y, full) }
            for (width in listOf(130, 150, 320)) for (tab in IntelTab.available(true)) draw("sizes", fair(), tab, false, width, scale)
        }
    }

    private val outcomes = listOf(
        listOf(104.0, 122.0, "OHKO", CalcMoveOutcome.GUARANTEED_OHKO), listOf(88.0, 104.0, "25% OHKO", CalcMoveOutcome.LIKELY_OHKO),
        listOf(55.0, 66.0, "2HKO", CalcMoveOutcome.TWO_HKO), listOf(35.0, 42.0, "3HKO", CalcMoveOutcome.THREE_HKO),
        listOf(9.0, 12.0, "4+ hits", CalcMoveOutcome.FOUR_HKO_PLUS), listOf(0.0, 0.0, "Immune", CalcMoveOutcome.IMMUNE)
    )

    @Test
    fun `every outcome has its own colour and the scale flips for their attacks`() = listOf(false, true).forEach { colorblind ->
        IntelView.Colors.colorblind = colorblind
        val graded = outcomes.dropLast(1).map { it[3] as CalcMoveOutcome }
        val yours = graded.map { IntelView.outcomeColor(it, true) }
        assertEquals(graded.size, yours.toSet().size)
        assertEquals(yours.reversed(), graded.map { IntelView.outcomeColor(it, false) })
        assertEquals(IntelView.Colors.GOOD, yours.first())
        assertEquals(IntelView.Colors.DIM, IntelView.outcomeColor(CalcMoveOutcome.IMMUNE, true))
        IntelView.Colors.colorblind = false
    }

    @Test
    fun `colorblind colours stay apart and readable`() {
        IntelView.Colors.colorblind = true
        val ladder = listOf(IntelView.Colors.GOOD, IntelView.Colors.GOOD_SOFT, IntelView.Colors.WARN, IntelView.Colors.BAD_SOFT, IntelView.Colors.BAD)
        IntelView.Colors.colorblind = false
        fun channel(value: Int) = (value / 255.0).let { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        fun linear(color: Int) = listOf(16, 8, 0).map { channel(color shr it and 0xFF) }
        // Full deuteranopia and protanopia (Vienot 1999), in linear light.
        fun deutan(c: List<Double>) = listOf(0.29275 * c[0] + 0.70725 * c[1], 0.29275 * c[0] + 0.70725 * c[1], -0.02234 * c[0] + 0.02234 * c[1] + c[2])
        fun protan(c: List<Double>) = listOf(0.11238 * c[0] + 0.88762 * c[1], 0.11238 * c[0] + 0.88762 * c[1], 0.00401 * c[0] - 0.00401 * c[1] + c[2])
        for (seen in listOf(::deutan, ::protan)) ladder.map { seen(linear(it)) }.let { all ->
            all.forEachIndexed { index, a -> all.drop(index + 1).forEach { b ->
                val apart = Math.sqrt(a.indices.sumOf { Math.pow(Math.cbrt(maxOf(a[it], 0.0)) - Math.cbrt(maxOf(b[it], 0.0)), 2.0) })
                assertTrue(apart > 0.1, "colours too close: $apart")
            } }
        }
        fun light(color: Int) = linear(color).let { 0.2126 * it[0] + 0.7152 * it[1] + 0.0722 * it[2] }
        ladder.forEach { assertTrue((light(it) + 0.05) / (light(IntelView.Colors.PANEL) + 0.05) >= 4.5) }
    }

    @Test
    fun `ranges round down`() {
        assertEquals("84-99%", IntelView.range(84.9, 99.9))
        assertEquals("50%", IntelView.range(50.1, 50.8))
        assertEquals("<1-1%", IntelView.range(0.4, 1.2))
        assertEquals("62% KO", IntelView.shortKo("62% OHKO"))
        assertEquals("KO", IntelView.shortKo("OHKO"))
    }

    @Test
    fun `best move prefers a likely knockout over a long shot`() {
        val steady = move("Steady", "ice", 90.0, 99.0, "2HKO", CalcMoveOutcome.TWO_HKO, 1.0)
        val longShot = move("Long shot", "ice", 20.0, 101.0, "6% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.06)
        val good = move("Good", "ice", 60.0, 120.0, "70% OHKO", CalcMoveOutcome.LIKELY_OHKO, 0.7)
        assertEquals(steady, IntelView.bestMove(listOf(longShot, steady)))
        assertEquals(good, IntelView.bestMove(listOf(steady, good)))
        assertNull(IntelView.bestMove(listOf(move("Toxic", null, null, null, "Status", CalcMoveOutcome.STATUS))))
    }

    @Test
    fun `text is wrapped and shortened to fit`() {
        val measure: (String) -> Int = { it.length }
        assertEquals("abc..", IntelText.fit("abcdefgh", 5, measure))
        assertEquals("", IntelText.fit("abc", 0, measure))
        assertEquals(listOf("one two", "three"), IntelText.wrap("one two three", 8, measure))
        assertTrue(IntelText.wrap("incomprehensibilities", 8, measure).all { it.length <= 8 })
    }
}

class IntelPanelStateTest {
    @AfterEach fun reset() {
        IntelPanelState.resetLayout(); IntelPanelState.setFontScale(1f); IntelPanelState.setEnabled(true); IntelPanelState.openTab(IntelTab.FIGHT)
    }

    @Test
    fun `reset clears only the layout`() {
        IntelPanelState.moveTo(5, 6); IntelPanelState.resize(9999, 1); IntelPanelState.setFontScale(1.5f)
        IntelPanelState.setEnabled(false); IntelPanelState.openTab(IntelTab.TEAM)
        assertEquals(IntelPanelState.MAX_WIDTH, IntelPanelState.width)
        assertEquals(IntelPanelState.MIN_HEIGHT, IntelPanelState.maxHeight)
        IntelPanelState.resetLayout()
        assertNull(IntelPanelState.x); assertNull(IntelPanelState.width); assertNull(IntelPanelState.maxHeight)
        assertEquals(1.5f, IntelPanelState.fontScale)
        assertEquals(false, IntelPanelState.enabled)
        assertEquals(IntelTab.TEAM, IntelPanelState.tab)
        IntelPanelState.setFontScale(Float.NaN)
        assertEquals(1f, IntelPanelState.fontScale)
    }
}
