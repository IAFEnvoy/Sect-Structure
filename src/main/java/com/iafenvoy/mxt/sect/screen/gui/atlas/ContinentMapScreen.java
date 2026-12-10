package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import com.iafenvoy.mxt.sect.atlas.model.AtlasSheet;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.Element;
import com.iafenvoy.mxt.sect.network.payload.AtlasCloseC2SPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasEditC2SPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.network.payload.AtlasSettlementViewC2SPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.iafenvoy.mxt.sect.screen.gui.atlas.MapWidget.*;

public final class ContinentMapScreen extends Screen {
    private static final Cache<ItemStack, View> VIEWS = CacheBuilder.newBuilder().weakKeys().build();
    private final AtlasSheet sheet;
    private final MapWidget map;
    private final @Nullable ItemStack stack;
    private final int stackSlot;
    private final List<LegendToggle> legendToggles = new ArrayList<>();
    private static final int FADED = 0xff776349, HIDDEN = 0xff77736e;
    private static final int TERRAIN_ROW_HEIGHT = 10, DETAILS_HEIGHT = 32;
    private static final int PLANNING_DOTS = 6, PLANNING_DOT_TICKS = 5;
    private static final Identifier PAPER = Sect.id("textures/gui/atlas_paper.png"), SETTINGS_ICON = Sect.id("atlas/settings");
    private static final int SETTINGS_SIZE = 18, SETTINGS_ICON_SIZE = 14;
    private int x0, y0, side, rail, pageRight, footer;
    private boolean editing, existing, settingsOpen;
    private @Nullable AtlasSettlementViewC2SPayload settlementView;
    private boolean loading;
    private int loadingTicks;
    private int unchangedViewTicks;
    private BlockPos editPosition = BlockPos.ZERO;
    private EditBox label;
    private Button settingsButton;

    public ContinentMapScreen(AtlasSheet sheet, byte[] pixels, @Nullable ItemStack stack, int stackSlot, String language) {
        super(tr("named_chart", sheet.name().localized(language)));
        this.sheet = sheet;
        this.stack = stack;
        this.stackSlot = stackSlot;
        this.map = new MapWidget(sheet, pixels, language, stack == null ? null : VIEWS.getIfPresent(stack));
    }

    public ContinentId continentId() {
        return this.sheet.id();
    }

    @Override
    protected void init() {
        int legendWidth = this.width < 380 ? 82 : 97;
        this.side = Math.max(72, Math.min(this.height - 58, this.width - legendWidth - 24));
        this.x0 = (this.width - this.side - legendWidth) / 2;
        this.y0 = (this.height - this.side) / 2 + 2;
        this.rail = this.x0 + this.side + 9;
        this.pageRight = this.x0 + this.side + legendWidth;
        this.footer = this.y0 + this.side + 4;
        this.settingsButton = this.addRenderableWidget(new SettingsButton());
        this.settingsButton.active = !this.editing;
        this.map.setBounds(this.x0, this.y0, this.side);
        this.legendToggles.clear();
        int row = this.y0 + 16;
        for (Layer layer : Layer.values()) {
            this.legendToggles.add(this.addRenderableWidget(new LegendToggle(layer, row)));
            row += this.legendSpacing();
        }
        this.label = this.addRenderableWidget(new EditBox(this.font, this.x0 + 3, this.footer + 1, Math.max(40, this.pageRight - this.x0 - 101), 12, tr("pin")));
        this.label.setMaxLength(AtlasMarker.LABEL_LIMIT);
        this.label.setBordered(false);
        this.label.setTextColor(INK);
        this.label.setTextShadow(false);
        this.label.setVisible(this.editing);
    }

    public void update(List<AtlasMarker> updates) {
        this.map.update(updates);
        for (LegendToggle toggle : this.legendToggles)
            if (toggle.layer == Layer.SECTS) toggle.setMessage(tr("sect_count", this.map.sectCount()));
    }

