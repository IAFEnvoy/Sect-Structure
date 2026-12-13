package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.network.payload.SectMapS2CPayload;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.api.SectPeak;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.MapColor;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private final Map<Identifier, ItemStack> peakIcons = new HashMap<>();
    private double u = .5, v = .5, zoom = 1;
    private int left, top, side;
    private boolean uploaded, dragging;

    public SectMapScreen(SectMapS2CPayload chart) {
        super(chart.name().<Component>map(name -> Component.translatable("sect_map.sect.named", name.displayName()))
                .orElseGet(() -> Component.translatable("item.sect.sect_map")));
        this.chart = chart;
        // Previously drawn charts can still contain generic landmarks.
        this.markers = chart.markers().stream().filter(marker -> marker.kind() != Kind.LANDMARK).toList();
        this.roads = SectMapRoads.trace(chart);
        this.contours = SectMapContours.trace(chart.elevations());
        int radius = 0, middle = SectMapS2CPayload.SIDE / 2;
        for (SectMapRoads.Line road : this.roads.lines()) {
            for (int point : new int[]{road.from(), road.to()})
                radius = Math.max(radius, Math.max(Math.abs(point % SectMapS2CPayload.SIDE - middle),
                        Math.abs(point / SectMapS2CPayload.SIDE - middle)));
        }
        for (SectMapMarker marker : this.markers) {
            BlockPos pos = marker.position();
            int distance = Math.max(Math.abs(pos.getX() - chart.centerX()), Math.abs(pos.getZ() - chart.centerZ()));
            radius = Math.max(radius, Math.ceilDiv(distance, chart.unitsPerPixel()));
        }
        this.overviewZoom = radius == 0 ? 1 : Math.clamp(54.0 / radius, 1, 2);
        this.zoom = this.overviewZoom;
        for (SectMapMarker marker : this.markers)
            this.icons.computeIfAbsent(marker.kind(), kind -> new ItemStack(switch (kind) {
                case ALCHEMY, SWORD, SCRIPTURE, MEDITATION, HERBALISM, LANDMARK -> Items.AIR;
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

    @Override
    protected void init() {
        this.side = Math.max(1, Math.min(this.width - 36, this.height - 76));
        this.left = (this.width - this.side) / 2;
        this.top = (this.height - this.side) / 2 - 10;
        int buttons = this.top + this.side + 10, center = this.width / 2;
        this.addRenderableWidget(Button.builder(Component.literal("−"), b -> this.zoomAt(.5, .5, 1 / 1.5))
                .bounds(center - 66, buttons, 20, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("plate_map.sect.overview"), b -> {
            this.zoom = this.overviewZoom;
            this.u = this.v = .5;
        }).bounds(center - 42, buttons, 84, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+"), b -> this.zoomAt(.5, .5, 1.5))
                .bounds(center + 46, buttons, 20, 20).build());
        if (this.uploaded) return;
        int size = SectMapS2CPayload.SIDE;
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
        graphics.fill(0, 0, this.width, this.height, 0xa0151715);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
        int right = this.left + this.side, bottom = this.top + this.side;
        graphics.blit(PAPER, this.left - 12, this.top - 23, right + 12, bottom + 37, 0, 1, 0, 1);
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
            graphics.fill(x - radius + 1, y - radius + 1, x + radius - 1, y + radius - 1, 0xfff8e8c5);
            graphics.outline(x - radius, y - radius, 2 * radius, 2 * radius, BORDER);
            if (!minor) graphics.fakeItem(this.icon(marker), x - 8, y - 8);
            pins.add(new Pin(x, y, radius, marker));
        }
        ArrayList<Label> labels = new ArrayList<>();
        for (Pin pin : pins) {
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
        super.extractRenderState(graphics, mx, my, delta);
    }

    private record Pin(int x, int y, int radius, SectMapMarker marker) {
    }

    private ItemStack icon(SectMapMarker marker) {
        return marker.peakId().map(id -> this.peakIcons.computeIfAbsent(id, this::peakIcon))
                .orElseGet(() -> this.icons.getOrDefault(marker.kind(), ItemStack.EMPTY));
    }

    private ItemStack peakIcon(Identifier id) {
        if (this.minecraft.level == null) return ItemStack.EMPTY;
        return this.minecraft.level.registryAccess().lookupOrThrow(SectPeak.REGISTRY).get(SectPeak.key(id))
                .map(holder -> holder.value().mapIcon().create()).orElse(ItemStack.EMPTY);
    }

    private void drawLines(GuiGraphicsExtractor graphics) {
        int size = SectMapS2CPayload.SIDE;
        double pixel = this.side * this.zoom / size;
        double originX = this.left + this.side * (.5 + (.5 / size - this.u) * this.zoom);
        double originY = this.top + this.side * (.5 + (.5 / size - this.v) * this.zoom);
        for (SectMapContours.Line contour : this.contours)
            this.drawStroke(graphics, contour.from(), contour.to(), originX, originY, pixel,
                    contour.index() ? .42f : .28f, contour.index() ? 0xffa79376 : 0xffb9aa8e);
        for (int layer = 0; layer < 4; layer++) {
            boolean main = layer >= 2, casing = (layer & 1) == 0;
            for (SectMapRoads.Stroke line : this.roads.strokes()) {
                if (line.main() != main) continue;
                int ink = casing ? 0xffeee1c1 : line.timber() ? 0xff92462f : main ? 0xff4f3c30 : 0xff796953;
                float width = main ? casing ? 1.38f : .99f : casing ? .77f : .49f;
                this.drawStroke(graphics, line.from(), line.to(), originX, originY, pixel, width, ink);
            }
        }
    }

    private void drawStroke(GuiGraphicsExtractor graphics, SectMapRoads.Point from, SectMapRoads.Point to,
                            double originX, double originY, double pixel, float halfWidth, int ink) {
        double x = originX + from.x() * pixel, y = originY + from.z() * pixel;
        double lastX = originX + to.x() * pixel, lastY = originY + to.z() * pixel;
        if (Math.max(x, lastX) < this.left || Math.min(x, lastX) >= this.left + this.side
                || Math.max(y, lastY) < this.top || Math.min(y, lastY) >= this.top + this.side) return;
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
            return this.x < other.x + other.width + 4 && this.x + this.width + 4 > other.x && Math.abs(this.y - other.y) < 12;
        }

        boolean overlaps(Pin pin) {
            return this.x - 2 < pin.x + pin.radius && this.x + this.width + 2 > pin.x - pin.radius
                    && this.y - 1 < pin.y + pin.radius && this.y + 9 > pin.y - pin.radius;
        }
    }

    private static Component label(SectMapMarker marker) {
        return marker.name().isEmpty() ? kindName(marker.kind()) : Component.literal(marker.name());
    }

    private static Component kindName(Kind kind) {
        return Component.translatable("sect_map.sect.marker." + kind.getSerializedName());
    }

    private int mapX(int x) {
        return this.left + this.project(x, this.chart.centerX(), this.u);
    }

    private int mapZ(int z) {
        return this.top + this.project(z, this.chart.centerZ(), this.v);
    }

    private int project(int block, int center, double pan) {
        return (int) Math.round(this.side * (.5 + (.5 + (block - center + .5) / (this.chart.unitsPerPixel() * (double) SectMapS2CPayload.SIDE) - pan) * this.zoom));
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
}
