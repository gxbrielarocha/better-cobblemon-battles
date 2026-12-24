package net.battlepanel.ui.intel

import net.battlepanel.calc.CalcKey
import net.battlepanel.calc.CalcMoveOutcome
import net.battlepanel.calc.CalcPokemonSnapshot
import net.battlepanel.calc.CalcPreviewTab
import net.battlepanel.calc.CalcRenderModel
import net.battlepanel.calc.CalcStats
import net.battlepanel.calc.DamageEstimate
import net.battlepanel.calc.InferenceValueState
import net.battlepanel.calc.ScoutRow
import net.battlepanel.calc.SpeedOutlook
import net.battlepanel.calc.SpeedVerdict
import net.battlepanel.tracking.FieldGroup
import net.battlepanel.ui.shared.LayoutRect
import net.battlepanel.ui.shared.tr
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class IntelTab(val title: String) { FIGHT("Fight"), SCOUT("Scout"), TEAM("Team"), FIELD("Field");

    companion object {
        /** Against a player only the tabs that hold facts are there. */
        fun available(fairPlay: Boolean): List<IntelTab> = if (fairPlay) listOf(TEAM, FIELD) else entries
    }
}

/** Something the player can click. */
sealed interface IntelAction {
    data object ToggleCollapsed : IntelAction
    data class OpenTab(val tab: IntelTab) : IntelAction
    data class Step(val row: ScoutRow, val direction: Int) : IntelAction
    data class Clear(val row: ScoutRow) : IntelAction
    data class ViewYours(val uuid: UUID) : IntelAction
    data class ViewTheirs(val uuid: UUID) : IntelAction
    data object BackToField : IntelAction
    /** Only shows details while hovered. */
    data class Inspect(val uuid: UUID) : IntelAction
    data object ToggleCalc : IntelAction
    /** Simple hides the calculator. */
    data class SetAdvanced(val on: Boolean) : IntelAction
    data object ToggleLock : IntelAction
    data object CalcSwap : IntelAction
    data class CalcStep(val key: CalcKey, val by: Int) : IntelAction
    data class CalcHover(val key: CalcKey) : IntelAction
    data object CalcReset : IntelAction
    data object DismissRecap : IntelAction
}

data class IntelHit(val area: LayoutRect, val action: IntelAction)

/** The few drawing operations the panel needs, so it can also be drawn outside the game. */
interface IntelCanvas {
    fun fill(x: Int, y: Int, width: Int, height: Int, color: Int)
    fun text(text: String, x: Int, y: Int, color: Int, scale: Float, shadow: Boolean)
    /** Width of [text] at scale 1. */
    fun textWidth(text: String): Int
    fun typeColor(typeName: String): Int
}

data class IntelOptions(
    val scale: Float = 1f,
    val showHitCount: Boolean = true,
    val showCrit: Boolean = false,
    val mouseX: Int = Int.MIN_VALUE,
    val mouseY: Int = Int.MIN_VALUE,
    val field: List<FieldGroup> = emptyList(),
    val calcOpen: Boolean = false,
    /** False when the server has turned the calculator off for this battle. */
    val calcAllowed: Boolean = true,
    val advanced: Boolean = true,
    /** The boxes can't be moved. */
    val locked: Boolean = false,
    /** Minecraft's GUI scale: how many screen pixels one layout pixel covers. */
    val gui: Int = 3
)

/**
 * Text sizes that land on whole screen pixels, so letters are always even and sharp.
 * [layout] grows the spacing with the text when rounding made it larger.
 */
class IntelScale(fontScale: Float, gui: Int) {
    val body: Float = snap(fontScale, gui)
    val small: Float = snap(fontScale * 2 / 3, gui)
    val big: Float = snap(fontScale * 4 / 3, gui)
    val layout: Float = maxOf(fontScale, small * 1.5f)

    fun width(design: Int): Int = (design * layout).roundToInt()

    companion object {
        /** Never under two screen pixels per dot, which is as small as stays readable. */
        fun snap(wanted: Float, gui: Int): Float = maxOf((wanted * gui).roundToInt(), minOf(2, gui)).toFloat() / gui
    }
}

/**
 * Lays out and draws the panel's contents.
 *
 * Every section takes a top edge and returns its bottom edge. Running a section with
 * [IntelView.measure] walks the same code without drawing, so measured and drawn heights
 * can't disagree.
 */
class IntelView(private val canvas: IntelCanvas, private val options: IntelOptions) {
    val hits = mutableListOf<IntelHit>()
    private var drawing = true

