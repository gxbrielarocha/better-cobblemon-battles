package net.battlepanel.ui.intel

import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.client.CobblemonClient
import net.battlepanel.BattlePanelMod
import net.battlepanel.BattlePanelClient
import net.battlepanel.PanelConfig
import net.battlepanel.ServerLimits
import net.battlepanel.UIUtils
import net.battlepanel.calc.CalcComputationService
import net.battlepanel.calc.CalcRenderModel
import net.battlepanel.tracking.LiveNotes
import net.battlepanel.ui.shared.LayoutRect
import net.battlepanel.ui.shared.ResponsiveGeometry
import net.battlepanel.ui.shared.ScrollbarRenderer
import net.battlepanel.ui.shared.Slide
import net.battlepanel.ui.shared.WidgetInteractionHandler
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.util.InputUtil
import org.lwjgl.glfw.GLFW
import kotlin.math.roundToInt

/** The battle panel: window handling, input and scrolling. What's inside is drawn by [IntelView]. */
object IntelPanel {
    private const val PADDING = 4
    private const val GRIP = 3
    /** Space between this mod's boxes. */
    private const val GAP = 4

    private val interaction = WidgetInteractionHandler(UIUtils.ActivePanel.INTEL_PANEL)
    private var scrollbarTheme = IntelView.Colors.theme
    private var themedScrollbar = newScrollbar()
    private val scrollbar: ScrollbarRenderer get() {
        if (scrollbarTheme != IntelView.Colors.theme) {
            scrollbarTheme = IntelView.Colors.theme
            themedScrollbar = newScrollbar()
        }
        return themedScrollbar
    }

    private fun newScrollbar() = ScrollbarRenderer(
        trackWidth = 2,
        bgColor = IntelView.Colors.TRACK,
        thumbColor = IntelView.Colors.LINE,
        thumbHoverColor = IntelView.Colors.ACCENT
    )

    private const val MOVE_BUTTONS_WIDTH = 220
    private const val MOVE_BUTTONS_HEIGHT = 85
    private val slide = Slide()
    private var bounds = LayoutRect(0, 0, 0, 0)
    /** Where the panel is once it has finished opening or closing. */
    private var resting = LayoutRect(0, 0, 0, 0)
    private var headerBottom = 0
    private var viewport = LayoutRect(0, 0, 0, 0)
    private var contentHeight = 0
    private var scroll = 0
    private var fixedHits: List<IntelHit> = emptyList()
    private var contentHits: List<IntelHit> = emptyList()
    private var mouseWasDown = false
    private var keyWasDown = false
    private var foldKeyWasDown = false
    private var failed = false

    fun initialize() = IntelPanelState.load()

    /** One bad frame costs the rest of that battle, not the whole session. */
    fun retry() { failed = false }

    fun render(context: DrawContext) {
        val battle = CobblemonClient.battle
        if (battle == null) {
            release()
            return
        }
        val client = MinecraftClient.getInstance()
        pollKey(client)
        if (!IntelPanelState.enabled || failed) {
            release()
            return
        }
        try {
            val model = CalcComputationService.currentModel()
            if (model == null) {
                release()
                return
            }
            drawPanel(context, client, model, battle.minimised)
            handleMouse(client)
        } catch (e: Exception) {
            // A bad frame must never take the game down with it.
            failed = true
            UIUtils.disableScissor()
            release()
            BattlePanelMod.LOGGER.error("The battle panel hit an error and is off until the next battle", e)
        }
    }

    /** Whether the panel is currently drawn over this spot. */
    fun covers(x: Int, y: Int): Boolean = bounds.contains(x, y)
    fun area(): LayoutRect = bounds

    /** Where another box opens by default: under the panel, moved right if it would reach the move buttons. */
    fun spotNextTo(width: Int, height: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
        if (bounds.width == 0) return (screenWidth - width) / 2 to 20
        val below = resting.y + resting.height + GAP
        // Centred on the panel, which may have been resized.
        val x = (bounds.x + (bounds.width - width) / 2).coerceIn(0, (screenWidth - width).coerceAtLeast(0))
        return (if (below + height > screenHeight - MOVE_BUTTONS_HEIGHT) maxOf(x, MOVE_BUTTONS_WIDTH) else x) to below
    }

