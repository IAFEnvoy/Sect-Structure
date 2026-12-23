package com.iafenvoy.mxt.sect.screen.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.MapColor;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.NonNull;

import java.util.*;

public final class SectMapScreen extends Screen {
    private static final Identifier PAPER = Sect.id("textures/gui/atlas_paper.png");
    private static final Identifier MAP = Sect.id("dynamic/sect_map");
    private static final int INK = 0xff493b2b, BORDER = 0xff766c58, PLAYER = 0xff177b70;
    private static final int ARENA = 0xffd68b28, PLAZA = 0xff98aaba;
    private static final int MAIN = 0xff4f3c30, PATH = 0xff796953, TIMBER = 0xff92462f, CONTOUR = 0xffa79376;
    private static final List<LegendEntry> LEGEND = List.of(
            new LegendEntry("atlas.sect.player", PLAYER, 0),
            new LegendEntry("sect_map.sect.marker.arena", ARENA, 0),
            new LegendEntry("sect_map.sect.legend.plaza", PLAZA, 0),
            new LegendEntry("sect_map.sect.legend.buildings", 0xff596a69, 0),
            new LegendEntry("sect_map.sect.marker.landmark", 0xff8e5041, 0),
            new LegendEntry("atlas.sect.roads", MAIN, 3),
            new LegendEntry("sect_map.sect.legend.path", PATH, 1),
            new LegendEntry("sect_map.sect.legend.bridge", TIMBER, 2),
            new LegendEntry("sect_map.sect.legend.contour", CONTOUR, 1));

    private record LegendEntry(String key, int color, int thickness) {
    }

    private static final Object2IntMap<MapColor> COLOR_OVERRIDE = Util.make(new Object2IntOpenHashMap<>(), map -> {
        map.put(MapColor.TERRACOTTA_GREEN, 0xa1a47c);
        map.put(MapColor.TERRACOTTA_LIGHT_GREEN, 0xbaae97);
        map.put(MapColor.TERRACOTTA_LIGHT_GRAY, 0xbaae97);
        map.put(MapColor.TERRACOTTA_WHITE, 0xd6c9b3);
        map.put(MapColor.SNOW, 0xe7e4d8);
        map.put(MapColor.COLOR_ORANGE, ARENA);
        map.put(MapColor.CLAY, PLAZA);
        map.put(MapColor.WATER, 0x809f9e);
        map.put(MapColor.TERRACOTTA_CYAN, 0x596a69);
        map.put(MapColor.TERRACOTTA_RED, 0x8e5041);
    });
    private final SectMapChart chart;
    private final List<SectMapMarker> markers;
    private final SectMapRoads.Layers roads;
    private final List<SectMapContours.Line> contours;
    private final double overviewZoom;
    private final EnumMap<Kind, ItemStack> icons = new EnumMap<>(Kind.class);
    private final Map<ResourceKey<SectPeak>, ItemStack> peakIcons = new HashMap<>();
    private double u = .5, v = .5, zoom;
    private int left, top, side, legendWidth;
    private boolean uploaded, dragging;

    public SectMapScreen(SectMapChart chart, Optional<LocalizedName> name) {
        super(name.<Component>map(n -> Component.translatable("sect_map.sect.named", n.displayName())).orElseGet(() -> Component.translatable("item.sect.sect_map")));
        this.chart = chart;
        // Previously drawn charts can still contain generic landmarks.
        this.markers = chart.markers().stream().filter(marker -> marker.kind() != Kind.LANDMARK).toList();
        this.roads = SectMapRoads.trace(chart);
        this.contours = SectMapContours.trace(chart.elevations());
        int radius = this.overviewRadius();
        this.overviewZoom = radius == 0 ? 1 : Math.clamp(54.0 / radius, 1, 2);
        this.zoom = this.overviewZoom;
        for (SectMapMarker marker : this.markers)
            this.icons.computeIfAbsent(marker.kind(), kind -> new ItemStack(switch (kind) {
                case LANDMARK -> Items.BARRIER;
                case PEAK -> Items.FILLED_MAP;
                case GATE -> Items.SPRUCE_DOOR;
                case HALL -> Items.BELL;
                case ANCESTRAL -> Items.SOUL_LANTERN;
                case GARDEN -> Items.FLOWER_POT;
                case STEWARD -> Items.WRITABLE_BOOK;
                case DINING -> Items.BOWL;
                case COURT -> Items.CHISELED_STONE_BRICKS;
                case ARENA -> Items.TARGET;
            }));
    }

