package net.battlepanel.ui

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.battle.ActiveClientBattlePokemon
import com.cobblemon.mod.common.client.battle.ClientBattle
import net.battlepanel.BattleLogWidget
import net.battlepanel.BattleStateTracker
import net.battlepanel.BattlePanelMod
import net.battlepanel.PanelConfig
import net.battlepanel.UIUtils
import net.battlepanel.tracking.LiveNotes
import net.battlepanel.ui.intel.CalcBox
import net.battlepanel.ui.intel.IntelPanel
import net.battlepanel.ui.intel.IntelScale
import net.battlepanel.ui.intel.IntelView
import net.battlepanel.ui.shared.LayoutRect
import net.battlepanel.ui.shared.tr
import com.mojang.blaze3d.systems.RenderSystem
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.util.Identifier
import java.lang.reflect.Field
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Weather, terrain and hazard icons above the battle log, and stat boosts under each Pokémon's name. */
object FieldAndBoosts {
    private const val ICON = 12
    private val BACKGROUND get() = IntelView.Colors.plate.panel
    private val TEXT get() = IntelView.Colors.plate.text
    private val UP get() = IntelView.Colors.PLATE_GOOD
    private val DOWN get() = IntelView.Colors.PLATE_BAD

    /** The same small text as the panel, sharp at every GUI scale. */
    private var textScale = 2f / 3
    private val chipHeight get() = ceil(7 * textScale).toInt() + 4

    private var failed = false

    fun retry() { failed = false }

    fun render(context: DrawContext) {
        val battle = CobblemonClient.battle ?: return
        val client = MinecraftClient.getInstance()
        if (failed) return
        try {
            textScale = IntelScale.snap(2f / 3, client.window.scaleFactor.roundToInt().coerceAtLeast(1))
            if (PanelConfig.showFieldIcons) fieldIcons(context, client, battle.minimised)
            if (PanelConfig.showBoosts) boosts(context, client, battle)
        } catch (e: Exception) {
            // A drawing problem should cost the icons, never the game.
            failed = true
            BattlePanelMod.LOGGER.error("The field icons and boosts hit an error and are off until the next battle", e)
        }
    }

    // ------------------------------------------------------------ weather, terrain

    private fun fieldIcons(context: DrawContext, client: MinecraftClient, minimised: Boolean) {
        val icons = listOfNotNull(
            BattleStateTracker.weather?.let { Icon(it.type.name.lowercase(), BattleStateTracker.getWeatherTurnsRemaining().orEmpty(), TEXT) },
            BattleStateTracker.terrain?.let { Icon("${it.type.name.lowercase()}_terrain", BattleStateTracker.getTerrainTurnsRemaining().orEmpty(), TEXT) }
        ) + hazards(BattleStateTracker.getPlayerSideConditions(), tr("You"), DOWN) + hazards(BattleStateTracker.getOpponentSideConditions(), tr("Foe"), UP)
        if (icons.isEmpty()) return
        val screenWidth = client.window.scaledWidth
        val log = BattleLogWidget.shownBounds() ?: ExtrasLog.bounds()
            // Cobblemon's own log sits in this corner.
            ?: LayoutRect(screenWidth - 181, client.window.scaledHeight - 85, 169, 55)
        val height = ICON + 4
        val widths = icons.map { ICON + 4 + if (it.label.isEmpty()) 0 else pixels(client, it.label) + 4 }
        val start = startBeside(log, height + 2, listOf(IntelPanel.area(), CalcBox.area()))
        val rows = wrap(widths, (log.x + log.width - start).coerceAtLeast(60), 3)
        val total = rows.size * (height + 2)
        // No room above a log that was dragged to the top, so go below it instead.
        var y = if (log.y >= total) log.y - total else log.y + log.height + 2
        rows.forEach { row ->
            var x = start.coerceIn(0, (screenWidth - 60).coerceAtLeast(0))
            row.forEach { index ->
                val icon = icons[index]
                tile(context, x, y, widths[index], height, icon.edge, minimised)
                RenderSystem.enableBlend()
                context.drawTexture(
                    Identifier.of(BattlePanelMod.MOD_ID, "textures/gui/field/${icon.texture}.png"),
                    x + 2, y + 2, 0f, 0f, ICON, ICON, ICON, ICON
                )
                text(context, icon.label, x + ICON + 4, y + ((height - 7 * textScale) / 2).roundToInt(), icon.color, minimised)
                x += widths[index] + 3
            }
            y += height + 2
        }
    }