    private val scale = IntelScale(options.scale, options.gui)
    internal val body = scale.body
    internal val small = scale.small
    internal val big = scale.big

    /** Row heights, from the text that has to fit in them. */
    internal val line = maxOf(s(7), ceil(7 * small).toInt() + 2)
    internal val row = maxOf(s(10), ceil(7 * small).toInt() + 4)
    internal val tallRow = maxOf(s(12), ceil(7 * body).toInt() + 4)
    internal val titleBar = maxOf(s(15), ceil(7 * body).toInt() + 6)

    internal fun s(n: Int): Int = (n * scale.layout).roundToInt().coerceAtLeast(1)

    /** Top of text that sits in the middle of a row. */
    internal fun mid(y: Int, height: Int, font: Float): Int = y + ((height - 7 * font) / 2).roundToInt()

    fun measure(section: IntelView.() -> Int): Int {
        drawing = false
        try {
            return section()
        } finally {
            drawing = true
        }
    }

    // ------------------------------------------------------------- fixed top part

    private val calcButton get() = options.advanced && options.calcAllowed

    /** One line that is always there: who moves first. It doubles as the handle to drag. */
    fun header(model: CalcRenderModel, x: Int, y: Int, width: Int, collapsed: Boolean): Int {
        val (label, color) = if (model.fairPlay) tr("Fair Play") to Colors.ACCENT else speedVerdict(model.speed)
        fill(x, y, width, titleBar, Colors.HEADER)
        fill(x, y, s(2), titleBar, color)
        val fold = LayoutRect(x + width - titleBar, y, titleBar, titleBar)
        iconButton(fold, if (collapsed) Glyphs.PLUS else Glyphs.MINUS, IntelAction.ToggleCollapsed)
        val calcWidth = if (calcButton) textPixels(tr("Calc"), small) + s(6) else 0
        val calc = LayoutRect(fold.x - calcWidth, y + (titleBar - row) / 2, calcWidth, row)
        if (calcButton) {
            hit(calc, IntelAction.ToggleCalc)
            fill(calc.x, calc.y, calc.width, calc.height, if (options.calcOpen || hovered(calc)) Colors.ACCENT_DARK else Colors.LINE)
            text(tr("Calc"), calc.x + s(3), mid(calc.y, calc.height, small), Colors.TEXT, small)
        }
        name(label, x + s(4), y, titleBar, calc.x - x - s(9), Colors.TEXT)
        return y + titleBar
    }

    /** The bar on top of the calculator and the recap. */
    internal fun titleBar(title: String, color: Int, x: Int, y: Int, width: Int, close: IntelAction, detail: String = "", extra: Pair<String, IntelAction>? = null): Int {
        fill(x, y, width, titleBar, Colors.HEADER)
        fill(x, y, s(2), titleBar, color)
        val button = LayoutRect(x + width - titleBar, y, titleBar, titleBar)
        iconButton(button, Glyphs.CLOSE, close)
        var right = button.x - s(1)
        extra?.let { (label, action) ->
            val extraWidth = textPixels(label, small) + s(6)
            val area = LayoutRect(right - extraWidth, y + (titleBar - row) / 2, extraWidth, row)
            hit(area, action)
            fill(area.x, area.y, area.width, area.height, if (hovered(area)) Colors.ACCENT_DARK else Colors.LINE)
            text(label, area.x + s(3), mid(area.y, area.height, small), Colors.TEXT, small)
            right = area.x - s(3)
        }
        val detailLeft = textRight(detail, right, mid(y, titleBar, small), Colors.DIM, small)
        name(title, x + s(4), y, titleBar, detailLeft - x - s(9), Colors.TEXT)
        return y + titleBar
    }

    private fun iconButton(area: LayoutRect, glyph: List<String>, action: IntelAction) {
        hit(area, action)
        glyph(glyph, area, if (hovered(area)) Colors.TEXT else Colors.DIM)
    }

    /** What stays visible while the panel is folded: the best move. */
    fun summary(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        val best = bestMove(model.yourMoves) ?: return y
        return moveRow(best, x, y + s(2), width, yours = true, best = true, plain = true) + s(1)
    }