    private int overviewRadius() {
        int radius = 0, middle = SectMapChart.SIDE / 2;
        for (SectMapRoads.Line road : this.roads.lines()) {
            for (int point : new int[]{road.from(), road.to()})
                radius = Math.max(radius, Math.max(Math.abs(point % SectMapChart.SIDE - middle), Math.abs(point / SectMapChart.SIDE - middle)));
        }
        for (SectMapMarker marker : this.markers) {
            BlockPos pos = marker.position();
            int distance = Math.max(Math.abs(pos.getX() - this.chart.centerX()), Math.abs(pos.getZ() - this.chart.centerZ()));
            radius = Math.max(radius, Math.ceilDiv(distance, this.chart.unitsPerPixel()));
        }
        return radius;
    }

    @Override
    protected void init() {
        this.legendWidth = 30 + LEGEND.stream().mapToInt(entry -> this.font.width(Component.translatable(entry.key()))).max().orElseThrow();
        this.side = Math.max(1, Math.min(this.width - 36 - this.legendWidth, this.height - 76));
        this.left = (this.width - this.side - this.legendWidth) / 2;
        this.top = (this.height - this.side) / 2 - 10;
        int buttons = this.top + this.side + 10, center = this.left + this.side / 2;
        this.addRenderableWidget(Button.builder(Component.literal("−"), b -> this.zoomAt(.5, .5, 1 / 1.5)).bounds(center - 66, buttons, 20, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("plate_map.sect.overview"), _ -> {
            this.zoom = this.overviewZoom;
            this.u = this.v = .5;
        }).bounds(center - 42, buttons, 84, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+"), b -> this.zoomAt(.5, .5, 1.5)).bounds(center + 46, buttons, 20, 20).build());
        if (this.uploaded) return;
        int size = SectMapChart.SIDE;
        NativeImage image = new NativeImage(size, size, false);
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++)
                image.setPixel(x, z, chartColor(this.roads.background()[z * size + x]));
        this.minecraft.getTextureManager().register(MAP, new DynamicTexture(() -> "Sect grounds map", image));
        this.uploaded = true;
    }

    private static int chartColor(byte pixel) {
        MapColor material = MapColor.byId((pixel & 0xff) >> 2);
        int color;
        if (COLOR_OVERRIDE.containsKey(material)) color = COLOR_OVERRIDE.getInt(material);
        else return MapColor.getColorFromPackedId(pixel);
        double shade = switch (pixel & 3) {
            case 0 -> .86;
            case 1 -> .94;
            case 3 -> .77;
            default -> 1;
        };
        return 0xff000000 | (int) ((color >> 16) * shade) << 16 | (int) ((color >> 8 & 255) * shade) << 8 | (int) ((color & 255) * shade);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xa0151715);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
        int right = this.left + this.side, bottom = this.top + this.side;
        graphics.blit(PAPER, this.left - 12, this.top - 23, right + this.legendWidth + 12, bottom + 37, 0, 1, 0, 1);
        graphics.text(this.font, this.title, this.left, this.top - 15, INK, false);
        graphics.text(this.font, "N ↑", right - this.font.width("N ↑"), this.top - 15, INK, false);
        double half = .5 / this.zoom;
        graphics.blit(MAP, this.left, this.top, right, bottom, (float) (this.u - half), (float) (this.u + half), (float) (this.v - half), (float) (this.v + half));
        graphics.outline(this.left - 1, this.top - 1, this.side + 2, this.side + 2, BORDER);
        graphics.enableScissor(this.left, this.top, right, bottom);
        this.drawLines(graphics);
        ArrayList<Pin> pins = new ArrayList<>();
        for (SectMapMarker marker : this.markers) {
            int x = this.mapX(marker.position().getX()), y = this.mapZ(marker.position().getZ());
            if (!this.inside(x, y)) continue;
            boolean minor = switch (marker.kind()) {
                case GARDEN, STEWARD, DINING, COURT, ARENA -> this.zoom < this.overviewZoom * 1.35;
                default -> false;
            };
            int radius = minor ? 3 : 9;
            int fill = switch (marker.kind()) {
                case ARENA -> ARENA;
                case COURT -> PLAZA;
                default -> 0xfff8e8c5;
            };
            graphics.fill(x - radius + 1, y - radius + 1, x + radius - 1, y + radius - 1, fill);
            graphics.outline(x - radius, y - radius, 2 * radius, 2 * radius, BORDER);
            if (!minor) graphics.fakeItem(this.icon(marker), x - 8, y - 8);
            pins.add(new Pin(x, y, radius, marker));
        }
        ArrayList<Label> labels = new ArrayList<>();
        for (Pin pin : pins) {
            if (pin.marker().kind() == Kind.ARENA || pin.marker().kind() == Kind.COURT) continue;
            if (pin.marker().name().isEmpty() && this.zoom < this.overviewZoom * 1.35) continue;
            Component name = label(pin.marker());
            int w = this.font.width(name);
            int x = pin.x() - w / 2, y = pin.y() + 11;
            if (!this.inside(x - 2, y) || !this.inside(x + w + 2, y + 9)) continue;
            Label label = new Label(x, y, w);
            if (labels.stream().anyMatch(label::overlaps) || pins.stream().anyMatch(label::overlaps)) continue;
            labels.add(label);
            graphics.fill(x - 2, y - 1, x + w + 2, y + 9, 0xeef5e4c1);
            graphics.text(this.font, name, x, y, INK, false);
        }
        LocalPlayer player = this.minecraft.player;
        if (player != null && player.level().dimension().identifier().equals(this.chart.dimension())) {
            int x = this.mapX(player.getBlockX()), y = this.mapZ(player.getBlockZ());
            if (this.inside(x, y)) {
                graphics.fill(x - 3, y - 3, x + 4, y + 4, 0xfff8e8c5);
                graphics.fill(x - 2, y - 2, x + 3, y + 3, PLAYER);
            }
        }
        graphics.disableScissor();
        this.drawLegend(graphics, right + 10);
        super.extractRenderState(graphics, mx, my, delta);
    }

