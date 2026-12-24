package net.battlepanel.ui.intel

import net.battlepanel.calc.CalcField
import net.battlepanel.calc.CalcMoveOutcome
import net.battlepanel.calc.CalcRow
import net.battlepanel.calc.CalcSheet
import net.battlepanel.tracking.FieldGroup
import net.battlepanel.tracking.FoeNote
import net.battlepanel.tracking.MoveHint
import net.battlepanel.tracking.RecapSummary
import net.battlepanel.ui.intel.IntelView.Colors
import net.battlepanel.ui.shared.LayoutRect
import net.battlepanel.ui.shared.tr
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Plain type-chart wording: all the damage information given against another player. */
fun effectivenessLabel(multiplier: Double): Pair<String, Int> = when {
    multiplier <= 0.0 -> tr("No effect") to Colors.DIM
    multiplier < 1.0 -> tr("Not very effective") to Colors.BAD_SOFT
    multiplier == 1.0 -> tr("Neutral") to Colors.TEXT
    multiplier >= 4.0 -> tr("Super effective x4") to Colors.GOOD
    else -> tr("Super effective") to Colors.GOOD
}

/** The line under the header in a battle against a player. */
fun IntelView.moveHint(hint: MoveHint?, x: Int, y: Int, width: Int): Int {
    var top = y + s(1)
    val right = x + width - s(1)
    if (hint == null) {
        text(fit(tr("Hover a move to see its matchup"), width, small), x, mid(top, tallRow, small), Colors.DIM, small)
        return top + tallRow
    }
    if (hint.results.size > 1) {
        text(fit(hint.moveName, width, body), x, mid(top, tallRow, body), Colors.TEXT, body)
        top += tallRow
    }
    val results = hint.results.map { (foe, multiplier) -> (if (hint.results.size > 1) tr("vs %s", foe) else hint.moveName) to effectivenessLabel(multiplier) }
        .ifEmpty { listOf(hint.moveName to (tr("Status move") to Colors.DIM)) }
    fun room(verdict: String) = right - textPixels(fit(verdict, width - s(30), small), small) - x - s(4)
    // One size for every name, or the smaller one looks less important.
    val font = if (results.all { (name, verdict) -> textPixels(name, body) <= room(verdict.first) }) body else small
    results.forEach { (name, verdict) ->
        textRight(fit(verdict.first, width - s(30), small), right, mid(top, tallRow, small), verdict.second, small)
        text(fit(name, room(verdict.first), font), x, mid(top, tallRow, font), Colors.TEXT, font)
        top += tallRow
    }
    return top
}

fun IntelView.field(groups: List<FieldGroup>, x: Int, y: Int, width: Int): Int {
    var top = y
    if (groups.all { it.lines.isEmpty() }) return note(tr("No weather, hazards or screens right now"), x, top + s(3), width)
    groups.filter { it.lines.isNotEmpty() }.forEach { group ->
        top = heading(tr(group.title), x, top, width)
        group.lines.forEach { entry ->
            fill(x, top, width, row - 1, Colors.CARD)
            if (entry.hazard) fill(x, top, s(1), row - 1, Colors.WARN)
            val left = textRight(entry.value, x + width - s(3), mid(top, row - 1, small), Colors.DIM, small)
            text(fit(entry.label, left - x - s(8), small), x + s(4), mid(top, row - 1, small), Colors.TEXT, small)
            top += row
        }
    }
    return top
}