    private fun speedVerdict(speed: SpeedOutlook?): Pair<String, Int> = when (speed?.verdict) {
        null -> tr("Speed unknown") to Colors.DIM
        SpeedVerdict.YOU_FIRST -> tr("You move first") to Colors.GOOD
        SpeedVerdict.YOU_LIKELY -> tr("You likely move first") to Colors.GOOD_SOFT
        SpeedVerdict.UNCLEAR -> tr("Could go either way") to Colors.WARN
        SpeedVerdict.THEY_LIKELY -> tr("They likely move first") to Colors.BAD_SOFT
        SpeedVerdict.THEY_FIRST -> tr("They move first") to Colors.BAD
    }

    fun tabs(current: IntelTab, x: Int, y: Int, width: Int, all: List<IntelTab> = IntelTab.entries): Int =
        tabStrip(all.map { Triple(it.title, it == current, IntelAction.OpenTab(it)) }, x, y, width)

    internal fun tabStrip(all: List<Triple<String, Boolean, IntelAction>>, x: Int, y: Int, width: Int): Int {
        val height = tallRow
        val each = width / all.size
        fill(x, y + height - 1, width, 1, Colors.LINE)
        all.forEachIndexed { index, (title, selected, action) ->
            val left = x + each * index
            val area = LayoutRect(left, y, if (index == all.lastIndex) x + width - left else each, height)
            if (!selected) hit(area, action)
            if (selected) fill(area.x, y + height - 1, area.width, 1, Colors.ACCENT)
            val color = if (selected || hovered(area)) Colors.TEXT else Colors.DIM
            val shown = fit(tr(title), area.width - 2, small)
            text(shown, area.x + (area.width - textPixels(shown, small)) / 2, mid(y, height, small), color, small)
        }
        return y + height
    }

    // ---------------------------------------------------------------- tab bodies

    fun content(tab: IntelTab, model: CalcRenderModel, x: Int, y: Int, width: Int): Int = when (tab) {
        IntelTab.FIGHT -> fight(model, x, y, width)
        IntelTab.SCOUT -> scout(model, x, y, width)
        IntelTab.TEAM -> team(model, x, y, width)
        IntelTab.FIELD -> field(options.field, x, y, width)
    }.let { mode(x, it + s(2), width) } + s(2)

    /** The position lock and the Simple or Advanced switch, at the end of every tab. */
    private fun mode(x: Int, y: Int, width: Int): Int {
        val lock = tr("Lock position")
        val lockArea = LayoutRect(x, y, textPixels(lock, small) + s(6), row)
        hit(lockArea, IntelAction.ToggleLock)
        fill(lockArea.x, lockArea.y, lockArea.width, lockArea.height, if (options.locked || hovered(lockArea)) Colors.ACCENT_DARK else Colors.LINE)
        text(lock, x + s(3), mid(y, row, small), if (options.locked) Colors.TEXT else Colors.DIM, small)
        var right = x + width
        for ((label, advanced) in listOf(tr("Advanced") to true, tr("Simple") to false)) {
            val area = LayoutRect(right - textPixels(label, small) - s(6), y, textPixels(label, small) + s(6), row)
            hit(area, IntelAction.SetAdvanced(advanced))
            fill(area.x, area.y, area.width, area.height, if (options.advanced == advanced || hovered(area)) Colors.ACCENT_DARK else Colors.LINE)
            text(label, area.x + s(3), mid(y, row, small), if (options.advanced == advanced) Colors.TEXT else Colors.DIM, small)
            right = area.x - 1
        }
        return y + row
    }

    private fun fight(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        var top = y + s(2)
        if (model.isPreview) top = backButton(model, x, top, width) + s(2)
        val attacks = model.yourMoves.filter { it.outcome != CalcMoveOutcome.STATUS }
        if (attacks.isEmpty()) top = note(tr("No attacking moves"), x, top + s(1), width)
        val best = bestMove(attacks)
        attacks.forEach { top = moveRow(it, x, top, width, yours = true, best = it === best) }

        // Only what they have actually shown; likely moves are on the Scout tab.
        val seen = model.opponentMoves.filter { !it.guessed && it.outcome != CalcMoveOutcome.STATUS }
        if (seen.isNotEmpty()) {
            top = heading(tr("Their moves"), x, top, width)
            seen.forEach { top = moveRow(it, x, top, width, yours = false, best = false) }
        }
        model.hazardNote?.let { top = note(tr("On entry: %s", it), x, top + s(1), width) }
        return top
    }