    private void drawLegend(GuiGraphicsExtractor graphics, int x) {
        graphics.text(this.font, Component.translatable("atlas.sect.legend"), x, this.top - 15, INK, false);
        graphics.fill(x, this.top - 3, x + this.legendWidth - 10, this.top - 2, BORDER);
        int spacing = Math.min(18, this.side / LEGEND.size());
        int y = this.top + spacing / 2;
        for (LegendEntry entry : LEGEND) {
            if (entry.thickness() == 0) {
                graphics.fill(x + 2, y - 4, x + 11, y + 5, entry.color());
                graphics.outline(x + 2, y - 4, 9, 9, BORDER);
            } else {
                int start = y - entry.thickness() / 2;
                graphics.fill(x, start, x + 13, start + entry.thickness(), entry.color());
            }
            graphics.text(this.font, Component.translatable(entry.key()), x + 19, y - 4, INK, false);
            y += spacing;
        }
    }

    private ItemStack icon(SectMapMarker marker) {
        return marker.peak().map(key -> this.peakIcons.computeIfAbsent(key, this::peakIcon))
                .orElseGet(() -> this.icons.get(marker.kind()));
    }

    private ItemStack peakIcon(ResourceKey<SectPeak> key) {
        if (this.minecraft.level == null) return this.icons.get(Kind.PEAK);
        return this.minecraft.level.registryAccess().lookup(SectResourceKeys.SECT_PEAK)
                .flatMap(registry -> registry.get(key))
                .map(holder -> holder.value().mapIcon().create())
                .orElseGet(() -> this.icons.get(Kind.PEAK));
    }

    private void drawLines(GuiGraphicsExtractor graphics) {
        int size = SectMapChart.SIDE;
        double pixel = this.side * this.zoom / size;
        double originX = this.left + this.side * (.5 + (.5 / size - this.u) * this.zoom);
        double originY = this.top + this.side * (.5 + (.5 / size - this.v) * this.zoom);
        for (SectMapContours.Line contour : this.contours)
            this.drawStroke(graphics, contour.from(), contour.to(), originX, originY, pixel, contour.index() ? .42f : .28f, contour.index() ? CONTOUR : 0xffb9aa8e);
        for (int layer = 0; layer < 4; layer++) {
            boolean main = layer >= 2, casing = (layer & 1) == 0;
            for (SectMapRoads.Stroke line : this.roads.strokes()) {
                if (line.main() != main) continue;
                int ink = casing ? 0xffeee1c1 : line.timber() ? TIMBER : main ? MAIN : PATH;
                float width = main ? casing ? 1.38f : .99f : casing ? .77f : .49f;
                this.drawStroke(graphics, line.from(), line.to(), originX, originY, pixel, width, ink);
            }
        }
    }

