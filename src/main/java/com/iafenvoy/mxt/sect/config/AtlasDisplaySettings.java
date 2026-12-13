package com.iafenvoy.mxt.sect.config;

import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.Locale;

public final class AtlasDisplaySettings {
    public static final double MAX_ZOOM = 32;
    public static final ModConfigSpec SPEC;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("atlas_display");
        for (Element element : Element.values())
            element.zoom = builder.defineEnum(element.name().toLowerCase(Locale.ROOT), element.defaultZoom());
        builder.pop();
        SPEC = builder.build();
    }

    public enum Element {
        SMALL_SECTS("sect.1", Zoom.STEP_2), MEDIUM_SECTS("sect.2", Zoom.STEP_1),
        LARGE_SECTS("sect.3", Zoom.STEP_1), ENORMOUS_SECTS("sect.4", Zoom.ALWAYS),
        SECT_NAMES("sect_names", Zoom.STEP_3), DOMAIN_NAMES("domain_names", Zoom.ALWAYS),
        COUNTIES("settings.surveyed_counties", Zoom.ALWAYS), PREDICTED_COUNTIES("settings.predicted_counties", Zoom.STEP_2),
        ROADS("roads", Zoom.STEP_2), PREDICTED_ROADS("settings.predicted_roads", Zoom.STEP_4),
        COUNTY_NAMES("settings.county_names", Zoom.STEP_2), PINS("pin", Zoom.ALWAYS), VILLAGES("village", Zoom.STEP_2),
        VILLAGE_NAMES("settings.village_names", Zoom.STEP_3);
        private final String label;
        private final Zoom defaultZoom;
        private ModConfigSpec.EnumValue<Zoom> zoom;

        Element(String label, Zoom defaultZoom) {
            this.label = "atlas.sect." + label;
            this.defaultZoom = defaultZoom;
        }

        public String label() {
            return this.label;
        }

        public Zoom defaultZoom() {
            return this.defaultZoom;
        }

        public Zoom zoom() {
            return this.zoom.get();
        }

        public void setZoom(Zoom level) {
            this.zoom.set(level);
        }

        public static Element sect(int tier) {
            return switch (tier) {
                case 1 -> SMALL_SECTS;
                case 2 -> MEDIUM_SECTS;
                case 3 -> LARGE_SECTS;
                case 4 -> ENORMOUS_SECTS;
                default -> throw new IllegalArgumentException("Invalid sect tier " + tier);
            };
        }
    }

    public enum Zoom {
        ALWAYS(Component.translatable("atlas.sect.settings.always")),
        OVERVIEW(Component.translatable("atlas.sect.fit")),
        STEP_1(Component.literal("1.5×")),
        STEP_2(Component.literal("2.25×")),
        STEP_3(Component.literal("3.38×")),
        STEP_4(Component.literal("5.06×")),
        STEP_5(Component.literal("7.59×")),
        STEP_6(Component.literal("11.39×")),
        MAXIMUM(Component.translatable("atlas.sect.settings.maximum"));
        private final Component label;

        Zoom(Component label) {
            this.label = label;
        }

        public Component getLabel() {
            return this.label;
        }

        public boolean shows(double zoom, double fittedZoom) {
            return switch (this) {
                case ALWAYS -> true;
                case MAXIMUM -> zoom >= MAX_ZOOM;
                default -> Math.nextUp(zoom) >= fittedZoom * Math.pow(1.5, this.ordinal() - OVERVIEW.ordinal());
            };
        }
    }
}
