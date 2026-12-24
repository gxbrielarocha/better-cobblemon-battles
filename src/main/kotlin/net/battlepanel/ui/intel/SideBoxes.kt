package net.battlepanel.ui.intel

import com.cobblemon.mod.common.client.CobblemonClient
import net.battlepanel.BattlePanelMod
import net.battlepanel.ServerLimits
import net.battlepanel.UIUtils
import net.battlepanel.calc.CalcComputationService
import net.battlepanel.calc.CalcField
import net.battlepanel.calc.CalcKey
import net.battlepanel.calc.ManualCalc
import net.battlepanel.tracking.BattleRecap
import net.battlepanel.ui.shared.LayoutRect
import net.battlepanel.ui.shared.ResponsiveGeometry
import net.battlepanel.ui.shared.Slide
import net.battlepanel.ui.shared.WidgetInteractionHandler
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import org.lwjgl.glfw.GLFW
import kotlin.math.roundToInt

/** A small box that fits its contents and can be clicked. */
abstract class SideBox(private val what: String) {
    protected var bounds = LayoutRect(0, 0, 0, 0)
    protected var hits: List<IntelHit> = emptyList()
    private var mouseWasDown = false
    private var failed = false
    private var openedAt = 0L

    fun covers(x: Int, y: Int): Boolean = bounds.contains(x, y)
    fun area(): LayoutRect = bounds
    fun retry() { failed = false }

    fun render(context: DrawContext) {
        if (failed) return
        try {
            if (!draw(context, MinecraftClient.getInstance())) hide()
        } catch (e: Exception) {
            failed = true
            hide()
            BattlePanelMod.LOGGER.error("The $what hit an error and is off until the next battle", e)
        }
    }

    /** Returns false when there is nothing to show. */
    protected abstract fun draw(context: DrawContext, client: MinecraftClient): Boolean
    protected abstract fun perform(action: IntelAction)
    protected open fun dragStart(x: Int, y: Int) = Unit
    protected open fun held(client: MinecraftClient, x: Int, y: Int) = Unit
    protected open fun released() = Unit

    protected fun gui(client: MinecraftClient): Int = client.window.scaleFactor.roundToInt().coerceAtLeast(1)

    fun hide() {
        if (bounds.width != 0) released()
        bounds = LayoutRect(0, 0, 0, 0)
        hits = emptyList()
    }

    protected fun paint(
        context: DrawContext, client: MinecraftClient, minimised: Boolean, width: Int, place: (Int) -> LayoutRect, contents: IntelView.(Int, Int) -> Int
    ) {
        val (mouseX, mouseY) = IntelPanel.mouse(client)
        val free = UIUtils.mouseIsFree(client)
        val canvas = IntelPanel.GameCanvas(context, client, minimised)
        val view = IntelView(
            canvas,
            IntelOptions(scale = IntelPanelState.fontScale, gui = gui(client), mouseX = if (free) mouseX else Int.MIN_VALUE, mouseY = if (free) mouseY else Int.MIN_VALUE)
        )
        if (bounds.width == 0) openedAt = System.nanoTime()
        val open = if (IntelPanelState.smooth) Slide.opening(System.nanoTime() - openedAt) else 1f
        bounds = place(view.measure { contents(0, 0) } + 1).let { if (open < 1f) it.copy(height = (it.height * open).roundToInt().coerceAtLeast(1)) else it }
        view.frame(bounds.x, bounds.y, width, bounds.height, solid = true)
        if (open < 1f) {
            context.draw()
            UIUtils.enableScissor(bounds.x, bounds.y, bounds.width, bounds.height)
        }
        view.contents(bounds.x, bounds.y)
        if (open < 1f) {
            context.draw()
            UIUtils.disableScissor()
        }
        hits = view.hits.toList()
    }

    protected fun handleMouse(client: MinecraftClient) {
        val down = GLFW.glfwGetMouseButton(client.window.handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
        val pressed = down && !mouseWasDown
        mouseWasDown = down
        if (!down || !UIUtils.mouseIsFree(client)) return released()
        val (x, y) = IntelPanel.mouse(client)
        if (pressed) press(x, y) else held(client, x, y)
    }

    private fun press(x: Int, y: Int) {
        if (!bounds.contains(x, y) || UIUtils.activePanel != UIUtils.ActivePanel.NONE) return
        val action = hits.lastOrNull { it.area.contains(x, y) }?.action
        if (action != null && action !is IntelAction.CalcHover) perform(action) else dragStart(x, y)
    }
}

/** The calculator the player fills in. Opened with the CALC button on the main panel. */
object CalcBox : SideBox("calculator") {
    private val calc = ManualCalc()
    private val interaction = WidgetInteractionHandler(UIUtils.ActivePanel.CALC_BOX)