    private fun drawPanel(context: DrawContext, client: MinecraftClient, model: CalcRenderModel, minimised: Boolean) {
        val screenWidth = client.window.scaledWidth
        val screenHeight = client.window.scaledHeight
        val state = IntelPanelState
        val gui = client.window.scaleFactor.roundToInt().coerceAtLeast(1)
        val width = IntelScale(state.fontScale, gui).width(state.width ?: IntelPanelState.DEFAULT_WIDTH).coerceAtMost(screenWidth)
        val inner = width - PADDING * 2
        val (mouseX, mouseY) = mouse(client)
        val interactive = canUseMouse(client)
        val canvas = GameCanvas(context, client, minimised)
        val view = IntelView(
            canvas,
            IntelOptions(
                scale = state.fontScale,
                showHitCount = PanelConfig.showMultiHitCount,
                showCrit = PanelConfig.showCritDamage,
                mouseX = if (interactive) mouseX else Int.MIN_VALUE,
                mouseY = if (interactive) mouseY else Int.MIN_VALUE,
                field = LiveNotes.field(),
                calcOpen = state.calcOpen,
                advanced = state.advanced,
                locked = state.locked,
                calcAllowed = ServerLimits.rules.calculatorAllowed(model.fairPlay),
                gui = gui
            )
        )

        val available = IntelTab.available(model.fairPlay)
        val tab = state.tab.takeIf { it in available } ?: available.first()
        val hint = if (model.fairPlay) CalcComputationService.hoveredMove() else null
        val open = slide.step(!state.collapsed, System.nanoTime(), state.smooth)
        val moving = open > 0f && open < 1f
        // What was open stays drawn until it has closed.
        val folded = open == 0f
        val fixedPart: IntelView.(Int, Int, Boolean) -> Int = { x, y, short ->
            var top = header(model, x, y, width, state.collapsed)
            if (model.fairPlay) top = moveHint(hint, x + PADDING, top, inner)
            when {
                !short -> tabs(tab, x + PADDING, top, inner, available)
                model.fairPlay -> top
                else -> summary(model, x + PADDING, top, inner)
            }
        }
        val fixedHeight = view.measure { fixedPart(0, 0, folded) }
        contentHeight = if (folded) 0 else view.measure { content(tab, model, 0, 0, inner) }

        val tallest = minOf(state.maxHeight ?: (screenHeight * 0.72f).toInt(), screenHeight).coerceAtLeast(fixedHeight)
        val full = minOf(fixedHeight + contentHeight + 1, tallest)
        val short = if (moving || state.collapsed) view.measure { fixedPart(0, 0, true) } + 1 else full
        fun place(height: Int) = ResponsiveGeometry.reconcile(
            x = state.x,
            y = state.y,
            width = width,
            height = height,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            defaultWidth = width,
            defaultHeight = height,
            // Top centre, between the two health bars and just under the turn counter.
            defaultX = { w, vw -> (vw - w) / 2 },
            defaultY = { _, _ -> 20 }
        )
        resting = place(if (state.collapsed) short else full)
        bounds = if (moving) place((short + (full - short) * open).roundToInt()) else resting
        viewport = LayoutRect(bounds.x + PADDING, bounds.y + fixedHeight, inner, (bounds.height - fixedHeight - 1).coerceAtLeast(0))
        scroll = scroll.coerceIn(0, maxScroll())

        view.frame(bounds.x, bounds.y, bounds.width, bounds.height)
        if (moving) {
            context.draw()
            UIUtils.enableScissor(bounds.x, bounds.y, bounds.width, bounds.height)
        }
        view.fixedPart(bounds.x, bounds.y, folded)
        if (moving) {
            context.draw()
            UIUtils.disableScissor()
        }
        fixedHits = view.hits.toList()
        headerBottom = view.measure { header(model, bounds.x, bounds.y, width, state.collapsed) }

        view.hits.clear()
        if (viewport.height > 0) {
            // Text is batched, so flush around the clip or it lands outside it.
            context.draw()
            UIUtils.enableScissor(bounds.x, viewport.y, bounds.width, viewport.height)
            view.content(tab, model, viewport.x, viewport.y - scroll, inner)
            context.draw()
            UIUtils.disableScissor()
        }
        contentHits = view.hits.toList()
        if (contentHeight > viewport.height && !moving) {
            scrollbar.render(
                context, bounds.x + bounds.width - 3, viewport.y, viewport.height, contentHeight, viewport.height, scroll,
                interaction.isDraggingScrollbar || (interactive && scrollbar.isOverThumb(mouseX, mouseY))
            )
        }
        if (interactive && open == 1f) drawFoeCard(view, gui, model, mouseX, mouseY, screenWidth, screenHeight)
    }

