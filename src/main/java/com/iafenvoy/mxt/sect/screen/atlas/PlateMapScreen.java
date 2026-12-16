package com.iafenvoy.mxt.sect.screen.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasNeighbor;
import com.iafenvoy.mxt.sect.network.payload.PlateMapS2CPayload;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PlateMapScreen extends Screen {
    private static final Identifier PAPER = Sect.id("textures/gui/atlas_paper.png");
    private static final Identifier MAP = Sect.id("dynamic/plate_map");
    private static final int INK = 0xff493b2b, BORDER = 0xff766c58;
    private static final int EDGE = 0xff904f3f, PLAYER = 0xff1d625c;
    private static final int OCEAN = 0xffb1c5cc, OPEN_WATER = 0xffbfd2d3, SHELF = 0xffccdad3, LAND = 0xffddce9e;

    private final PlateMapS2CPayload chart;
    private double u = .5, v = .5, zoom = 1;
    private int left, top, side;
    private boolean uploaded, dragging;

    public PlateMapScreen(PlateMapS2CPayload chart) {
        super(Component.translatable("item.sect.plate_map"));
        this.chart = chart;
    }

    @Override
    protected void init() {
        this.side = Math.max(1, Math.min(this.width - 32, this.height - 95));
        this.left = (this.width - this.side) / 2;
        this.top = (this.height - this.side) / 2 - 11;
        int buttons = this.top + this.side + 19, mid = this.width / 2;
        this.addRenderableWidget(Button.builder(Component.literal("-"), _ -> this.zoomAt(.5, .5, 1 / 1.5)).bounds(mid - 70, buttons, 20, 20).tooltip(Tooltip.create(Component.translatable("plate_map.sect.zoom_out"))).build());
        this.addRenderableWidget(Button.builder(tr("overview"), _ -> {
            this.zoom = 1;
            this.u = this.v = .5;
        }).bounds(mid - 46, buttons, 92, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+"), _ -> this.zoomAt(.5, .5, 1.5)).bounds(mid + 50, buttons, 20, 20).tooltip(Tooltip.create(Component.translatable("plate_map.sect.zoom_in"))).build());
        if (this.uploaded) return;
        this.uploadMapTexture();
    }

    private void uploadMapTexture() {
        int size = PlateCartography.SIZE;
        NativeImage image = new NativeImage(size, size, false);
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++) {
                int color = switch (this.chart.land()[z * size + x]) {
                    case PlateCartography.LAND -> LAND;
                    case PlateCartography.SHELF -> SHELF;
                    case PlateCartography.FAR_SEA -> OPEN_WATER;
                    case PlateCartography.OUTSIDE -> BORDER;
                    default -> OCEAN;
                };
                image.setPixel(x, z, color);
            }
        this.minecraft.getTextureManager().register(MAP, new DynamicTexture(() -> "Plate survey map", image));
        this.uploaded = true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, this.width, this.height, 0xa0151715);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int right = this.left + this.side, bottom = this.top + this.side;
        g.blit(PAPER, this.left - 14, this.top - 25, right + 14, bottom + 48, 0, 1, 0, 1);
        g.text(this.font, this.title, this.left, this.top - 14, INK, false);
        g.text(this.font, "N", right - this.font.width("N"), this.top - 14, INK, false);
        double half = .5 / this.zoom;
        g.blit(MAP, this.left, this.top, right, bottom, (float) (this.u - half), (float) (this.u + half), (float) (this.v - half), (float) (this.v + half));
        g.outline(this.left - 1, this.top - 1, this.side + 2, this.side + 2, BORDER);
        g.enableScissor(this.left, this.top, right, bottom);
        for (PlateCartography.Edge edge : this.chart.edges()) {
            int x = this.screenX(edge.fromX()), z = this.screenZ(edge.fromZ());
            int dx = this.screenX(edge.toX()) - x, dz = this.screenZ(edge.toZ()) - z;
            if (Math.max(x, x + dx) < this.left || Math.min(x, x + dx) >= right || Math.max(z, z + dz) < this.top || Math.min(z, z + dz) >= bottom)
                continue;
            Matrix3x2fStack pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + .5f, z + .5f).rotate((float) Math.atan2(dz, dx));
            pose.translate(-.5f, -.5f).scale((float) Math.hypot(dx, dz) + 1, 1);
            g.fill(0, 0, 1, 1, EDGE);
            pose.popMatrix();
        }
        this.drawContinents(g, mx, my);
        if (this.minecraft.player != null) {
            int x = this.screenX(this.minecraft.player.getBlockX()), z = this.screenZ(this.minecraft.player.getBlockZ());
            if (this.inside(x, z)) {
                g.fill(x - 3, z - 3, x + 4, z + 4, 0xfff4ead1);
                g.fill(x - 2, z - 2, x + 3, z + 3, PLAYER);
            }
        }
        g.disableScissor();
        int y = bottom + 7;
        g.fill(this.left, y + 4, this.left + 7, y + 5, EDGE);
        g.text(this.font, tr("boundary"), this.left + 10, y, INK, false);
        Component position = tr("position");
        int px = right - this.font.width(position);
        g.fill(px - 8, y + 2, px - 3, y + 7, PLAYER);
        g.text(this.font, position, px, y, INK, false);
        super.extractRenderState(g, mx, my, delta);
    }

    private void drawContinents(GuiGraphicsExtractor g, int mx, int my) {
        String language = this.minecraft.getLanguageManager().getSelected();
        ArrayList<Label> labels = new ArrayList<>();
        AtlasNeighbor hover = null;
        int nearest = 26;
        for (AtlasNeighbor continent : this.chart.continents()) {
            int x = this.screenX(this.chart.centerX() + continent.dx()), z = this.screenZ(this.chart.centerZ() + continent.dz());
            if (!this.inside(x, z)) continue;
            g.fill(x - 1, z - 1, x + 2, z + 2, INK);
            int dx = mx - x, dz = my - z;
            if (this.inside(mx, my) && dx * dx + dz * dz < nearest) {
                nearest = dx * dx + dz * dz;
                hover = continent;
            }
            String text = continent.name().localized(language);
            text = this.font.plainSubstrByWidth(text, Math.max(0, this.side - 4));
            int width = this.font.width(text);
            if (width == 0) continue;
            int labelX = Math.clamp(x - width / 2, this.left + 2, this.left + this.side - width - 2);
            int labelZ = z >= this.top + 14 ? z - 12 : z + 4;
            Label label = new Label(labelX, labelZ, width, text);
            if (labels.stream().noneMatch(label::intersects)) labels.add(label);
        }
        for (Label label : labels) {
            g.fill(label.x - 1, label.z - 1, label.x + label.width + 1, label.z + 9, 0xddefe1bc);
            g.text(this.font, label.text, label.x, label.z, INK, false);
        }
        if (hover != null) {
            MutableComponent location = Component.translatable("plate_map.sect.origin", this.chart.centerX() + hover.dx(), this.chart.centerZ() + hover.dz());
            g.setTooltipForNextFrame(this.font, List.of(Component.literal(hover.name().localized(language)), location),
                    Optional.empty(), mx, my, null);
        }
    }

    private int screenX(int x) {
        return this.left + this.project(x, this.chart.centerX(), this.u);
    }

    private int screenZ(int z) {
        return this.top + this.project(z, this.chart.centerZ(), this.v);
    }

    private int project(int point, int center, double pan) {
        return (int) Math.round(this.side * (.5 + (.5 + (point - (double) center) / (2.0 * this.chart.reach()) - pan) * this.zoom));
    }

    private boolean inside(double x, double y) {
        return x >= this.left && x < this.left + this.side && y >= this.top && y < this.top + this.side;
    }

    private void zoomAt(double x, double y, double factor) {
        double before = this.zoom;
        this.zoom = Math.clamp(before * factor, 1, 7.5);
        this.u += (x - .5) * (1 / before - 1 / this.zoom);
        this.v += (y - .5) * (1 / before - 1 / this.zoom);
        this.constrain();
    }

    private void constrain() {
        double half = .5 / this.zoom;
        this.u = Math.clamp(this.u, half, 1 - half);
        this.v = Math.clamp(this.v, half, 1 - half);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!this.inside(x, y)) return super.mouseScrolled(x, y, horizontal, vertical);
        this.zoomAt((x - this.left) / this.side, (y - this.top) / this.side, Math.pow(1.5, vertical));
        return true;
    }

    @Override
    public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
        this.dragging = event.button() == 0 && this.inside(event.x(), event.y());
        return this.dragging || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
        if (!this.dragging || event.button() != 0) return super.mouseDragged(event, dx, dy);
        this.u -= dx / (this.side * this.zoom);
        this.v -= dy / (this.side * this.zoom);
        this.constrain();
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

    private static Component tr(String key) {
        return Component.translatable("plate_map.sect." + key);
    }

    private record Label(int x, int z, int width, String text) {
        boolean intersects(Label other) {
            return this.x <= other.x + other.width + 2 && other.x <= this.x + this.width + 2 && Math.abs(this.z - other.z) < 11;
        }
    }
}