    override fun draw(context: DrawContext, client: MinecraftClient): Boolean {
        val battle = CobblemonClient.battle ?: return false
        if (!IntelPanelState.enabled || !IntelPanelState.calcOpen || !IntelPanelState.advanced) return false
        val model = CalcComputationService.currentModel() ?: return false
        if (!ServerLimits.rules.calculatorAllowed(model.fairPlay)) return false
        val snapshot = model.snapshot
        val sheet = calc.sheet(snapshot)
        val screenWidth = client.window.scaledWidth
        val width = IntelScale(IntelPanelState.fontScale, gui(client)).width(IntelPanelState.DEFAULT_WIDTH).coerceAtMost(screenWidth)
        paint(context, client, battle.minimised, width, { height ->
            val spot = IntelPanel.spotNextTo(width, height, screenWidth, client.window.scaledHeight)
            ResponsiveGeometry.reconcile(
                x = IntelPanelState.calcX, y = IntelPanelState.calcY, width = width, height = height,
                viewportWidth = screenWidth, viewportHeight = client.window.scaledHeight, defaultWidth = width, defaultHeight = height,
                defaultX = { _, _ -> spot.first }, defaultY = { _, _ -> spot.second }
            )
        }) { x, y -> calculator(sheet, x, y, width) }
        handleMouse(client)
        return true
    }

    override fun perform(action: IntelAction) {
        when (action) {
            IntelAction.ToggleCalc -> {
                IntelPanelState.setCalcOpen(false)
                IntelPanelState.save()
            }
            IntelAction.CalcSwap -> calc.swap()
            IntelAction.CalcReset -> CalcComputationService.currentModel()?.snapshot?.let(calc::reset)
            is IntelAction.CalcStep -> step(action.key, action.by)
            else -> Unit
        }
    }

    private fun step(key: CalcKey, by: Int) {
        CalcComputationService.currentModel()?.snapshot?.let { calc.step(key, by, it) }
    }

    override fun dragStart(x: Int, y: Int) = interaction.startDrag(x, y, bounds.x, bounds.y)

    override fun held(client: MinecraftClient, x: Int, y: Int) {
        interaction.updateDrag(x, y, client.window.scaledWidth, client.window.scaledHeight, bounds.width, bounds.height)
            ?.let { IntelPanelState.moveCalcTo(it.first, it.second) }
    }

    override fun released() {
        if (interaction.releaseAll()) IntelPanelState.save()
    }

    /** Scrolling over a line changes it; true when the box used the scroll. */
    fun onScroll(x: Int, y: Int, amount: Double): Boolean {
        if (!covers(x, y)) return false
        val key = hits.firstOrNull { it.action is IntelAction.CalcHover && it.area.contains(x, y) }?.action as? IntelAction.CalcHover
        if (key != null && amount != 0.0) step(key.key, (if (amount > 0) 1 else -1) * (if (key.key.field == CalcField.EV) 4 else 1))
        return true
    }
}

/** One line for a moment after a battle against another player; the whole recap in [RecapScreen]. */
object RecapBox : SideBox("battle recap") {
    override fun draw(context: DrawContext, client: MinecraftClient): Boolean {
        val open = client.currentScreen is RecapScreen
        val summary = (if (open) BattleRecap.last else BattleRecap.current()) ?: return false
        if (!open && !IntelPanelState.enabled) return false
        val screenWidth = client.window.scaledWidth
        val width = IntelScale(IntelPanelState.fontScale, gui(client)).width(200).coerceAtMost(screenWidth)
        paint(context, client, false, width, { height -> LayoutRect((screenWidth - width) / 2, minOf(24, (client.window.scaledHeight - height) / 2).coerceAtLeast(2), width, height) }) { x, y ->
            if (open) recap(summary, x, y, width) else recapLine(summary, x, y, width)
        }
        handleMouse(client)
        return true
    }

    override fun perform(action: IntelAction) {
        if (action != IntelAction.DismissRecap) return
        val client = MinecraftClient.getInstance()
        if (client.currentScreen is RecapScreen) client.setScreen(null) else BattleRecap.dismiss()
    }
}