    /** Details of the opposing Pokémon under the mouse, next to the panel. */
    private fun drawFoeCard(view: IntelView, gui: Int, model: CalcRenderModel, mouseX: Int, mouseY: Int, screenWidth: Int, screenHeight: Int) {
        if (!viewport.contains(mouseX, mouseY)) return
        val uuid = when (val action = contentHits.lastOrNull { it.area.contains(mouseX, mouseY) }?.action) {
            is IntelAction.ViewTheirs -> action.uuid
            is IntelAction.Inspect -> action.uuid
            else -> return
        }
        val foe = model.snapshot.findOpponent(uuid)?.let { LiveNotes.foe(it, it.uuid == model.snapshot.opponentActiveUuid) } ?: return
        val width = IntelScale(IntelPanelState.fontScale, gui).width(130)
        val height = view.measure { foeCard(foe, 0, 0, width) }
        val right = bounds.x + bounds.width + GAP
        val x = (if (right + width <= screenWidth) right else bounds.x - width - GAP).coerceAtLeast(1)
        val y = bounds.y.coerceAtMost(screenHeight - height - 1).coerceAtLeast(1)
        view.frame(x, y, width, height, solid = true)
        view.foeCard(foe, x, y, width)
    }

    private fun maxScroll() = (contentHeight - viewport.height).coerceAtLeast(0)

    // --------------------------------------------------------------------- input

    private fun canUseMouse(client: MinecraftClient) =
        UIUtils.mouseIsFree(client) && UIUtils.canInteract(UIUtils.ActivePanel.INTEL_PANEL)

    internal fun mouse(client: MinecraftClient): Pair<Int, Int> {
        val window = client.window
        if (window.width <= 0 || window.height <= 0) return Int.MIN_VALUE to Int.MIN_VALUE
        return (client.mouse.x * window.scaledWidth / window.width).toInt() to (client.mouse.y * window.scaledHeight / window.height).toInt()
    }