    private fun threats(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        var left = x
        var top = y
        model.threats.forEach { threat ->
            val label = "${typeLabel(threat.typeName)} ${multiplier(threat.multiplier)}"
            val chipWidth = textPixels(label, small) + s(4)
            if (left + chipWidth > x + width) {
                left = x
                top += line + s(2)
            }
            chip(label, left, top + s(1), chipWidth, canvas.typeColor(threat.typeName))
            left += chipWidth + s(2)
        }
        return top + line + s(3)
    }

    private fun moveRow(
        move: DamageEstimate, x: Int, y: Int, width: Int, yours: Boolean, best: Boolean, plain: Boolean = false
    ): Int {
        val height = tallRow
        if (!plain && (move.emphasized || best)) fill(x, y, width, height - 1, if (move.emphasized) Colors.CARD_HOVER else Colors.CARD)
        fill(x, y, s(2), height - 1, move.typeName?.let(canvas::typeColor) ?: Colors.DIM)
        val left = x + s(5)
        val right = x + width - s(3)
        val valueLeft = if (move.supported) damageText(move, right, y, yours)
        else textRight(fit(tr(move.warnings.firstOrNull() ?: "Can't calculate"), maxOf(width / 2, right - left - s(4) - textPixels(move.moveName, small)), small), right, mid(y, height - 1, small), Colors.DIM, small)
        val hitsText = if (options.showHitCount && move.maxHits > 1) {
            if (move.minHits == move.maxHits) "x${move.maxHits}" else "x${move.minHits}-${move.maxHits}"
        } else ""
        val hitsWidth = if (hitsText.isEmpty()) 0 else textPixels(hitsText, small) + s(3)
        val color = if (best) Colors.GOLD else if (move.supported) Colors.TEXT else Colors.DIM
        val nameRight = name(move.moveName, left, y, height - 1, valueLeft - left - s(4) - hitsWidth, color)
        if (hitsWidth > 0) text(hitsText, nameRight + s(2), mid(y, height - 1, small), Colors.DIM, small)
        return y + height
    }

    /** "84-102%", with the knockout odds in front of it when there is a real chance. Returns its left edge. */
    private fun damageText(move: DamageEstimate, right: Int, y: Int, yours: Boolean): Int {
        val height = tallRow - 1
        if (move.outcome == CalcMoveOutcome.IMMUNE) return textRight(tr("Immune"), right, mid(y, height, small), Colors.DIM, small)
        if (move.outcome == CalcMoveOutcome.STATUS) return textRight(tr("Status"), right, mid(y, height, small), Colors.DIM, small)
        val color = outcomeColor(move.outcome, yours)
        var left = textRight(range(move), right, mid(y, height, body), color, body)
        if (options.showCrit && move.critMinPercent != null && move.critMaxPercent != null) {
            left = textRight(tr("crit %s", range(move.critMinPercent, move.critMaxPercent)), left - s(3), mid(y, height, small), Colors.DIM, small)
        }
        val knockout = move.outcome.isOhko || move.outcome == CalcMoveOutcome.KO
        return if (knockout) textRight(shortKo(move.koLabel), left - s(3), mid(y, height, small), color, small) else left
    }

    private fun scout(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        val opponent = model.selectedOpponent ?: return note(tr("No opponent on the field"), x, y + s(3), width)
        val set = model.opponentSet
        var top = heading(tr("Their build"), x, y, width)
        top = scoutRow(ScoutRow.ITEM, tr("Item"), set.item.first ?: if (set.item.second.isCertain) tr("None") else tr("Unknown"), set.item.second, set.itemOptions.size, null, x, top, width)
        top = scoutRow(ScoutRow.ABILITY, tr("Ability"), set.ability.first ?: tr("Unknown"), set.ability.second, set.abilityOptions.size, null, x, top, width)
        val spread = set.spread
        top = scoutRow(
            ScoutRow.BUILD, tr("Build"), spread?.label ?: tr("Unknown"), spread?.state ?: InferenceValueState.UNKNOWN,
            set.spreadOptions.size, spread?.let { "${it.nature}  ${evs(it.evs)}" }, x, top, width
        )

        model.speed?.let {
            val theirs = if (it.theirMin == it.theirMax) "${it.theirMin}" else "${it.theirMin}-${it.theirMax}"
            top = note(tr("Speed: you %s, them %s", it.yourSpeed, theirs), x, top + s(1), width, Colors.TEXT)
            if (it.scarfWouldFlip && !it.trickRoom) top = note(tr("A Choice Scarf would change who moves first"), x, top, width)
        }
        if (opponent.revealedMoves.isNotEmpty()) {
            top = heading(tr("Moves seen"), x, top, width)
            top = note(opponent.revealedMoves.joinToString(", "), x, top, width, Colors.TEXT)
        }
        val likely = model.opponentMoves.filter { it.guessed && it.outcome != CalcMoveOutcome.STATUS }
        if (likely.isNotEmpty()) {
            top = heading(tr("Likely moves"), x, top, width)
            likely.forEach { top = moveRow(it, x, top, width, yours = false, best = false) }
        } else if (opponent.revealedMoves.isEmpty() && model.threats.isNotEmpty()) {
            top = heading(tr("Their types against you"), x, top, width)
            top = threats(model, x, top, width)
        }
        if (set.ability.second != InferenceValueState.REVEALED && opponent.legalAbilities.size > 1) {
            top = heading(tr("Possible abilities"), x, top, width)
            top = note(opponent.legalAbilities.joinToString(", "), x, top, width, Colors.TEXT)
        }
        model.notes.filterNot { it.startsWith("Their stats are a guess") }.forEach { top = note(tr(it), x, top, width) }
        return top
    }

