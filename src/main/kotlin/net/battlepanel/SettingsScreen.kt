package net.battlepanel

import me.shedaniel.clothconfig2.api.ConfigBuilder
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text
import net.battlepanel.ui.intel.IntelPanelState
import net.battlepanel.ui.intel.Theme

/** The settings page. Needs Cloth Config, but not Mod Menu. */
object SettingsScreen {
    fun create(parent: Screen?): Screen {
        var resetHudLayoutRequested = false

        val builder = ConfigBuilder.create()
            .setParentScreen(parent)
            .setTitle(Text.translatable("cobblemon_battle_panel.config.title"))
            .setSavingRunnable {
                if (resetHudLayoutRequested) {
                    PanelConfig.resetHudLayout()
                    IntelPanelState.resetLayout()
                }
                PanelConfig.save()
                IntelPanelState.save()
            }

        val general = builder.getOrCreateCategory(Text.translatable("cobblemon_battle_panel.config.category.features"))
        val entryBuilder = builder.entryBuilder()

        // The theme comes first, with a sample that follows what is picked.
        val theme = entryBuilder.startEnumSelector(Text.translatable("cobblemon_battle_panel.config.theme"), Theme::class.java, IntelPanelState.theme)
            .setDefaultValue(Theme.NAVY)
            .setEnumNameProvider { value -> Text.translatable("cobblemon_battle_panel.config.theme.${value.name.lowercase()}") }
            .setTooltip(Text.translatable("cobblemon_battle_panel.config.theme.tooltip"))
            .setSaveConsumer { value -> IntelPanelState.setTheme(value) }
            .build()

        val colorblind = entryBuilder.startBooleanToggle(
            Text.translatable("cobblemon_battle_panel.config.colorblind"),
            IntelPanelState.colorblind
        )
            .setDefaultValue(false)
            .setTooltip(Text.translatable("cobblemon_battle_panel.config.colorblind.tooltip"))
            .setSaveConsumer { value -> IntelPanelState.setColorblind(value) }
            .build()

        general.addEntry(theme)
        general.addEntry(ThemePreview({ theme.value }, { colorblind.value }))
        general.addEntry(colorblind)

        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showFieldIcons"),
                PanelConfig.showFieldIcons
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showFieldIcons.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowFieldIcons(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showBoosts"),
                PanelConfig.showBoosts
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showBoosts.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowBoosts(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startBooleanToggle(Text.translatable("cobblemon_battle_panel.config.locked"), IntelPanelState.locked)
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.locked.tooltip"))
                .setSaveConsumer { value -> IntelPanelState.setLocked(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startBooleanToggle(Text.translatable("cobblemon_battle_panel.config.snap"), IntelPanelState.snap)
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.snap.tooltip"))
                .setSaveConsumer { value -> IntelPanelState.setSnap(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startBooleanToggle(Text.translatable("cobblemon_battle_panel.config.smooth"), IntelPanelState.smooth)
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.smooth.tooltip"))
                .setSaveConsumer { value -> IntelPanelState.setSmooth(value) }
                .build()
        )

        // Team Indicators toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.enableTeamIndicators"),
                PanelConfig.enableTeamIndicators
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.enableTeamIndicators.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setEnableTeamIndicators(value) }
                .build()
        )

        // Team Indicator Repositioning toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.teamIndicatorRepositioning"),
                PanelConfig.teamIndicatorRepositioningEnabled
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.teamIndicatorRepositioning.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setTeamIndicatorRepositioningEnabled(value) }
                .build()
        )

        // Battle Info Panel toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.enableBattleInfoPanel"),
                PanelConfig.enableBattleInfoPanel
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.enableBattleInfoPanel.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setEnableBattleInfoPanel(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startFloatField(
                Text.translatable("cobblemon_battle_panel.config.battleInfoFontScale"),
                PanelConfig.fontScale
            )
                .setDefaultValue(1.0f)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.battleInfoFontScale.tooltip"))
                .setMin(PanelConfig.MIN_FONT_SCALE)
                .setMax(PanelConfig.MAX_FONT_SCALE)
                .setSaveConsumer { value -> PanelConfig.setFontScale(value) }
                .build()
        )

        // Damage Calc panel toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.enableDamageCalc"),
                IntelPanelState.enabled
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.enableDamageCalc.tooltip"))
                .setSaveConsumer { value -> IntelPanelState.setEnabled(value) }
                .build()
        )

        general.addEntry(
            entryBuilder.startFloatField(
                Text.translatable("cobblemon_battle_panel.config.damageCalcFontScale"),
                IntelPanelState.fontScale
            )
                .setDefaultValue(1.0f)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.damageCalcFontScale.tooltip"))
                .setMin(IntelPanelState.MIN_FONT_SCALE)
                .setMax(IntelPanelState.MAX_FONT_SCALE)
                .setSaveConsumer { value -> IntelPanelState.setFontScale(value) }
                .build()
        )

        // Battle Log toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.enableBattleLog"),
                PanelConfig.enableBattleLog
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.enableBattleLog.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setEnableBattleLog(value) }
                .build()
        )

        // Move Tooltips toggle
        general.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.enableMoveTooltips"),
                PanelConfig.enableMoveTooltips
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.enableMoveTooltips.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setEnableMoveTooltips(value) }
                .build()
        )

        // Tooltip Display Options category
        val tooltipOptions = builder.getOrCreateCategory(Text.translatable("cobblemon_battle_panel.config.category.tooltipOptions"))

        // Show Tera Type toggle
        tooltipOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showTeraType"),
                PanelConfig.showTeraType
            )
                // Disabled by default due to noisiness
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showTeraType.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowTeraType(value) }
                .build()
        )

        // Show Stat Ranges toggle
        tooltipOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showStatRanges"),
                PanelConfig.showStatRanges
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showStatRanges.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowStatRanges(value) }
                .build()
        )

        // Show Base Crit Rate toggle
        tooltipOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showBaseCritRate"),
                PanelConfig.showBaseCritRate
            )
                // Disabled by default due to noisiness
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showBaseCritRate.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowBaseCritRate(value) }
                .build()
        )

        // Damage calc options category
        val calcOptions = builder.getOrCreateCategory(Text.translatable("cobblemon_battle_panel.config.category.calcOptions"))

        calcOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showMultiHitCount"),
                PanelConfig.showMultiHitCount
            )
                .setDefaultValue(true)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showMultiHitCount.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowMultiHitCount(value) }
                .build()
        )

        calcOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.showCritDamage"),
                PanelConfig.showCritDamage
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.showCritDamage.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setShowCritDamage(value) }
                .build()
        )

        calcOptions.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.debugDumpEnabled"),
                PanelConfig.debugDumpEnabled
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.debugDumpEnabled.tooltip"))
                .setSaveConsumer { value -> PanelConfig.setDebugDumpEnabled(value) }
                .build()
        )

        // Layout category
        val layoutCategory = builder.getOrCreateCategory(Text.translatable("cobblemon_battle_panel.config.category.layout"))

        layoutCategory.addEntry(
            entryBuilder.startBooleanToggle(
                Text.translatable("cobblemon_battle_panel.config.resetHudLayout"),
                false
            )
                .setDefaultValue(false)
                .setTooltip(Text.translatable("cobblemon_battle_panel.config.resetHudLayout.tooltip"))
                .setSaveConsumer { value -> resetHudLayoutRequested = value }
                .build()
        )

        return builder.build()
    }
}