    private fun handleMouse(client: MinecraftClient) {
        val down = GLFW.glfwGetMouseButton(client.window.handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
        val (x, y) = mouse(client)
        val pressed = down && !mouseWasDown
        mouseWasDown = down
        if (!down || !canUseMouse(client)) {
            if (interaction.releaseAll()) IntelPanelState.save()
            return
        }
        when {
            interaction.isDragging -> interaction.updateDrag(x, y, client.window.scaledWidth, client.window.scaledHeight, bounds.width, bounds.height)
                ?.let { IntelPanelState.moveTo(it.first, it.second) }
            interaction.isResizing -> resize(x, y, client)
            interaction.isDraggingScrollbar ->
                scroll = scrollbar.dragToScrollOffset(y - interaction.scrollbarDragStartY, interaction.scrollbarDragStartOffset, contentHeight, viewport.height)
            pressed -> press(x, y)
        }
    }

    private fun press(x: Int, y: Int) {
        if (CalcBox.covers(x, y)) return
        val action = fixedHits.lastOrNull { it.area.contains(x, y) }?.action
            ?: contentHits.takeIf { viewport.contains(x, y) }?.lastOrNull { it.area.contains(x, y) }?.action
        if (action != null) {
            perform(action)
            return
        }
        val zone = UIUtils.getResizeZone(x, y, bounds.x, bounds.y, bounds.width, bounds.height, GRIP, !IntelPanelState.collapsed)
        when {
            zone in RESIZABLE -> interaction.startResize(x, y, zone, bounds.x, bounds.y, bounds.width, bounds.height)
            contentHeight > viewport.height && scrollbar.isOverTrack(x, y) -> interaction.startScrollbarDrag(y, scroll)
            bounds.contains(x, y) && y < headerBottom -> interaction.startDrag(x, y, bounds.x, bounds.y)
        }
    }

    private val RESIZABLE = setOf(UIUtils.ResizeZone.RIGHT, UIUtils.ResizeZone.BOTTOM, UIUtils.ResizeZone.BOTTOM_RIGHT)

    private fun resize(x: Int, y: Int, client: MinecraftClient) {
        val zone = interaction.resizeZone
        val scale = IntelScale(IntelPanelState.fontScale, client.window.scaleFactor.roundToInt().coerceAtLeast(1)).layout
        val width = if (zone == UIUtils.ResizeZone.BOTTOM) IntelPanelState.width else ((x - bounds.x) / scale).roundToInt()
        val height = if (zone == UIUtils.ResizeZone.RIGHT) IntelPanelState.maxHeight else (y - bounds.y).coerceAtMost(client.window.scaledHeight)
        // Pin the corner that isn't moving, so a default-placed panel doesn't slide away.
        IntelPanelState.moveTo(bounds.x, bounds.y)
        IntelPanelState.resize(width, height)
    }

    private fun perform(action: IntelAction) {
        when (action) {
            IntelAction.ToggleCollapsed -> {
                IntelPanelState.setCollapsed(!IntelPanelState.collapsed)
                // Opened again, it should start from the real matchup.
                if (IntelPanelState.collapsed) CalcComputationService.backToField()
            }
            is IntelAction.OpenTab -> IntelPanelState.openTab(action.tab)
            is IntelAction.Step -> CalcComputationService.step(action.row, action.direction)
            is IntelAction.Clear -> CalcComputationService.clearChoice(action.row)
            is IntelAction.ViewYours -> CalcComputationService.selectPlayerPreview(action.uuid)
            is IntelAction.ViewTheirs -> CalcComputationService.selectOpponentPreview(action.uuid)
            IntelAction.BackToField -> CalcComputationService.backToField()
            IntelAction.ToggleCalc -> {
                IntelPanelState.setCalcOpen(!IntelPanelState.calcOpen)
                // Folded, there is room for the calculator above the move buttons.
                if (IntelPanelState.calcOpen && !IntelPanelState.collapsed) perform(IntelAction.ToggleCollapsed)
            }
            is IntelAction.SetAdvanced -> IntelPanelState.setAdvanced(action.on)
            IntelAction.ToggleLock -> IntelPanelState.setLocked(!IntelPanelState.locked)
            else -> Unit
        }
        if (action == IntelAction.ToggleCalc || action == IntelAction.ToggleLock || action is IntelAction.SetAdvanced) IntelPanelState.save()
        if (action == IntelAction.ToggleCollapsed || action is IntelAction.OpenTab) {
            scroll = 0
            IntelPanelState.save()
        }
    }

    /** Called with raw window coordinates; true when the panel used the scroll. */
    fun onScroll(rawX: Double, rawY: Double, amount: Double): Boolean {
        val client = MinecraftClient.getInstance()
        if (!IntelPanelState.enabled || CobblemonClient.battle == null || !UIUtils.mouseIsFree(client)) return false
        val window = client.window
        val x = (rawX * window.scaledWidth / window.width).toInt()
        val y = (rawY * window.scaledHeight / window.height).toInt()
        if (CalcBox.onScroll(x, y, amount)) return true
        if (!bounds.contains(x, y)) return false
        val ctrl = GLFW.glfwGetKey(window.handle, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS ||
            GLFW.glfwGetKey(window.handle, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS
        if (ctrl) {
            IntelPanelState.setFontScale(IntelPanelState.fontScale + if (amount > 0) IntelPanelState.FONT_STEP else -IntelPanelState.FONT_STEP)
            IntelPanelState.save()
        } else {
            scroll = (scroll - (amount * 12).roundToInt()).coerceIn(0, maxScroll())
        }
        return true
    }

    /** True when a click here belongs to one of this mod's boxes, so nothing underneath should get it too. */
    fun ownsClick(rawX: Double, rawY: Double): Boolean {
        val client = MinecraftClient.getInstance()
        val window = client.window
        if (client.currentScreen == null || !UIUtils.mouseIsFree(client) || window.width <= 0 || window.height <= 0) return false
        val x = (rawX * window.scaledWidth / window.width).toInt()
        val y = (rawY * window.scaledHeight / window.height).toInt()
        return covers(x, y) || CalcBox.covers(x, y) || RecapBox.covers(x, y)
    }

    private fun pollKey(client: MinecraftClient) {
        val key = InputUtil.fromTranslationKey(BattlePanelClient.toggleIntelKey.boundKeyTranslationKey)
        val down = UIUtils.isKeyOrButtonPressed(client.window.handle, key)
        if (down && !keyWasDown) {
            IntelPanelState.setEnabled(!IntelPanelState.enabled)
            IntelPanelState.save()
        }
        keyWasDown = down

        // The field box uses the same key when a player has turned it on.
        val foldKey = InputUtil.fromTranslationKey(BattlePanelClient.togglePanelKey.boundKeyTranslationKey)
        val foldDown = UIUtils.isKeyOrButtonPressed(client.window.handle, foldKey)
        if (foldDown && !foldKeyWasDown && IntelPanelState.enabled && !PanelConfig.enableBattleInfoPanel) perform(IntelAction.ToggleCollapsed)
        foldKeyWasDown = foldDown
    }

    fun hide() = release()

    private fun release() {
        interaction.releaseAll()
        mouseWasDown = false
        bounds = LayoutRect(0, 0, 0, 0)
        fixedHits = emptyList()
        contentHits = emptyList()
    }

    internal class GameCanvas(
        private val context: DrawContext,
        private val client: MinecraftClient,
        private val minimised: Boolean
    ) : IntelCanvas {
        override fun fill(x: Int, y: Int, width: Int, height: Int, color: Int) =
            context.fill(x, y, x + width, y + height, UIUtils.applyMinimisedOpacity(color, minimised))

        override fun text(text: String, x: Int, y: Int, color: Int, scale: Float, shadow: Boolean) =
            UIUtils.drawText(context, text, x.toFloat(), y.toFloat(), UIUtils.applyMinimisedOpacity(color, minimised), scale, shadow)

        override fun textWidth(text: String): Int = client.textRenderer.getWidth(text)

        override fun typeColor(typeName: String): Int =
            ElementalTypes.get(typeName.lowercase())?.let(UIUtils::getTypeColor) ?: IntelView.Colors.NEUTRAL
    }
}