    private fun scoutRow(
        row: ScoutRow, label: String, value: String, state: InferenceValueState, optionCount: Int, detail: String?,
        x: Int, y: Int, width: Int
    ): Int {
        val height = if (detail == null) tallRow else tallRow + line
        fill(x, y, width, height - 1, Colors.CARD)
        val textTop = mid(y, tallRow - 1, small)
        text(label, x + s(3), textTop, Colors.DIM, small)
        var right = x + width - s(1)
        // Once something has been seen there is nothing left to choose.
        if (state != InferenceValueState.REVEALED && optionCount > 1) {
            right = arrow(Glyphs.RIGHT, IntelAction.Step(row, 1), right, y, tallRow - 1)
            right = arrow(Glyphs.LEFT, IntelAction.Step(row, -1), right, y, tallRow - 1)
            if (state == InferenceValueState.MANUAL) right = arrow(Glyphs.CLOSE, IntelAction.Clear(row), right, y, tallRow - 1)
        }
        val (tag, color) = when (state) {
            InferenceValueState.REVEALED -> tr("Seen") to Colors.GOOD
            InferenceValueState.MANUAL -> tr("Your pick") to Colors.ACCENT
            InferenceValueState.GUESSED -> tr("Guess") to Colors.WARN
            InferenceValueState.UNKNOWN -> "" to Colors.DIM
        }
        val tagLeft = textRight(tag, right - s(2), textTop, color, small)
        val valueLeft = x + s(8) + textPixels(tr("Ability"), small)
        text(fit(value, tagLeft - valueLeft - s(3), small), valueLeft, textTop, if (state == InferenceValueState.UNKNOWN) Colors.DIM else Colors.TEXT, small)
        if (detail != null) text(fit(detail, x + width - valueLeft - s(3), small), valueLeft, y + tallRow - 1, Colors.DIM, small)
        return y + height
    }

    /** A small square button ending at [right]; returns where the next one can end. */
    internal fun arrow(glyph: List<String>, action: IntelAction, right: Int, y: Int, height: Int): Int {
        val size = height - 2
        val area = LayoutRect(right - size, y + 1, size, size)
        hit(area, action)
        fill(area.x, area.y, size, size, if (hovered(area)) Colors.ACCENT_DARK else Colors.LINE)
        glyph(glyph, area, Colors.TEXT)
        return area.x - 1
    }

    private fun glyph(rows: List<String>, area: LayoutRect, color: Int) {
        val dot = scale.layout.roundToInt().coerceAtLeast(1).let { if (rows.size * it > area.height - 2) 1 else it }
        val left = area.x + (area.width - rows[0].length * dot) / 2
        val top = area.y + (area.height - rows.size * dot) / 2
        rows.forEachIndexed { y, line -> line.forEachIndexed { x, c -> if (c == '#') fill(left + x * dot, top + y * dot, dot, dot, color) } }
    }

    internal object Glyphs {
        val PLUS = listOf("..#..", "..#..", "#####", "..#..", "..#..")
        val MINUS = listOf("#####")
        val CLOSE = listOf("#...#", ".#.#.", "..#..", ".#.#.", "#...#")
        val LEFT = listOf("..#", ".#.", "#..", ".#.", "..#")
        val RIGHT = listOf("#..", ".#.", "..#", ".#.", "#..")
        val LEFT_FAR = listOf("..#..#", ".#..#.", "#..#..", ".#..#.", "..#..#")
        val RIGHT_FAR = listOf("#..#..", ".#..#.", "..#..#", ".#..#.", "#..#..")
    }

