package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.Element;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.Zoom;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.EnumMap;
import java.util.Map;

final class AtlasSettingsScreen extends OptionsSubScreen {
    private static final Zoom[] ZOOM_LEVELS = Zoom.values();
    private static final OptionInstance.IntRange LEVEL_RANGE = new OptionInstance.IntRange(0, ZOOM_LEVELS.length - 1, false);
    private final ContinentMapScreen map;
    private final Map<Element, OptionInstance<Integer>> controls = new EnumMap<>(Element.class);
    private boolean returning;

    AtlasSettingsScreen(ContinentMapScreen map, Options options) {
        super(map, options, Component.translatable("atlas.sect.settings.title"));
        this.map = map;
    }

    ContinentMapScreen map() {
        return this.map;
    }

    @Override
    protected void addOptions() {
        if (this.list == null) return;
        this.controls.clear();
        for (Element element : Element.values()) {
            OptionInstance<Integer> option = new OptionInstance<>(element.label(),
                    OptionInstance.noTooltip(),
                    (name, level) -> CommonComponents.optionNameValue(name, label(ZOOM_LEVELS[level])),
                    LEVEL_RANGE, element.zoom().ordinal(), _ -> {
            });
            this.controls.put(element, option);
        }
        this.list.addHeader(Component.translatable("atlas.sect.settings.zoom_hint"));
        this.list.addSmall(this.controls.values().toArray(OptionInstance<?>[]::new));
    }

    private static Component label(Zoom zoom) {
        return switch (zoom) {
            case ALWAYS -> Component.translatable("atlas.sect.settings.always");
            case OVERVIEW -> Component.translatable("atlas.sect.fit");
            case MAXIMUM -> Component.translatable("atlas.sect.settings.maximum");
            case STEP_1 -> Component.literal("1.5×");
            case STEP_2 -> Component.literal("2.25×");
            case STEP_3 -> Component.literal("3.38×");
            case STEP_4 -> Component.literal("5.06×");
            case STEP_5 -> Component.literal("7.59×");
            case STEP_6 -> Component.literal("11.39×");
        };
    }

    @Override
    protected void addFooter() {
        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(Component.translatable("atlas.sect.settings.reset"),
                button -> this.controls.forEach((element, option) -> {
                    option.set(element.defaultZoom().ordinal());
                    this.resetOption(option);
                })).width(96).build());
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(96).build());
    }

    @Override
    public void onClose() {
        if (this.list != null) this.list.applyUnsavedChanges();
        boolean changed = false;
        for (Map.Entry<Element, OptionInstance<Integer>> entry : this.controls.entrySet()) {
            Zoom value = ZOOM_LEVELS[entry.getValue().get()];
            if (entry.getKey().zoom() == value) continue;
            entry.getKey().setZoom(value);
            changed = true;
        }
        if (changed) AtlasDisplaySettings.SPEC.save();
        this.returning = true;
        this.map.returnFromSettings();
        this.minecraft.setScreen(this.map);
    }

    @Override
    public void removed() {
        if (!this.returning) this.map.closeAtlas();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