    private void drawStroke(GuiGraphicsExtractor graphics, SectMapRoads.Point from, SectMapRoads.Point to, double originX, double originY, double pixel, float halfWidth, int ink) {
        double x = originX + from.x() * pixel, y = originY + from.z() * pixel;
        double lastX = originX + to.x() * pixel, lastY = originY + to.z() * pixel;
        if (Math.max(x, lastX) < this.left || Math.min(x, lastX) >= this.left + this.side || Math.max(y, lastY) < this.top || Math.min(y, lastY) >= this.top + this.side)
            return;
        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y).rotate((float) Math.atan2(lastY - y, lastX - x)).translate(-halfWidth, -halfWidth).scale((float) Math.hypot(lastX - x, lastY - y) + 2 * halfWidth, 2 * halfWidth);
        graphics.fill(0, 0, 1, 1, ink);
        pose.popMatrix();
    }

    private static Component label(SectMapMarker marker) {
        if (!marker.name().isEmpty())
            return I18n.exists(marker.name()) ? Component.translatable(marker.name()) : Component.literal(marker.name());
        String kindKey = "sect_map.sect.marker." + marker.kind().getSerializedName();
        if (marker.peak().isPresent()) {
            String peakKey = marker.peak().get().identifier().toLanguageKey(kindKey);
            if (I18n.exists(peakKey)) return Component.translatable(peakKey);
        }
        return Component.translatable(kindKey);
    }

    private int mapX(int x) {
        return this.left + this.project(x, this.chart.centerX(), this.u);
    }

    private int mapZ(int z) {
        return this.top + this.project(z, this.chart.centerZ(), this.v);
    }

    private int project(int block, int center, double pan) {
        return (int) Math.round(this.side * (.5 + (.5 + (block - center + .5) / (this.chart.unitsPerPixel() * (double) SectMapChart.SIDE) - pan) * this.zoom));
    }

    private boolean inside(double x, double y) {
        return x >= this.left && x < this.left + this.side && y >= this.top && y < this.top + this.side;
    }

    private void zoomAt(double x, double y, double factor) {
        double before = this.zoom;
        this.zoom = Math.clamp(before * factor, 1, 8);
        this.u += (x - .5) * (1 / before - 1 / this.zoom);
        this.v += (y - .5) * (1 / before - 1 / this.zoom);
        this.constrainPan();
    }

    private void constrainPan() {
        double half = .5 / this.zoom;
        this.u = Math.clamp(this.u, half, 1 - half);
        this.v = Math.clamp(this.v, half, 1 - half);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!this.inside(x, y) || vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        this.zoomAt((x - this.left) / this.side, (y - this.top) / this.side, Math.pow(1.5, vertical));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        this.dragging = event.button() == 0 && this.inside(event.x(), event.y());
        return this.dragging || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
        if (!this.dragging || event.button() != 0) return super.mouseDragged(event, dx, dy);
        this.u -= dx / (this.side * this.zoom);
        this.v -= dy / (this.side * this.zoom);
        this.constrainPan();
        return true;
    }

    @Override
    public boolean mouseReleased(@NonNull MouseButtonEvent event) {
        if (!this.dragging || event.button() != 0) return super.mouseReleased(event);
        this.dragging = false;
        return true;
    }

    @Override
    public void removed() {
        if (this.uploaded) this.minecraft.getTextureManager().release(MAP);
        this.uploaded = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record Pin(int x, int y, int radius, SectMapMarker marker) {
    }

    private record Label(int x, int y, int width) {
        boolean overlaps(Label other) {
            return this.x < other.x + other.width + 4 && this.x + this.width + 4 > other.x && Math.abs(this.y - other.y) < 12;
        }

        boolean overlaps(Pin pin) {
            return this.x - 2 < pin.x + pin.radius && this.x + this.width + 2 > pin.x - pin.radius && this.y - 1 < pin.y + pin.radius && this.y + 9 > pin.y - pin.radius;
        }
    }
}