    private fun team(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        var top = y
        if (model.isPreview) top = backButton(model, x, top + s(2), width)
        val gap = s(4)
        val column = (width - gap) / 2
        val left = teamColumn(tr("Yours"), model.playerTabs, x, top, column) { tab -> IntelAction.ViewYours(tab.uuid).takeUnless { model.fairPlay || tab.isDisabled } }
        val right = teamColumn(tr("Theirs"), model.opponentTabs, x + width - column, top, column) { tab ->
            if (model.fairPlay || tab.isDisabled) IntelAction.Inspect(tab.uuid) else IntelAction.ViewTheirs(tab.uuid)
        }
        val bottom = maxOf(left, right)
        return if (model.opponentTabs.isEmpty()) bottom else note(tr("Hover an opponent for details"), x, bottom + s(2), width)
    }

    private fun teamColumn(title: String, tabs: List<CalcPreviewTab>, x: Int, y: Int, width: Int, action: (CalcPreviewTab) -> IntelAction?): Int {
        var top = heading(title, x, y, width)
        if (tabs.isEmpty()) return note(tr("None yet"), x, top, width)
        val height = row + s(3)
        var trainer: String? = null
        tabs.groupBy { it.trainer }.values.flatten().forEach { tab ->
            if (tab.trainer != null && tab.trainer != trainer) {
                trainer = tab.trainer
                text(fit(tab.trainer, width, small), x, mid(top, line + s(2), small), Colors.ACCENT, small)
                top += line + s(2)
            }
            val area = LayoutRect(x, top, width, height)
            val onClick = action(tab)
            if (onClick != null) hit(area, onClick)
            fill(x, top, width, height - 1, if (tab.isSelected || (onClick != null && hovered(area))) Colors.CARD_HOVER else Colors.CARD)
            if (tab.isActive) fill(x, top, s(1), height - 1, Colors.ACCENT)
            val textTop = mid(top, height - 1 - s(1), small)
            val status = if (tab.isDisabled) "KO" else "${tab.hpPercent}%"
            val statusLeft = textRight(status, x + width - s(3), textTop, if (tab.isDisabled) Colors.BAD else Colors.DIM, small)
            text(fit(tab.label, statusLeft - x - s(6), small), x + s(4), textTop, if (tab.isDisabled) Colors.DIM else Colors.TEXT, small)
            hpBar(tab.hpPercent, x, top + height - 1 - s(1), width)
            top += height
        }
        return top
    }

    internal fun hpBar(percent: Int, x: Int, y: Int, width: Int) {
        fill(x, y, width, s(1), Colors.LINE)
        if (percent > 0) fill(x, y, (width * percent.coerceAtMost(100) / 100).coerceAtLeast(1), s(1), hpColor(percent))
    }

    private fun backButton(model: CalcRenderModel, x: Int, y: Int, width: Int): Int {
        val area = LayoutRect(x, y, width, row)
        hit(area, IntelAction.BackToField)
        fill(x, y, width, row, if (hovered(area)) Colors.ACCENT_DARK else Colors.LINE)
        glyph(Glyphs.LEFT, LayoutRect(x, y, row, row), Colors.TEXT)
        val fitted = fit("${model.selectedPlayer?.speciesLabel ?: "?"} vs ${model.selectedOpponent?.speciesLabel ?: "?"}", width - row * 2, small)
        text(fitted, x + (width - textPixels(fitted, small)) / 2, mid(y, row, small), Colors.TEXT, small)
        return y + row
    }

    // -------------------------------------------------------------------- pieces

    /** Background and thin border of a box, with its corners softened. */
    fun frame(x: Int, y: Int, width: Int, height: Int, solid: Boolean = false) {
        fill(x, y, width, height, if (solid) Colors.PANEL or (0xFF shl 24) else Colors.PANEL)
        fill(x, y - 1, width, 1, Colors.BORDER)
        fill(x, y + height, width, 1, Colors.BORDER)
        fill(x - 1, y, 1, height, Colors.BORDER)
        fill(x + width, y, 1, height, Colors.BORDER)
    }

    /** A quiet section title with a rule running to the edge. */
    internal fun heading(title: String, x: Int, y: Int, width: Int): Int {
        val top = y + s(2)
        val shown = fit(title, width - s(4), small)
        text(shown, x, mid(top, row, small), Colors.DIM, small)
        val ruleLeft = x + textPixels(shown, small) + s(3)
        fill(ruleLeft, top + row / 2, x + width - ruleLeft, 1, Colors.LINE)
        return top + row
    }

