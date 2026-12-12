package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.MapColor;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

public final class SectMapScreen extends Screen {
    private static final Identifier PAPER = Sect.id("textures/gui/atlas_paper.png");
    private static final Identifier MAP = Sect.id("dynamic/sect_map");
    private static final int INK = 0xff493b2b, BORDER = 0xff766c58, PLAYER = 0xff177b70;
    private final SectMapS2CPayload chart;
    private final List<SectMapMarker> markers;
    private final SectMapRoads.Layers roads;
    private final List<SectMapContours.Line> contours;
    private final double overviewZoom;
    private final EnumMap<Kind, ItemStack> icons = new EnumMap<>(Kind.class);
    private double u = .5, v = .5, zoom = 1;
    private int left, top, side;
    private boolean uploaded, dragging;

    public SectMapScreen(SectMapS2CPayload chart) {
        super(Component.translatable("item.sect.sect_map"));
        this.chart = chart;
        // Previously drawn charts can still contain generic landmarks.
        this.markers = chart.markers().stream().filter(marker -> marker.kind() != Kind.LANDMARK).toList();
        this.roads = SectMapRoads.trace(chart);
        this.contours = SectMapContours.trace(chart.elevations());
        int radius = 0, middle = SectMapS2CPayload.SIDE / 2;
        for (var road : roads.lines()) {
            for (int point : new int[]{road.from(), road.to()})
                radius = Math.max(radius, Math.max(Math.abs(point % SectMapS2CPayload.SIDE - middle),
                        Math.abs(point / SectMapS2CPayload.SIDE - middle)));
        }
        for (var marker : markers) {
            var pos = marker.position();
            int distance = Math.max(Math.abs(pos.getX() - chart.centerX()), Math.abs(pos.getZ() - chart.centerZ()));
            radius = Math.max(radius, Math.ceilDiv(distance, chart.unitsPerPixel()));
        }
        this.overviewZoom = radius == 0 ? 1 : Math.clamp(54.0 / radius, 1, 2);
        this.zoom = overviewZoom;
        for (var marker : markers)
            this.icons.computeIfAbsent(marker.kind(), kind -> new ItemStack(switch (kind) {
                case ALCHEMY -> Items.BREWING_STAND;
                case SWORD -> Items.IRON_SWORD;
                case SCRIPTURE -> Items.ENCHANTED_BOOK;
                case MEDITATION -> Items.CANDLE;
                case HERBALISM -> Items.FLOWERING_AZALEA;
                case GATE -> Items.SPRUCE_DOOR;
                case HALL -> Items.BELL;
                case ANCESTRAL -> Items.SOUL_LANTERN;
                case GARDEN -> Items.FLOWER_POT;
                case STEWARD -> Items.WRITABLE_BOOK;
                case DINING -> Items.BOWL;
                case LANDMARK -> Items.AIR;
                case COURT -> Items.CHISELED_STONE_BRICKS;
                case ARENA -> Items.TARGET;
            }));
    }

