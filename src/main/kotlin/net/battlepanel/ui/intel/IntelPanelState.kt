package net.battlepanel.ui.intel

import com.google.gson.GsonBuilder
import net.battlepanel.BattlePanelMod
import net.battlepanel.ui.shared.HudLayout
import net.fabricmc.loader.api.FabricLoader
import java.io.File

/** Where the panel sits, how big it is and which tab is open; remembered between sessions. */
object IntelPanelState {
    const val DEFAULT_WIDTH = 160
    const val MIN_WIDTH = 130
    const val MAX_WIDTH = 320
    const val MIN_HEIGHT = 60
    const val MIN_FONT_SCALE = 0.75f
    const val MAX_FONT_SCALE = 2.0f
    const val FONT_STEP = 0.05f

    var enabled = true
        private set
    /** Starts folded: two lines, opened when more is wanted. */
    var collapsed = true
        private set
    var tab = IntelTab.FIGHT
        private set
    var x: Int? = null
        private set
    var y: Int? = null
        private set
    var width: Int? = null
        private set

    /** Tallest the panel may grow; null fits it to its contents. */
    var maxHeight: Int? = null
        private set
    var fontScale = 1.0f
        private set

    var calcOpen = false
        private set
    var calcX: Int? = null
        private set
    var calcY: Int? = null
        private set

    /** Blue and orange in place of green and red. */
    var colorblind = false
        private set

    /** Off is the simple mode, without the calculator. */
    var advanced = true
        private set

    var theme = Theme.NAVY
        private set
    /** The boxes stay where they are. */
    var locked = false
        private set
    var snap = true
        private set
    /** Boxes slide open instead of popping up. */
    var smooth = true
        private set

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val file: File by lazy {
        FabricLoader.getInstance().configDir.resolve("cobblemon_battle_panel-panel.json").toFile()
    }

    private data class Saved(
        val enabled: Boolean? = null,
        val collapsed: Boolean? = null,
        val tab: String? = null,
        val x: Int? = null,
        val y: Int? = null,
        val width: Int? = null,
        val maxHeight: Int? = null,
        val fontScale: Float? = null,
        val calcOpen: Boolean? = null,
        val calcX: Int? = null,
        val calcY: Int? = null,
        val advanced: Boolean? = null,
        val colorblind: Boolean? = null,
        val theme: String? = null,
        val locked: Boolean? = null,
        val snap: Boolean? = null,
        val smooth: Boolean? = null,
        /** Missing in files from before every box started closed. */
        val tidy: Boolean? = null
    )

    fun load() {
        try {
            setSnap(true)
            if (!file.exists()) return
            val saved = gson.fromJson(file.readText(), Saved::class.java) ?: return
            enabled = saved.enabled ?: true
            val tidy = saved.tidy ?: false
            collapsed = !tidy || saved.collapsed ?: true
            tab = IntelTab.entries.firstOrNull { it.name == saved.tab } ?: IntelTab.FIGHT
            moveTo(saved.x, saved.y)
            resize(saved.width, saved.maxHeight)
            setFontScale(saved.fontScale ?: 1.0f)
            calcOpen = tidy && saved.calcOpen ?: false
            moveCalcTo(saved.calcX, saved.calcY)
            advanced = saved.advanced ?: true
            setColorblind(saved.colorblind ?: false)
            setTheme(Theme.entries.firstOrNull { it.name == saved.theme } ?: Theme.NAVY)
            setLocked(saved.locked ?: false)
            setSnap(saved.snap ?: true)
            smooth = saved.smooth ?: true
            if (!tidy) save()
        } catch (e: Exception) {
            BattlePanelMod.LOGGER.warn("Couldn't read the panel settings, using defaults: ${e.message}")
        }
    }

    fun save() {
        try {
            file.parentFile?.mkdirs()
            file.writeText(gson.toJson(Saved(enabled, collapsed, tab.name, x, y, width, maxHeight, fontScale, calcOpen, calcX, calcY, advanced, colorblind, theme.name, locked, snap, smooth, tidy = true)))
        } catch (e: Exception) {
            BattlePanelMod.LOGGER.warn("Couldn't save the panel settings: ${e.message}")
        }
    }

    fun setEnabled(value: Boolean) { enabled = value }
    fun setCollapsed(value: Boolean) { collapsed = value }
    fun openTab(value: IntelTab) { tab = value }
    fun setCalcOpen(value: Boolean) { calcOpen = value }
    fun setAdvanced(value: Boolean) {
        advanced = value
        if (!value) calcOpen = false
    }
    fun setTheme(value: Theme) {
        theme = value
        IntelView.Colors.theme = value
    }
    fun setLocked(value: Boolean) {
        locked = value
        HudLayout.locked = value
    }
    fun setSnap(value: Boolean) {
        snap = value
        HudLayout.snap = value
    }
    fun setSmooth(value: Boolean) { smooth = value }
    fun setColorblind(value: Boolean) {
        colorblind = value
        IntelView.Colors.colorblind = value
    }

    fun moveCalcTo(newX: Int?, newY: Int?) {
        calcX = newX
        calcY = newY
    }

    fun moveTo(newX: Int?, newY: Int?) {
        x = newX
        y = newY
    }

    fun resize(newWidth: Int?, newMaxHeight: Int?) {
        width = newWidth?.coerceIn(MIN_WIDTH, MAX_WIDTH)
        maxHeight = newMaxHeight?.coerceAtLeast(MIN_HEIGHT)
    }

    fun setFontScale(value: Float) {
        fontScale = if (value.isFinite()) value.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE) else 1.0f
    }

    /** Back to the default place and size; the open tab, text size and on/off switch stay. */
    fun resetLayout() {
        moveTo(null, null)
        moveCalcTo(null, null)
        resize(null, null)
    }
}