/** Pops up beside the panel while one of their Pokémon is hovered on the Team tab. */
fun IntelView.foeCard(foe: FoeNote, x: Int, y: Int, width: Int): Int {
    val pad = s(5)
    val inner = width - pad * 2
    val left = x + pad
    fill(x, y, width, titleBar, Colors.HEADER)
    val level = textRight("Lv${foe.level}", x + width - pad, mid(y, titleBar, small), Colors.DIM, small)
    name(foe.name, left, y, titleBar, level - left - s(4), Colors.TEXT)
    var top = y + titleBar
    hpBar(foe.hpPercent, x, top, width)
    top += s(1) + s(3)
    var chipLeft = left
    foe.types.forEach { type ->
        val label = typeLabel(type)
        val chipWidth = textPixels(label, small) + s(4)
        chip(label, chipLeft, top, chipWidth, typeColor(type))
        chipLeft += chipWidth + s(2)
    }
    textRight(if (foe.hpPercent <= 0) "KO" else tr("%s%% HP", foe.hpPercent), left + inner, mid(top, line + 1, small), hpColor(foe.hpPercent), small)
    top += line + s(4)

    val labels = textPixels(tr("Affected"), small) + s(5)
    fun entry(label: String, value: String?, color: Int = Colors.TEXT) {
        text(tr(label), left, mid(top, line, small), Colors.DIM, small)
        val valueLeft = left + labels
        IntelText.wrap(value ?: tr("Not seen yet"), left + inner - valueLeft) { textPixels(it, small) }.forEach {
            text(it, valueLeft, mid(top, line, small), if (value == null) Colors.DIM else color, small)
            top += line
        }
        top += s(1)
    }
    foe.trainer?.let { entry("Trainer", it) }
    foe.status?.let { entry("Status", it, Colors.BAD_SOFT) }
    entry("Ability", foe.ability)
    entry("Item", foe.item)
    if (foe.boosts.isNotEmpty()) entry("Boosts", foe.boosts.joinToString(", ") { it.text })
    if (foe.conditions.isNotEmpty()) entry("Affected", foe.conditions.joinToString(", "), Colors.BAD_SOFT)
    if (foe.moves.isEmpty()) entry("Moves", null)
    foe.moves.forEachIndexed { index, move -> entry(if (index == 0) "Moves" else "", move) }
    return top + s(3)
}

// ------------------------------------------------------------------ calculator

fun IntelView.calculator(sheet: CalcSheet, x: Int, y: Int, width: Int): Int {
    val left = x + s(4)
    val inner = width - s(8)
    var top = titleBar(tr("Calculator"), Colors.ACCENT, x, y, width, IntelAction.ToggleCalc, extra = if (sheet.edited) tr("Reset") to IntelAction.CalcReset else null)
    top = tabStrip(
        listOf(Triple("You attack", sheet.youAttack, IntelAction.CalcSwap), Triple("They attack", !sheet.youAttack, IntelAction.CalcSwap)), left, top, inner
    ) + s(2)
    sheet.rows.forEach { top = calcRow(it, left, top, inner) }
    top += s(1)
    val result = sheet.result
    val problem = sheet.message?.let { tr(it) } ?: if (result == null || !result.supported) (result?.warnings?.firstOrNull() ?: "Can't calculate this one").let { tr(it) } else null
    if (problem != null || result == null) return note(problem.orEmpty(), left, top + s(1), inner) + s(3)

    // The answer sits on its own strip, coloured by how the hit turns out, so it is the first thing you see.
    val immune = result.outcome == CalcMoveOutcome.IMMUNE
    val low = IntelView.outcomeColor(result.outcome, sheet.youAttack)
    val high = IntelView.outcomeColor(sheet.bestCase ?: result.outcome, sheet.youAttack)
    val height = maxOf(titleBar, ceil(7 * big).toInt() + 6)
    fill(x, top, width, height, IntelView.Colors.CARD)
    if (low == high) fill(x, top, width, height, low and 0x33FFFFFF)
    fill(x, top, s(2), height, high)
    val ko = textRight(if (immune || sheet.knockouts != null) "" else tr(result.koLabel), left + inner, mid(top, height, body), high, body)
    val range = if (immune) tr("No effect") else IntelView.range(result)
    val font = if (textPixels(range, big) + s(8) <= ko - left) big else body
    val dash = range.indexOf('-')
    var next = left + s(1)
    // A wide range can span two outcomes, so each end gets its own colour.
    listOf(range.take(dash + 1) to low, range.drop(dash + 1) to high).forEach { (part, color) ->
        text(part, next, mid(top, height, font), color, font)
        next += textPixels(part, font)
    }
    if (!immune && next + s(3) + textPixels(tr("damage"), small) + s(3) <= ko) text(tr("damage"), next + s(3), mid(top, height, small), Colors.DIM, small)
    top += height + s(2)
    if (!immune) {
        sheet.knockouts?.let { (hardest, weakest) ->
            next = left
            listOf(tr(weakest) to low, " ${tr("to")} " to Colors.DIM, tr(hardest) to high).forEach { (part, color) ->
                text(part, next, mid(top, line, small), color, small)
                next += textPixels(part, small)
            }
            top += line
        }
        top = note(if (sheet.targetHp < 100) tr("%s HP, target has %s%% left", "${result.minDamage}-${result.maxDamage}", sheet.targetHp) else tr("%s HP with boosts and field", "${result.minDamage}-${result.maxDamage}"), left, top, inner)
        if (sheet.blank.any { it == CalcField.EV || it == CalcField.NATURE || it == CalcField.IV }) top = note(tr("Fill in stats to narrow this"), left, top, inner)
    }
    if (sheet.rows.any { it.whatIf }) top = note(tr("Includes your what-if boosts"), left, top, inner, Colors.ACCENT)
    val uncounted = listOfNotNull("ability".takeIf { CalcField.ABILITY in sheet.blank }, "item".takeIf { CalcField.ITEM in sheet.blank })
    if (uncounted.isNotEmpty()) top = note(tr("Not counted: %s", uncounted.joinToString(", ") { tr(it) }), left, top, inner)
    return top + s(2)
}