    internal fun note(message: String, x: Int, y: Int, width: Int, color: Int = Colors.DIM): Int {
        var top = y
        IntelText.wrap(message, width - s(2)) { textPixels(it, small) }.forEach {
            text(it, x, mid(top, line, small), color, small)
            top += line
        }
        return top
    }

    internal fun chip(label: String, x: Int, y: Int, width: Int, color: Int) {
        fill(x, y, width, line + 1, color)
        text(label, x + s(2), mid(y, line + 1, small), if (isLight(color)) Colors.INK else Colors.PAPER, small, shadow = false)
    }

    internal fun typeLabel(typeName: String): String = typeName.lowercase().replaceFirstChar { it.uppercase() }

    internal fun typeColor(typeName: String): Int = canvas.typeColor(typeName)

    internal fun fill(x: Int, y: Int, width: Int, height: Int, color: Int) {
        if (drawing && width > 0 && height > 0) canvas.fill(x, y, width, height, color)
    }

    internal fun text(value: String, x: Int, y: Int, color: Int, scale: Float, shadow: Boolean = true) {
        if (drawing && value.isNotEmpty()) canvas.text(value, x, y, color, scale, shadow && !Colors.theme.light)
    }

    /** A name in the middle of a row: smaller if it is too long, and only cut if that is still too long. Returns its right edge. */
    internal fun name(value: String, x: Int, y: Int, height: Int, width: Int, color: Int): Int {
        val font = if (textPixels(value, body) <= width) body else small
        val shown = fit(value, width, font)
        text(shown, x, mid(y, height, font), color, font)
        return x + textPixels(shown, font)
    }

    /** Draws text ending at [right] and returns where it starts. */
    internal fun textRight(value: String, right: Int, y: Int, color: Int, scale: Float): Int {
        val left = right - textPixels(value, scale)
        text(value, left, y, color, scale)
        return left
    }

    internal fun textPixels(value: String, scale: Float): Int = ceil(canvas.textWidth(value) * scale).toInt()

    internal fun fit(value: String, width: Int, scale: Float): String = IntelText.fit(value, width) { textPixels(it, scale) }

    internal fun hit(area: LayoutRect, action: IntelAction) {
        if (drawing) hits += IntelHit(area, action)
    }

    internal fun hovered(area: LayoutRect): Boolean = area.contains(options.mouseX, options.mouseY)

    internal fun hpColor(percent: Int): Int = when {
        percent > 50 -> Colors.GOOD
        percent > 20 -> Colors.WARN
        else -> Colors.BAD
    }

    private fun isLight(color: Int): Boolean =
        ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000 > 150

    private fun evs(evs: CalcStats): String {
        val parts = listOf(evs.hp to "HP", evs.atk to "Atk", evs.def to "Def", evs.spa to "SpA", evs.spd to "SpD", evs.spe to "Spe")
            .filter { it.first > 0 }.map { "${it.first} ${it.second}" }
        return if (parts.isEmpty()) "no EVs" else parts.joinToString(" / ")
    }

    companion object {
        /** The greener, the better for you; the redder, the worse. So their knockout is red and yours is green. */
        fun outcomeColor(outcome: CalcMoveOutcome, yours: Boolean): Int {
            val ladder = listOf(Colors.GOOD, Colors.GOOD_SOFT, Colors.WARN, Colors.BAD_SOFT, Colors.BAD)
            val step = when (outcome) {
                CalcMoveOutcome.GUARANTEED_OHKO, CalcMoveOutcome.KO -> 0
                CalcMoveOutcome.LIKELY_OHKO -> 1
                CalcMoveOutcome.TWO_HKO -> 2
                CalcMoveOutcome.THREE_HKO -> 3
                CalcMoveOutcome.FOUR_HKO_PLUS -> 4
                else -> return Colors.DIM
            }
            return if (yours) ladder[step] else ladder[ladder.lastIndex - step]
        }

        /** "OHKO" or "62%": the odds alone, since the colour already says it is a knockout. */
        fun shortKo(label: String): String = if (label.endsWith("% OHKO")) label.removeSuffix(" OHKO") + " KO" else "KO"

        /** Rounds down, so 99.8% never reads as a knockout. */
        fun range(low: Double, high: Double): String {
            fun whole(value: Double) = if (value > 0 && value < 1) "<1" else value.toInt().toString()
            return if (whole(low) == whole(high)) "${whole(low)}%" else "${whole(low)}-${whole(high)}%"
        }

        fun range(move: DamageEstimate): String = range(move.minPercent ?: 0.0, move.maxPercent ?: 0.0)

        fun multiplier(value: Double): String = when (value) {
            0.25 -> "1/4x"
            0.5 -> "1/2x"
            else -> if (value == value.toInt().toDouble()) "${value.toInt()}x" else "${value}x"
        }

        fun bestMove(moves: List<DamageEstimate>): DamageEstimate? = moves
            .filter { it.supported && (it.maxPercent ?: 0.0) > 0.0 }
            .maxByOrNull {
                val knockout = if (it.outcome.isOhko || it.outcome == CalcMoveOutcome.KO) it.koChance else 0.0
                knockout * 100 + (((it.minPercent ?: 0.0) + (it.maxPercent ?: 0.0)) / 2).coerceAtMost(100.0)
            }
    }