    @Override
    protected void init() {
        side = Math.max(1, Math.min(width - 36, height - 76));
        left = (width - side) / 2;
        top = (height - side) / 2 - 10;
        int buttons = top + side + 10, center = width / 2;
        addRenderableWidget(Button.builder(Component.literal("−"), b -> zoomAt(.5, .5, 1 / 1.5))
                .bounds(center - 66, buttons, 20, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("plate_map.sect.overview"), b -> {
            zoom = overviewZoom;
            u = v = .5;
        }).bounds(center - 42, buttons, 84, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> zoomAt(.5, .5, 1.5))
                .bounds(center + 46, buttons, 20, 20).build());
        if (uploaded) return;
        int size = SectMapS2CPayload.SIDE;
        var image = new NativeImage(size, size, false);
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++)
                image.setPixel(x, z, chartColor(roads.background()[z * size + x]));
        minecraft.getTextureManager().register(MAP, new DynamicTexture(() -> "Sect grounds map", image));
        uploaded = true;
    }

    private static int chartColor(byte pixel) {
        MapColor material = MapColor.byId((pixel & 0xff) >> 2);
        int color;
        if (material == MapColor.TERRACOTTA_GREEN) color = 0xa1a47c;
        else if (material == MapColor.TERRACOTTA_LIGHT_GREEN) color = 0xaeb589;
        else if (material == MapColor.TERRACOTTA_LIGHT_GRAY) color = 0xbaae97;
        else if (material == MapColor.TERRACOTTA_WHITE) color = 0xd6c9b3;
        else if (material == MapColor.SNOW) color = 0xe7e4d8;
        else if (material == MapColor.WATER) color = 0x809f9e;
        else if (material == MapColor.TERRACOTTA_CYAN) color = 0x596a69;
        else if (material == MapColor.TERRACOTTA_RED) color = 0x8e5041;
        else return MapColor.getColorFromPackedId(pixel);
        double shade = switch (pixel & 3) {
            case 0 -> .86;
            case 1 -> .94;
            case 3 -> .77;
            default -> 1;
        };
        return 0xff000000 | (int) ((color >> 16) * shade) << 16
                | (int) ((color >> 8 & 255) * shade) << 8 | (int) ((color & 255) * shade);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
        graphics.fill(0, 0, width, height, 0xa0151715);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
        int right = left + side, bottom = top + side;
        graphics.blit(PAPER, left - 12, top - 23, right + 12, bottom + 37, 0, 1, 0, 1);
        graphics.text(font, title, left, top - 15, INK, false);
        graphics.text(font, "N ↑", right - font.width("N ↑"), top - 15, INK, false);
        double half = .5 / zoom;
        graphics.blit(MAP, left, top, right, bottom, (float) (u - half), (float) (u + half), (float) (v - half), (float) (v + half));
        graphics.outline(left - 1, top - 1, side + 2, side + 2, BORDER);
        graphics.enableScissor(left, top, right, bottom);
        drawLines(graphics);
        var pins = new ArrayList<Pin>();
        for (var marker : markers) {
            int x = mapX(marker.position().getX()), y = mapZ(marker.position().getZ());
            if (!inside(x, y)) continue;
            boolean minor = switch (marker.kind()) {
                case GARDEN, STEWARD, DINING, COURT, ARENA -> zoom < overviewZoom * 1.35;
                default -> false;
            };
            int radius = minor ? 3 : 9;
            graphics.fill(x - radius + 1, y - radius + 1, x + radius - 1, y + radius - 1, 0xfff8e8c5);
            graphics.outline(x - radius, y - radius, 2 * radius, 2 * radius, BORDER);
            if (!minor) graphics.fakeItem(this.icons.get(marker.kind()), x - 8, y - 8);
            pins.add(new Pin(x, y, radius, marker));
        }
        var labels = new ArrayList<Label>();
        for (var pin : pins) {
            if (pin.marker().name().isEmpty() && zoom < overviewZoom * 1.35) continue;
            var name = label(pin.marker());
            int w = font.width(name);
            int x = pin.x() - w / 2, y = pin.y() + 11;
            if (!inside(x - 2, y) || !inside(x + w + 2, y + 9)) continue;
            var label = new Label(x, y, w);
            if (labels.stream().anyMatch(label::overlaps) || pins.stream().anyMatch(label::overlaps)) continue;
            labels.add(label);
            graphics.fill(x - 2, y - 1, x + w + 2, y + 9, 0xeef5e4c1);
            graphics.text(font, name, x, y, INK, false);
        }
        var player = minecraft.player;
        if (player != null && player.level().dimension().identifier().equals(chart.dimension())) {
            int x = mapX(player.getBlockX()), y = mapZ(player.getBlockZ());
            if (inside(x, y)) {
                graphics.fill(x - 3, y - 3, x + 4, y + 4, 0xfff8e8c5);
                graphics.fill(x - 2, y - 2, x + 3, y + 3, PLAYER);
            }
        }
        graphics.disableScissor();
        super.extractRenderState(graphics, mx, my, delta);
    }

    private record Pin(int x, int y, int radius, SectMapMarker marker) {}

    private void drawLines(GuiGraphicsExtractor graphics) {
        int size = SectMapS2CPayload.SIDE;
        double pixel = side * zoom / size;
        double originX = left + side * (.5 + (.5 / size - u) * zoom);
        double originY = top + side * (.5 + (.5 / size - v) * zoom);
        for (var contour : contours)
            drawStroke(graphics, contour.from(), contour.to(), originX, originY, pixel,
                    contour.index() ? .42f : .28f, contour.index() ? 0xffa79376 : 0xffb9aa8e);
        for (int layer = 0; layer < 4; layer++) {
            boolean main = layer >= 2, casing = (layer & 1) == 0;
            for (var line : roads.strokes()) {
                if (line.main() != main) continue;
                int ink = casing ? 0xffeee1c1 : line.timber() ? 0xff92462f : main ? 0xff4f3c30 : 0xff796953;
                float width = main ? casing ? 1.38f : .99f : casing ? .77f : .49f;
                drawStroke(graphics, line.from(), line.to(), originX, originY, pixel, width, ink);
            }
        }
    }

    private void drawStroke(GuiGraphicsExtractor graphics, SectMapRoads.Point from, SectMapRoads.Point to,
                            double originX, double originY, double pixel, float halfWidth, int ink) {
        double x = originX + from.x() * pixel, y = originY + from.z() * pixel;
        double lastX = originX + to.x() * pixel, lastY = originY + to.z() * pixel;
        if (Math.max(x, lastX) < left || Math.min(x, lastX) >= left + side
                || Math.max(y, lastY) < top || Math.min(y, lastY) >= top + side) return;
        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y).rotate((float) Math.atan2(lastY - y, lastX - x))
                .translate(-halfWidth, -halfWidth)
                .scale((float) Math.hypot(lastX - x, lastY - y) + 2 * halfWidth, 2 * halfWidth);
        graphics.fill(0, 0, 1, 1, ink);
        pose.popMatrix();
    }

    private record Label(int x, int y, int width) {
        boolean overlaps(Label other) {
            return x < other.x + other.width + 4 && x + width + 4 > other.x && Math.abs(y - other.y) < 12;
        }

        boolean overlaps(Pin pin) {
            return x - 2 < pin.x + pin.radius && x + width + 2 > pin.x - pin.radius
                    && y - 1 < pin.y + pin.radius && y + 9 > pin.y - pin.radius;
        }
    }

    private static Component label(SectMapMarker marker) {
        return marker.name().isEmpty() ? kindName(marker.kind()) : Component.literal(marker.name());
    }

    private static Component kindName(Kind kind) {
        return Component.translatable("sect_map.sect.marker." + kind.getSerializedName());
    }

    private int mapX(int x) {
        return left + project(x, chart.centerX(), u);
    }

    private int mapZ(int z) {
        return top + project(z, chart.centerZ(), v);
    }

    private int project(int block, int center, double pan) {
        return (int) Math.round(side * (.5 + (.5 + (block - center + .5) / (chart.unitsPerPixel() * (double) SectMapS2CPayload.SIDE) - pan) * zoom));
    }

    private boolean inside(double x, double y) {
        return x >= left && x < left + side && y >= top && y < top + side;
    }

    private void zoomAt(double x, double y, double factor) {
        double before = zoom;
        zoom = Math.clamp(before * factor, 1, 8);
        u += (x - .5) * (1 / before - 1 / zoom);
        v += (y - .5) * (1 / before - 1 / zoom);
        constrainPan();
    }

    private void constrainPan() {
        double half = .5 / zoom;
        u = Math.clamp(u, half, 1 - half);
        v = Math.clamp(v, half, 1 - half);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!inside(x, y) || vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        zoomAt((x - left) / side, (y - top) / side, Math.pow(1.5, vertical));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        dragging = event.button() == 0 && inside(event.x(), event.y());
        return dragging || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging || event.button() != 0) return super.mouseDragged(event, dx, dy);
        u -= dx / (side * zoom);
        v -= dy / (side * zoom);
        constrainPan();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging || event.button() != 0) return super.mouseReleased(event);
        dragging = false;
        return true;
    }

    @Override
    public void removed() {
        if (uploaded) minecraft.getTextureManager().release(MAP);
        uploaded = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