private fun IntelView.calcRow(entry: CalcRow, x: Int, y: Int, width: Int): Int {
    val area = LayoutRect(x, y, width, row)
    if (hovered(area)) fill(x, y, width, row, Colors.CARD)
    val textTop = mid(y, row, small)
    text(tr(entry.label), x + s(2), textTop, Colors.DIM, small)
    var right = x + width
    if (entry.seen) right = textRight(tr("Seen"), right - s(2), textTop, Colors.GOOD, small) - s(1)
    else {
        hit(area, IntelAction.CalcHover(entry.key))
        val evs = entry.key.field == CalcField.EV
        val unit = if (evs) 4 else 1
        if (evs) right = arrow(IntelView.Glyphs.RIGHT_FAR, IntelAction.CalcStep(entry.key, 32), right, y, row)
        right = arrow(IntelView.Glyphs.RIGHT, IntelAction.CalcStep(entry.key, unit), right, y, row)
        right = arrow(IntelView.Glyphs.LEFT, IntelAction.CalcStep(entry.key, -unit), right, y, row)
        if (evs) right = arrow(IntelView.Glyphs.LEFT_FAR, IntelAction.CalcStep(entry.key, -32), right, y, row)
    }
    val valueLeft = x + textPixels(tr("SpD nature"), small) + s(8)
    val blank = if (entry.key.field == CalcField.ABILITY || entry.key.field == CalcField.ITEM) tr("Unknown") else tr("Any")
    val boost = entry.key.field == CalcField.YOUR_BOOST || entry.key.field == CalcField.THEIR_BOOST
    val shown = when {
        boost && entry.whatIf -> tr("%s what if", entry.value.orEmpty())
        boost -> tr("%s now", entry.value.orEmpty())
        entry.key.field == CalcField.NATURE || entry.key.field == CalcField.ITEM -> tr(entry.value ?: blank)
        else -> entry.value ?: blank
    }
    val color = if (entry.whatIf) Colors.ACCENT else if (entry.value == null) Colors.DIM else Colors.TEXT
    text(fit(shown, right - valueLeft - s(2), small), valueLeft, textTop, color, small)
    return y + row
}

// ----------------------------------------------------------------------- recap

/** How the battle ended, and its colour. */
private fun ending(summary: RecapSummary): Pair<String, Int> = when {
    summary.won == null -> tr("Battle over") to Colors.ACCENT
    summary.won -> (if (summary.forfeited) tr("You won by forfeit") else tr("You won")) to Colors.GOOD
    else -> (if (summary.forfeited) tr("You forfeited") else tr("You lost")) to Colors.BAD
}

/** All that shows by itself after a battle; the command opens the rest. */
fun IntelView.recapLine(summary: RecapSummary, x: Int, y: Int, width: Int): Int {
    val (title, color) = ending(summary)
    return titleBar(title, color, x, y, width, IntelAction.DismissRecap, "/battlerecap")
}