    object Colors {
        var theme = Theme.NAVY
        val PANEL: Int get() = theme.panel
        val HEADER: Int get() = theme.header
        val CARD: Int get() = theme.card
        val CARD_HOVER: Int get() = theme.cardHover
        val LINE: Int get() = theme.line
        val BORDER: Int get() = theme.border
        val TRACK: Int get() = theme.track
        val ACCENT: Int get() = theme.accent
        val ACCENT_DARK: Int get() = theme.accentDark
        val TEXT: Int get() = theme.text
        val DIM: Int get() = theme.dim
        val GOLD: Int get() = theme.gold
        /** Text on light and on dark type colours, whatever the theme. */
        const val INK = 0xFF10182A.toInt()
        const val PAPER = 0xFFF0F4FA.toInt()

        /** The small icons and boosts lie on the battle itself and hold pale pictures, so they are always dark. */
        val plate: Theme get() = if (theme.light) Theme.NAVY else theme

        /** Swaps green to red for blue to orange, which red-green colorblind players can tell apart. */
        var colorblind = false

        /** Best to worst. */
        private fun ladder(step: Int, light: Boolean): Int = (if (light) {
            if (colorblind) LIGHT_ALTERNATIVE else LIGHT_USUAL
        } else if (colorblind) ALTERNATIVE else USUAL)[step].toInt()
        private val USUAL = longArrayOf(0xFF4DE07F, 0xFFB8E85A, 0xFFFFD23F, 0xFFFF9A4D, 0xFFFF6262)
        private val ALTERNATIVE = longArrayOf(0xFF3D9BFF, 0xFF9AD6FF, 0xFFFFF3B0, 0xFFFFB84D, 0xFFF2701D)
        private val LIGHT_USUAL = longArrayOf(0xFF0B6B33, 0xFF4A6600, 0xFF7D5300, 0xFFA34000, 0xFFB01828)
        private val LIGHT_ALTERNATIVE = longArrayOf(0xFF0A3FA8, 0xFF2C6E9E, 0xFF4A4A3A, 0xFF8A5A00, 0xFF7A2E00)
        val GOOD: Int get() = ladder(0, theme.light)
        val GOOD_SOFT: Int get() = ladder(1, theme.light)
        val WARN: Int get() = ladder(2, theme.light)
        val BAD_SOFT: Int get() = ladder(3, theme.light)
        val BAD: Int get() = ladder(4, theme.light)
        val PLATE_GOOD: Int get() = ladder(0, false)
        val PLATE_BAD: Int get() = ladder(4, false)
        const val NEUTRAL = 0xFF6F9BD8.toInt()
    }
}

/** Text fitting that only needs a way to measure. */
object IntelText {
    fun fit(text: String, maxWidth: Int, measure: (String) -> Int): String {
        if (measure(text) <= maxWidth) return text
        if (maxWidth <= 0) return ""
        var end = text.length
        while (end > 0) {
            val shorter = text.take(end).trimEnd() + ".."
            if (measure(shorter) <= maxWidth) return shorter
            end--
        }
        return ""
    }

    fun wrap(text: String, maxWidth: Int, measure: (String) -> Int): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        text.split(' ').filter { it.isNotEmpty() }.forEach { word ->
            val joined = if (line.isEmpty()) word else "$line $word"
            if (measure(joined) <= maxWidth) {
                line = joined
            } else {
                if (line.isNotEmpty()) lines += line
                line = fit(word, maxWidth, measure)
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }
}
