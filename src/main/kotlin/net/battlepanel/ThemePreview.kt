package net.battlepanel

import net.battlepanel.ui.intel.IntelOptions
import net.battlepanel.ui.intel.IntelPanel
import net.battlepanel.ui.intel.IntelPanelState
import net.battlepanel.ui.intel.IntelScale
import net.battlepanel.ui.intel.IntelView
import net.battlepanel.ui.intel.Theme
import net.battlepanel.ui.intel.themeSample
import me.shedaniel.clothconfig2.gui.entries.TooltipListEntry
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.Element
import net.minecraft.client.gui.Selectable
import net.minecraft.text.Text
import java.util.Optional
import kotlin.math.roundToInt

/** Shows the theme that is picked on the settings page right now, before it is saved. */
@Suppress("DEPRECATION")
class ThemePreview(private val theme: () -> Theme, private val colorblind: () -> Boolean) : TooltipListEntry<Any>(Text.empty(), null) {
    private val gui get() = MinecraftClient.getInstance().window.scaleFactor.roundToInt().coerceAtLeast(1)
    private val width get() = IntelScale(1f, gui).width(IntelPanelState.DEFAULT_WIDTH)

    /** Draws with the picked colours, then puts the real ones back. */
    private fun <T> dressed(block: () -> T): T {
        val colors = IntelView.Colors
        val before = colors.theme to colors.colorblind
        colors.theme = theme()
        colors.colorblind = colorblind()
        try {
            return block()
        } finally {
            colors.theme = before.first
            colors.colorblind = before.second
        }
    }

    override fun render(context: DrawContext, index: Int, y: Int, x: Int, entryWidth: Int, entryHeight: Int, mouseX: Int, mouseY: Int, isHovered: Boolean, delta: Float) = dressed {
        val view = IntelView(IntelPanel.GameCanvas(context, MinecraftClient.getInstance(), false), IntelOptions(gui = gui))
        val name = Text.translatable("cobblemon_battle_panel.config.theme.${theme().name.lowercase()}").string
        val left = x + (entryWidth - width) / 2
        val height = view.measure { themeSample(name, 0, 0, width) }
        view.frame(left, y + 2, width, height, solid = true)
        view.themeSample(name, left, y + 2, width)
        context.draw()
    }

    override fun getItemHeight(): Int {
        val view = IntelView(Ruler, IntelOptions(gui = gui))
        return view.measure { themeSample("", 0, 0, width) } + 8
    }

    private object Ruler : net.battlepanel.ui.intel.IntelCanvas {
        override fun fill(x: Int, y: Int, width: Int, height: Int, color: Int) = Unit
        override fun text(text: String, x: Int, y: Int, color: Int, scale: Float, shadow: Boolean) = Unit
        override fun textWidth(text: String): Int = MinecraftClient.getInstance().textRenderer.getWidth(text)
        override fun typeColor(typeName: String): Int = 0
    }

    override fun getValue(): Any = Unit
    override fun getDefaultValue(): Optional<Any> = Optional.empty()
    override fun isEdited(): Boolean = false
    override fun children(): List<Element> = emptyList()
    override fun narratables(): List<Selectable> = emptyList()
}