    public void addRoads(List<AtlasRoad> entries) {
        this.map.addRoads(entries);
    }

    public void updateRoadPreviews(List<RoadPreview> routes) {
        this.map.updateRoadPreviews(routes);
    }

    public void updateRoadChunks(List<Long> chunks) {
        this.map.updateRoadChunks(chunks);
    }

    public void survey(int tile, byte[] samples) {
        this.map.survey(tile, samples);
    }

    public void setLoading(boolean loading) {
        if (this.loading && !loading) this.settlementView = null;
        if (!this.loading && loading) this.loadingTicks = 0;
        this.loading = loading;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, this.width, this.height, 0xa0151715);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int l = this.x0 - 15, t = this.y0 - 26, r = this.pageRight + 14, b = this.footer + 21;
        g.blit(PAPER, l, t, r, b, 0, 1, 0, 1);
        String number = this.sheet.id().x() + " / " + this.sheet.id().z();
        int numberX = this.settingsButton.getX() - this.font.width(number) - 6;
        g.text(this.font, fitText(this.font, this.title.getString(), numberX - this.x0 - 6), this.x0, this.y0 - 16, INK, false);
        g.text(this.font, number, numberX, this.y0 - 16, FADED, false);
        g.fill(this.x0, this.y0 - 3, this.pageRight, this.y0 - 2, 0xffad946c);
        Hover hover = this.map.draw(g, mx, my, this.editing ? this.editPosition : null);