    private class Icon(val texture: String, val label: String, val color: Int, val edge: Int = IntelView.Colors.plate.border)

    /** A small box with a coloured line along the bottom. */
    private fun tile(context: DrawContext, x: Int, y: Int, width: Int, height: Int, edge: Int, minimised: Boolean) {
        context.fill(x, y, x + width, y + height - 1, UIUtils.applyMinimisedOpacity(BACKGROUND, minimised))
        context.fill(x, y + height - 1, x + width, y + height, UIUtils.applyMinimisedOpacity(edge, minimised))
    }

    /** Hazards say whose side they are on; stacked ones also show how many layers. */
    private fun hazards(
        side: Map<BattleStateTracker.SideCondition, BattleStateTracker.SideConditionState>, who: String, color: Int
    ): List<Icon> = LiveNotes.HAZARDS.mapNotNull { side[it] }
        .map { Icon(it.type.name.lowercase(), if (it.type.maxStacks > 1) "$who x${it.stacks}" else who, TEXT, color) }

    /** The left end of the icon row: the log's own edge, or just past a box that covers it. */
    fun startBeside(log: LayoutRect, rowHeight: Int, boxes: List<LayoutRect>): Int {
        val covered = boxes.filter { it.width > 0 && it.y < log.y && it.y + it.height > log.y - rowHeight && it.x < log.x + log.width && it.x + it.width > log.x }
        val start = maxOf(log.x, covered.maxOfOrNull { it.x + it.width + 3 } ?: log.x)
        return if (log.x + log.width - start >= 60) start else log.x
    }

    /** Splits items into rows no wider than [available]; each row lists item positions. */
    fun wrap(widths: List<Int>, available: Int, gap: Int): List<List<Int>> {
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0
        widths.forEachIndexed { index, width ->
            if (rows.isEmpty() || used + gap + width > available) {
                rows += mutableListOf(index)
                used = width
            } else {
                rows.last() += index
                used += gap + width
            }
        }
        return rows
    }

    /** Battle Extras replaces the log with its own and lets it be dragged, so ask it where the log is now. */
    private object ExtrasLog {
        private val fields: List<Field>? = runCatching {
            if (!FabricLoader.getInstance().isModLoaded("cobblemon-battle-extras")) return@runCatching null
            val widget = Class.forName("name.modid.client.battlelog.EnhancedBattleLogWidget")
            listOf("widgetX", "widgetY", "widgetW", "widgetH").map { name -> widget.getDeclaredField(name).also { it.isAccessible = true } }
        }.getOrNull()

        fun bounds(): LayoutRect? {
            val (x, y, width, height) = fields?.map { runCatching { it.getInt(null) }.getOrDefault(0) } ?: return null
            return if (width > 0 && height > 0) LayoutRect(x, y, width, height) else null
        }
    }

    // ---------------------------------------------------------------------- boosts

    data class Boost(val text: String, val raised: Boolean)

    /** "x2 Atk" for +2, "x0.5 Def" for -2; the biggest changes first. */
    fun labels(stages: Map<BattleStateTracker.BattleStat, Int>, name: (BattleStateTracker.BattleStat) -> String): List<Boost> =
        stages.filterValues { it != 0 }.entries.sortedWith(compareBy({ -abs(it.value) }, { it.key.ordinal })).map { (stat, stage) ->
            val accuracy = stat == BattleStateTracker.BattleStat.ACCURACY || stat == BattleStateTracker.BattleStat.EVASION
            Boost("x${multiplier(stage, if (accuracy) 3 else 2)} ${name(stat)}", stage > 0)
        }