fun IntelView.recap(summary: RecapSummary, x: Int, y: Int, width: Int): Int {
    val (title, color) = ending(summary)
    var top = titleBar(title, color, x, y, width, IntelAction.DismissRecap, if (summary.turns == 1) tr("1 turn") else tr("%s turns", summary.turns))
    val left = x + s(4)
    val inner = width - s(8)
    val right = left + inner
    fun percent(value: Float) = "${value.roundToInt()}%"
    if (summary.knockouts.isNotEmpty()) {
        top = heading(tr("Knockouts"), left, top, inner)
        val turns = textPixels("T00", small) + s(4)
        summary.knockouts.forEach { ko ->
            val textTop = mid(top, line + 1, small)
            text("T${ko.turn}", left, textTop, Colors.DIM, small)
            val moveLeft = textRight(fit(ko.move.orEmpty(), inner / 3, small), right, textTop, Colors.DIM, small)
            val said = if (ko.by == null) tr("%s fainted", ko.victim) else tr("%s beat %s", ko.by, ko.victim)
            text(fit(said, moveLeft - left - turns - s(3), small), left + turns, textTop, if (ko.theirs) Colors.GOOD_SOFT else Colors.BAD_SOFT, small)
            top += line + 1
        }
    }
    val biggest = listOf(tr("Yours") to summary.bestHit, tr("Theirs") to summary.worstHit).filter { it.second != null }
    if (biggest.isNotEmpty()) {
        top = heading(tr("Biggest hits"), left, top, inner)
        val labels = textPixels(tr("Theirs"), small) + s(5)
        biggest.forEach { (label, hit) ->
            val textTop = mid(top, line + 1, small)
            text(label, left, textTop, Colors.DIM, small)
            val amount = textRight(percent(hit!!.percent), right, textTop, Colors.TEXT, small)
            text(fit(tr("%s on %s", hit.move, hit.target), amount - left - labels - s(3), small), left + labels, textTop, Colors.TEXT, small)
            top += line + 1
        }
    }
    if (summary.dealt.isNotEmpty()) {
        top = heading(tr("Damage by your team"), left, top, inner)
        val most = summary.dealt.maxOf { it.second }.coerceAtLeast(1f)
        summary.dealt.forEach { (name, amount) ->
            val textTop = mid(top, line, small)
            val amountLeft = textRight(percent(amount), right, textTop, Colors.TEXT, small)
            text(fit(name, amountLeft - left - s(3), small), left, textTop, Colors.TEXT, small)
            top += line
            fill(left, top, inner, s(1), Colors.LINE)
            fill(left, top, (inner * amount / most).roundToInt().coerceAtLeast(1), s(1), Colors.ACCENT)
            top += s(1) + s(2)
        }
        top = note(tr("100% is one full health bar"), left, top, inner)
    }
    return top + s(3)
}

/** A small made-up panel, to see what a theme looks like. */
fun IntelView.themeSample(name: String, x: Int, y: Int, width: Int): Int {
    fill(x, y, width, titleBar, Colors.HEADER)
    fill(x, y, s(2), titleBar, Colors.ACCENT)
    name(name, x + s(4), y, titleBar, width - s(8), Colors.TEXT)
    val left = x + s(4)
    val inner = width - s(8)
    var top = tabStrip(IntelTab.entries.map { Triple(it.title, it == IntelTab.FIGHT, IntelAction.OpenTab(it)) }, left, y + titleBar, inner)
    for ((label, value, color) in listOf(
        Triple("Super effective", "86-101%", Colors.GOOD), Triple("Neutral", "45-53%", Colors.WARN), Triple("Not very effective", "18-21%", Colors.BAD)
    )) {
        fill(left, top, inner, tallRow - 1, Colors.CARD)
        fill(left, top, s(2), tallRow - 1, color)
        val valueLeft = textRight(value, left + inner - s(3), mid(top, tallRow - 1, body), color, body)
        text(fit(tr(label), valueLeft - left - s(9), small), left + s(5), mid(top, tallRow - 1, small), Colors.TEXT, small)
        top += tallRow
    }
    return top + s(2)
}