        this.legend(g, mx, my, hover.domain());
        if (this.showsZoomControls()) {
            this.control(g, this.rail, this.zoomY(), 17, "−", mx, my);
            this.control(g, this.rail + 20, this.zoomY(), 17, "+", mx, my);
            this.control(g, this.rail + 40, this.zoomY(), this.pageRight - this.rail - 40, tr("fit").getString(), mx, my);
        }
        if (this.terrainLegendY() <= this.y0 + this.side - 15) this.scale(g);
        g.fill(this.x0, this.footer - 2, this.pageRight, this.footer - 1, 0xffad946c);
        if (this.editing) {
            g.fill(this.x0, this.footer, this.pageRight - 96, this.footer + 11, 0xfff2e3bb);
            this.control(g, this.pageRight - 91, this.footer, 41, tr("save").getString(), mx, my);
            this.control(g, this.pageRight - 47, this.footer, 47, tr(this.existing ? "delete" : "cancel").getString(), mx, my);
        } else
            g.text(this.font, this.font.plainSubstrByWidth(tr(this.map.pinsVisible() ? "controls" : "controls_no_pins").getString(), this.pageRight - this.x0), this.x0, this.footer + 1, FADED, false);
        super.extractRenderState(g, mx, my, delta);
        if (!hover.tooltip().isEmpty())
            g.setTooltipForNextFrame(this.font, hover.tooltip(), Optional.empty(), mx, my, null);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.loading) this.loadingTicks = (this.loadingTicks + 1) % (PLANNING_DOTS * PLANNING_DOT_TICKS);
        if (this.map.dragging() || this.editing) return;
        int layers = 0;
        if (this.map.layerVisible(Layer.SECTS))
            for (int tier = 1; tier <= 4; tier++) if (this.map.shows(Element.sect(tier))) layers |= 1 << (tier - 1);
        if (this.map.layerVisible(Layer.COUNTIES) && this.map.shows(Element.PREDICTED_COUNTIES))
            layers |= AtlasSettlementViewC2SPayload.COUNTIES;
        if (this.map.layerVisible(Layer.ROADS) && this.map.shows(Element.PREDICTED_ROADS))
            layers |= AtlasSettlementViewC2SPayload.ROADS;
        if (layers == 0) return;
        int half = Math.min(Math.min(131072, 2 * this.sheet.reach() + 2048), (int) Math.ceil(this.side * this.map.blocksPerPixel() / 2 / 512) * 512 + 512);
        int x = Math.floorDiv(this.map.worldX(this.x0 + this.side / 2.0), 512) * 512 + 256;
        int z = Math.floorDiv(this.map.worldZ(this.y0 + this.side / 2.0), 512) * 512 + 256;
        AtlasSettlementViewC2SPayload view = new AtlasSettlementViewC2SPayload(this.sheet.id(), x, z, half, layers);
        if (!view.equals(this.settlementView)) {
            this.settlementView = view;
            this.unchangedViewTicks = 0;
        } else if (++this.unchangedViewTicks == 8 && this.minecraft.getConnection() != null)
            ClientPacketDistributor.sendToServer(view);
    }

    private final class SettingsButton extends Button {
        private SettingsButton() {
            super(ContinentMapScreen.this.pageRight - SETTINGS_SIZE, ContinentMapScreen.this.y0 - 22, SETTINGS_SIZE, SETTINGS_SIZE, tr("settings.button"), _ -> ContinentMapScreen.this.openSettings(), DEFAULT_NARRATION);
            this.setTooltip(Tooltip.create(this.getMessage()));
        }

        @Override
        protected void extractContents(@NonNull GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = this.getX(), y = this.getY();
            int inset = (SETTINGS_SIZE - SETTINGS_ICON_SIZE) / 2;
            g.fill(x, y, x + SETTINGS_SIZE, y + SETTINGS_SIZE, this.isHoveredOrFocused() && this.active ? 0xffc7b188 : 0xffdfcea7);
            g.outline(x, y, SETTINGS_SIZE, SETTINGS_SIZE, this.isFocused() ? INK : 0xffa78c65);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, SETTINGS_ICON, x + inset, y + inset, SETTINGS_ICON_SIZE, SETTINGS_ICON_SIZE, this.active ? 1.0f : 0.45f);
        }
    }

    private final class LegendToggle extends AbstractButton {
        private final Layer layer;

        private LegendToggle(Layer layer, int row) {
            super(ContinentMapScreen.this.rail, row, ContinentMapScreen.this.pageRight - ContinentMapScreen.this.rail, ContinentMapScreen.this.legendSpacing(), switch (layer) {
                case SECTS -> tr("sect_count", ContinentMapScreen.this.map.sectCount());
                case PINS -> tr("pin");
                case DOMAIN_NAMES -> tr("domain_names");
                case SECT_NAMES -> tr("sect_names");
                case DIRECTIONS -> tr("directions");
                case PLAYER -> tr("player");
                case COUNTIES -> tr("county");
                case COUNTY_NAMES -> tr("settings.county_names");
                case VILLAGES -> tr("village");
                case ROADS -> tr("roads");
            });
            this.layer = layer;
            this.setTooltip(Tooltip.create(switch (layer) {
                case SECTS -> tr("sect_count_hint");
                case PINS -> tr("pin_hint");
                case DOMAIN_NAMES -> tr("domain_names_hint");
                case SECT_NAMES -> tr("sect_names_hint");
                case DIRECTIONS -> tr("directions_hint");
                case PLAYER -> tr("player_hint");
                case COUNTIES -> tr("county_hint");
                case COUNTY_NAMES -> tr("county_names_hint");
                case VILLAGES -> tr("village_hint");
                case ROADS -> tr("roads_hint");
            }));
        }

        @Override
        public void onPress(@NonNull InputWithModifiers input) {
            if (ContinentMapScreen.this.editing) return;
            ContinentMapScreen.this.map.toggleLayer(this.layer);
        }

        @Override
        protected void extractContents(@NonNull GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = this.getX(), y = this.getY();
            int iconY = y + Math.min(5, this.getHeight() / 2);
            boolean shown = ContinentMapScreen.this.map.layerVisible(this.layer);
            int color = shown ? INK : HIDDEN;
            if (this.isHoveredOrFocused()) g.fill(x - 2, y, x + this.getWidth(), y + this.getHeight(), 0xffdfcea7);
            switch (this.layer) {
                case SECTS -> drawMark(g, x + 4, iconY, 3, false, color);
                case PINS -> drawMark(g, x + 4, iconY, AtlasMarker.PIN, false, shown ? RED : HIDDEN);
                case DOMAIN_NAMES, SECT_NAMES, COUNTY_NAMES ->
                        g.text(ContinentMapScreen.this.font, "A", x + 1, y + 1, color, false);
                case DIRECTIONS -> g.text(ContinentMapScreen.this.font, "↑", x + 1, y + 1, color, false);
                case PLAYER ->
                        g.text(ContinentMapScreen.this.font, "▲", x + 1, y + 1, shown ? 0xff1d625c : HIDDEN, false);
                case COUNTIES -> drawMark(g, x + 4, iconY, AtlasMarker.COUNTY, false, shown ? COUNTY_INK : HIDDEN);
                case VILLAGES -> drawMark(g, x + 4, iconY, AtlasMarker.VILLAGE, false, shown ? VILLAGE_INK : HIDDEN);
                case ROADS -> g.fill(x, iconY, x + 9, iconY + 1, shown ? ROAD_INK : HIDDEN);
            }
            g.text(ContinentMapScreen.this.font, fitText(ContinentMapScreen.this.font, this.getMessage().getString(), this.getWidth() - 12), x + 12, y + 1, color, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, tr(ContinentMapScreen.this.map.layerVisible(this.layer) ? "layer_shown" : "layer_hidden", this.getMessage()));
            output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
        }
    }

    private void legend(GuiGraphicsExtractor g, int mx, int my, int hoveredDomain) {
        if (this.loading) this.drawPlanningStatus(g);
        else g.text(this.font, tr("legend"), this.rail, this.y0 + 4, INK, false);
        int terrainBottom = this.zoomY() - DETAILS_HEIGHT;
        if (this.map.inside(mx, my) && this.showsPlaceDetails())
            terrainBottom = this.drawPlaceDetails(g, this.map.worldX(mx), this.map.worldZ(my), hoveredDomain);
        if (this.terrainLegendY() + this.legendSpacing() <= this.zoomY())
            this.drawTerrainLegend(g, mx, my, this.terrainLegendY() + (AtlasInk.LAND.length + 1) * TERRAIN_ROW_HEIGHT > terrainBottom);
        g.text(this.font, "N", this.x0 + 7, this.y0 + 4, INK, false);
        int ax = this.x0 + 9, ay = this.y0 + 16;
        g.fill(ax, ay - 3, ax + 1, ay + 5, INK);
        g.fill(ax - 1, ay - 1, ax + 2, ay + 1, INK);
    }

    private int drawPlaceDetails(GuiGraphicsExtractor g, int x, int z, int hoveredDomain) {
        PlaceDetails place = this.map.placeDetails(x, z, hoveredDomain);
        int width = this.pageRight - this.rail, coordsY = this.zoomY() - 11;
        List<FormattedCharSequence> lines = place.name() == null ? List.of() : this.font.split(place.name(), width);
        int nameHeight = Math.max(1, lines.size()) * TERRAIN_ROW_HEIGHT;
        int nameSpace = coordsY - this.terrainLegendY() - 2 * TERRAIN_ROW_HEIGHT - 1;
        float scale = Math.min(1, nameSpace / (float) nameHeight);
        int nameY = coordsY - Math.round(nameHeight * scale);
        if (!lines.isEmpty()) {
            int color = place.highlighted() ? RED : INK;
            Matrix3x2fStack pose = g.pose();
            pose.pushMatrix();
            pose.translate(this.rail, nameY).scale(scale);
            for (int i = 0; i < lines.size(); i++)
                g.text(this.font, lines.get(i), 0, i * TERRAIN_ROW_HEIGHT, color, false);
            pose.popMatrix();
        }
        if (place.biome() != null) {
            Identifier id = place.biome();
            String name = Component.translatableWithFallback(id.toLanguageKey("biome"), id.toString()).getString();
            g.text(this.font, fitText(this.font, name, width), this.rail, nameY - TERRAIN_ROW_HEIGHT, INK, false);
        }
        g.text(this.font, this.font.plainSubstrByWidth(x + ", " + z, width), this.rail, coordsY, FADED, false);
        return nameY - TERRAIN_ROW_HEIGHT - 1;
    }

    private void drawPlanningStatus(GuiGraphicsExtractor g) {
        Component status = tr("loading");
        int textWidth = this.font.width(status);
        int dotWidth = this.font.width(".");
        float scale = Math.min(1, (this.pageRight - this.rail) / (float) (textWidth + PLANNING_DOTS * dotWidth));
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(this.rail, this.y0 + 4).scale(scale);
        g.text(this.font, status, 0, 0, FADED, false);
        int dots = 1 + this.loadingTicks / PLANNING_DOT_TICKS;
        for (int i = 0; i < dots; i++) g.text(this.font, ".", textWidth + i * dotWidth, 0, FADED, false);
        pose.popMatrix();
    }

    private void drawTerrainLegend(GuiGraphicsExtractor g, int mx, int my, boolean compact) {
        for (int i = 0; i <= AtlasInk.LAND.length; i++) {
            int x = this.rail + (compact ? i * 12 : 0), y = this.terrainLegendY() + (compact ? 0 : i * TERRAIN_ROW_HEIGHT);
            boolean boundary = i == AtlasInk.LAND.length;
            Component text = tr(boundary ? "boundary" : "theme." + i);
            if (boundary) g.fill(x, y + 3, x + 7, y + 4, AtlasBorders.INK);
            else {
                g.fill(x, y + 1, x + 7, y + 7, 0xff000000 | AtlasInk.LAND[i]);
                g.outline(x, y + 1, 7, 6, 0xff968064);
            }
            if (!compact)
                g.text(this.font, fitText(this.font, text.getString(), this.pageRight - this.rail - 12), x + 12, y, INK, false);
            else if (mx >= x && mx < x + 10 && my >= y && my < y + this.legendSpacing())
                g.setTooltipForNextFrame(text, mx, my);
        }
    }

    private int legendSpacing() {
        if (this.side < 100) return Math.clamp((this.side - 16) / Layer.values().length, 8, 10);
        return this.side < 170 ? 10 : 12;
    }

    private int terrainLegendY() {
        return this.y0 + 21 + this.legendToggles.size() * this.legendSpacing();
    }

    private boolean showsPlaceDetails() {
        return this.terrainLegendY() + TERRAIN_ROW_HEIGHT <= this.zoomY() - DETAILS_HEIGHT;
    }

    private void scale(GuiGraphicsExtractor g) {
        double perPixel = this.map.blocksPerPixel(),
                target = (this.pageRight - this.rail - 6) * perPixel;
        double power = Math.pow(10, Math.floor(Math.log10(target))), ratio = target / power;
        int blocks = Math.max(1, (int) ((ratio >= 5 ? 5 : ratio >= 2 ? 2 : 1) * power));
        int w = Math.max(2, (int) Math.round(blocks / perPixel)), y = this.y0 + this.side - 3;
        g.text(this.font, tr("blocks", blocks), this.rail, y - 12, FADED, false);
        g.fill(this.rail, y, this.rail + w, y + 1, INK);
        g.fill(this.rail, y - 2, this.rail + 1, y + 2, INK);
        g.fill(this.rail + w / 2, y - 1, this.rail + w / 2 + 1, y + 1, INK);
        g.fill(this.rail + w - 1, y - 2, this.rail + w, y + 2, INK);
    }

    private void control(GuiGraphicsExtractor g, int x, int y, int w, String text, int mx, int my) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 12;
        g.fill(x, y, x + w, y + 12, hover ? 0xffc7b188 : 0xffdfcea7);
        g.outline(x, y, w, 12, 0xffa78c65);
        g.text(this.font, text, x + (w - this.font.width(text)) / 2, y + 2, INK, false);
    }

    private int zoomY() {
        return this.y0 + this.side - 32;
    }

    private boolean showsZoomControls() {
        return this.terrainLegendY() <= this.zoomY();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!this.map.inside(x, y) || this.editing) return false;
        this.map.changeZoom(x, y, vertical);
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        double x = event.x(), y = event.y();
        if (this.editing) {
            if (event.button() == 0
                    && y >= this.footer
                    && y < this.footer + 12
                    && x >= this.pageRight - 91
                    && x < this.pageRight) {
                if (x < this.pageRight - 50) this.submit(false);
                else if (x >= this.pageRight - 47) {
                    if (this.existing) this.submit(true);
                    else this.endEdit();
                }
                return true;
            }
            return super.mouseClicked(event, twice);
        }
        if (event.button() == 0 && this.showsZoomControls() && y >= this.zoomY() && y < this.zoomY() + 12 && x >= this.rail && x < this.pageRight) {
            if (x >= this.rail + 40) this.map.fitLand();
            else this.map.changeZoom(this.x0 + this.side * .5, this.y0 + this.side * .5, x >= this.rail + 20 ? 1 : -1);
            return true;
        }
        if (!this.map.inside(x, y)) return super.mouseClicked(event, twice);
        this.setFocused(null);
        if (event.button() == 1) {
            if (!this.map.pinsVisible()) return false;
            AtlasMarker m = this.map.hit(x, y);
            this.existing = m != null && m.kind() == AtlasMarker.PIN;
            this.editPosition = this.existing ? new BlockPos(m.x(), 0, m.z()) : new BlockPos(this.map.worldX(x), 0, this.map.worldZ(y));
            //noinspection DataFlowIssue
            this.label.setValue(this.existing ? m.label() : "");
            this.label.setHint(tr("pin_name"));
            this.editing = true;
            this.settingsButton.active = false;
            this.label.setVisible(true);
            this.setFocused(this.label);
            return true;
        }
        this.map.setDragging(event.button() == 0);
        return this.map.dragging();
    }

    @Override
    public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
        if (!this.map.dragging() || event.button() != 0) return super.mouseDragged(event, dx, dy);
        this.map.drag(dx, dy);
        return true;
    }

    @Override
    public boolean mouseReleased(@NonNull MouseButtonEvent event) {
        this.map.setDragging(false);
        return super.mouseReleased(event);
    }

    private void submit(boolean delete) {
        String text = this.label.getValue().strip();
        if (!delete && text.isEmpty()) return;
        ClientPacketDistributor.sendToServer(
                new AtlasEditC2SPayload(this.sheet.id(), this.editPosition.getX(), this.editPosition.getZ(), delete ? "" : text));
        this.endEdit();
    }

    private void endEdit() {
        this.editing = false;
        this.settingsButton.active = true;
        this.label.setVisible(false);
        this.setFocused(null);
    }

    @Override
    public boolean keyPressed(@NonNull KeyEvent event) {
        if (this.editing
                && (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            this.submit(false);
            return true;
        }
        if (this.editing && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            this.endEdit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void removed() {
        if (!this.settingsOpen) this.closeAtlas();
        super.removed();
    }

    private void openSettings() {
        this.map.setDragging(false);
        this.settingsOpen = true;
        this.minecraft.setScreen(new AtlasSettingsScreen(this, this.minecraft.options));
    }

    void returnFromSettings() {
        this.settingsOpen = false;
        this.map.invalidateLayout();
    }

    void closeAtlas() {
        if (this.stack != null) {
            ItemStack stack = this.minecraft.player == null ? this.stack
                    : AtlasClient.namedStack(this.minecraft.player.getInventory(), this.stackSlot, this.stack, this.sheet.name());
            VIEWS.put(stack, this.map.view());
        }
        this.map.releaseTextures();
        if (this.minecraft.getConnection() != null)
            ClientPacketDistributor.sendToServer(new AtlasCloseC2SPayload(this.sheet.id()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