    fun multiplier(stage: Int, base: Int): String {
        val clamped = stage.coerceIn(-6, 6)
        val value = if (clamped >= 0) (base + clamped).toDouble() / base else base.toDouble() / (base - clamped)
        return String.format(java.util.Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }

    /** Where Cobblemon draws a name plate; mirrors the arithmetic in its BattleOverlay. */
    fun tile(left: Boolean, rank: Int, slotsPerActor: Int, compact: Boolean, screenWidth: Int): LayoutRect {
        val width = if (compact) 128 else 140
        val inset = 12 + (slotsPerActor - rank - 1) * 4
        return LayoutRect(if (left) inset else screenWidth - inset - width, 10 + rank * (if (compact) 30 else 40), width, if (compact) 28 else 40)
    }

    private fun boosts(context: DrawContext, client: MinecraftClient, battle: ClientBattle) {
        val player = client.player?.uuid
        val yours = if (battle.side2.actors.any { it.uuid == player }) battle.side2 else battle.side1
        val theirs = if (yours === battle.side1) battle.side2 else battle.side1
        val format = battle.battleFormat.battleType
        val compact = format.pokemonPerSide > 1

        fun side(active: List<ActiveClientBattlePokemon>, left: Boolean, crowded: Boolean) = active.forEachIndexed { index, slot ->
            val pokemon = slot.battlePokemon ?: return@forEachIndexed
            val labels = labels(BattleStateTracker.getStatChanges(pokemon.uuid)) { it.abbr }
            if (labels.isEmpty()) return@forEachIndexed
            val rank = if (left) index else active.size - index - 1
            val tile = tile(left, rank, format.slotsPerActor, compact, client.window.scaledWidth)
            if (compact) beside(context, client, tile, left, labels, battle.minimised) else below(context, client, tile, boostLane(tile, left, crowded), labels, battle.minimised)
        }
        side(yours.activeClientBattlePokemon.toList(), true, extrasInstalled && BattleStateTracker.getPlayerSideConditions().isNotEmpty())
        side(theirs.activeClientBattlePokemon.toList(), false, extrasInstalled && BattleStateTracker.getOpponentSideConditions().isNotEmpty())
    }

    /**
     * Left and right edge for boosts under a name plate. When [crowded], Battle Extras has its
     * hazard bubbles in the middle there, so the boosts keep to the outer or inner side of them.
     */
    fun boostLane(tile: LayoutRect, left: Boolean, crowded: Boolean): Pair<Int, Int> =
        if (left) (tile.x + if (crowded) 76 else 38) to tile.x + tile.width - 2
        else tile.x + 4 to tile.x + if (crowded) 66 else tile.width - 38

    /** One name plate per side: rows under the name and health bar. */
    private fun below(context: DrawContext, client: MinecraftClient, tile: LayoutRect, lane: Pair<Int, Int>, labels: List<Boost>, minimised: Boolean) {
        val (start, end) = lane
        // Battle Extras writes its speed range directly under the health bar.
        var y = tile.y + if (extrasInstalled) 38 else 30
        var x = start
        labels.forEach { boost ->
            val width = pixels(client, boost.text) + 4
            if (x > start && x + width > end) {
                x = start
                y += chipHeight + 1
            }
            chip(context, boost, x, y, width, minimised)
            x += width + 2
        }
    }

    /** Doubles and triples stack their plates with no gap, so the boosts go next to them. */
    private fun beside(context: DrawContext, client: MinecraftClient, tile: LayoutRect, left: Boolean, labels: List<Boost>, minimised: Boolean) {
        val shown = if (labels.size <= 3) labels else labels.take(2) + Boost(tr("+%s more", labels.size - 2), labels[2].raised)
        shown.forEachIndexed { row, boost ->
            val width = pixels(client, boost.text) + 4
            chip(context, boost, if (left) tile.x + tile.width + 3 else tile.x - 3 - width, tile.y + 1 + row * (chipHeight + 1), width, minimised)
        }
    }

    private val extrasInstalled: Boolean by lazy { FabricLoader.getInstance().isModLoaded("cobblemon-battle-extras") }

    private fun chip(context: DrawContext, boost: Boost, x: Int, y: Int, width: Int, minimised: Boolean) {
        val color = if (boost.raised) UP else DOWN
        tile(context, x, y, width, chipHeight, color, minimised)
        text(context, boost.text, x + 2, y + ((chipHeight - 1 - 7 * textScale) / 2).roundToInt(), TEXT, minimised)
    }

    private fun text(context: DrawContext, value: String, x: Int, y: Int, color: Int, minimised: Boolean) {
        if (value.isNotEmpty()) UIUtils.drawText(context, value, x.toFloat(), y.toFloat(), UIUtils.applyMinimisedOpacity(color, minimised), textScale)
    }

    private fun pixels(client: MinecraftClient, value: String): Int = ceil(client.textRenderer.getWidth(value) * textScale).toInt()
}
