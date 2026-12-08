package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.*;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.Element;
import com.iafenvoy.mxt.sect.network.payload.*;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.awt.*;
import java.util.*;
import java.util.List;

import static com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.MAX_ZOOM;

@SuppressWarnings("ALL")
public final class ContinentMapScreen extends Screen {
    private record View(ContinentId id, double u, double v, double zoom) {
    }

    private static final Cache<ItemStack, View> VIEWS = CacheBuilder.newBuilder().weakKeys().build();
    final AtlasSheetS2CPayload sheet;
    private final @Nullable ItemStack stack;
    private final int stackSlot;
    private final byte[] pixels;
    private final String language;
    private final List<MapLabelLayout.Domain> domainAnchors;
    private final AtlasBorders borders;
    private @Nullable AtlasHighlight highlight;
    private @Nullable List<MapLabelLayout.Label> placedLabels;

    private enum Layer {SECTS, PINS, DOMAIN_NAMES, SECT_NAMES, DIRECTIONS, PLAYER, COUNTIES, COUNTY_NAMES, VILLAGES, ROADS}

    private static final EnumSet<Layer> SHOWN_LAYERS = EnumSet.allOf(Layer.class);
    private final List<LegendToggle> legendToggles = new ArrayList<>();

    private record Key(long position, int kind) {
    }

    private record PlacedMarker(AtlasMarker marker, int x, int y, int clearance) {
    }

    private record Direction(AtlasNeighbor neighbor, int x, int y, float rotation) {
    }

    private List<Direction> directions = List.of();

    private final Map<Key, AtlasMarker> markers = new LinkedHashMap<>();
    private final Set<AtlasRoad> roads = new HashSet<>();
    private final Map<Edge, RoadPreview> roadPreviews = new HashMap<>();
    private final Map<Edge, AtlasRoadCoverage> roadCoverage = new HashMap<>();
    private final LongOpenHashSet surveyedRoadChunks = new LongOpenHashSet();
    private boolean roadCoverageDirty;
    private final Map<Long, AtlasFootprint> villages = new TreeMap<>();
    private int recordedSects;
    private final Map<Integer, byte[]> surveys = new HashMap<>();
    private @Nullable List<AtlasMarker> visibleMarkers;
    private @Nullable List<ScreenFootprint> visibleFootprints;
    private static final int INK = 0xff493b2b, FADED = 0xff776349, RED = 0xff9c4434;
    private static final int HIDDEN = 0xff77736e;
    private static final int COUNTY_INK = 0xff813e2d, VILLAGE_INK = 0xff795731, ROAD_INK = 0xff995b32;
    private static final int DISTRICT_SEAM = 32;
    private static final int TERRAIN_ROW_HEIGHT = 10, DETAILS_HEIGHT = 32;
    private static final int PLANNING_DOTS = 6, PLANNING_DOT_TICKS = 5;
    private static final Identifier TEXTURE = Sect.id("dynamic/continent_sheet"),
            HIGHLIGHT = Sect.id("dynamic/continent_highlight"),
            PAPER = Sect.id("textures/gui/atlas_paper.png"),
            ARROWS = Sect.id("textures/gui/atlas_arrows.png"),
            SETTINGS_ICON = Sect.id("atlas/settings");
    private static final double MIN_ZOOM = 1;
    private static final int SETTINGS_SIZE = 18, SETTINGS_ICON_SIZE = 14;
    private int x0, y0, side, rail, pageRight, footer;
    private double fittedZoom = MIN_ZOOM, zoom = MIN_ZOOM, u = .5, v = .5;
    private boolean uploaded, dragging, editing, existing;
    private boolean settingsOpen;
    private @Nullable AtlasSettlementViewC2SPayload settlementView;
    private boolean loading;
    private int loadingTicks;
    private int unchangedViewTicks;
    private int editX, editZ;
    private EditBox label;
    private Button settingsButton;

    private record ScreenFootprint(AtlasMarker marker, FootprintShape shape) {
        boolean contains(double x, double z) {
            return this.shape.contains(x, z);
        }
    }

    ContinentMapScreen(AtlasSheetS2CPayload sheet, byte[] pixels, @Nullable ItemStack stack, int stackSlot, String language) {
        super(tr("named_chart", sheet.name().localized(language)));
        this.sheet = sheet;
        this.stack = stack;
        this.stackSlot = stackSlot;
        this.pixels = pixels;
        this.language = language;
        this.domainAnchors = MapLabelLayout.domains(pixels, sheet.domains().size());
        this.borders = new AtlasBorders(pixels);
        this.fitLand();
        View view = stack == null ? null : VIEWS.getIfPresent(stack);
        if (view != null && view.id().equals(sheet.id())) {
            this.u = view.u();
            this.v = view.v();
            this.zoom = view.zoom();
            this.constrain();
        }
    }

    private void fitLand() {
        int w = ContinentCartography.WIDTH, left = w - 1, right = 0, top = w - 1, bottom = 0;
        for (int z = 0; z < w; z++)
            for (int x = 0; x < w; x++)
                if (this.pixels[2 * (z * w + x)] >= ContinentCartography.ISLAND) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, z);
                    bottom = Math.max(bottom, z);
                }
        this.fittedZoom = Math.clamp(w / (double) (Math.max(right - left, bottom - top) + 32), MIN_ZOOM, 2.5);
        this.zoom = this.fittedZoom;
        this.u = (left + right + 1) / (2.0 * w);
        this.v = (top + bottom + 1) / (2.0 * w);
        this.constrain();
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
        this.directions = this.placeDirections();
        this.legendToggles.clear();
        int row = this.y0 + 16;
        for (Layer layer : Layer.values()) {
            this.legendToggles.add(this.addRenderableWidget(new LegendToggle(layer, row)));
            row += this.legendSpacing();
        }
        this.label =
                this.addRenderableWidget(
                        new EditBox(
                                this.font,
                                this.x0 + 3,
                                this.footer + 1,
                                Math.max(40, this.pageRight - this.x0 - 101),
                                12,
                                tr("pin")));
        this.label.setMaxLength(AtlasMarker.LABEL_LIMIT);
        this.label.setBordered(false);
        this.label.setTextColor(INK);
        this.label.setTextShadow(false);
        this.label.setVisible(this.editing);
        if (!this.uploaded) {
            long salt = ((long) this.sheet.centerX() << 32) ^ this.sheet.centerZ();
            this.minecraft
                    .getTextureManager()
                    .register(
                            TEXTURE,
                            new DynamicTexture(
                                    () -> "Continent atlas", AtlasInk.paint(this.pixels, salt)));
            this.uploaded = true;
        }
        this.visibleMarkers = null;
        this.visibleFootprints = null;
        this.placedLabels = null;
    }

    void update(List<AtlasMarker> updates) {
        boolean villagesChanged = false;
        for (AtlasMarker mark : updates) {
            boolean pin = mark.kind() == AtlasMarker.PIN;
            boolean village = mark.kind() == AtlasMarker.VILLAGE;
            boolean sect = !pin && !village && mark.kind() != AtlasMarker.COUNTY && !mark.isDistrict();
            long position = pin ? ((long) mark.x() << 32) | Integer.toUnsignedLong(mark.z()) : mark.root();
            Key key = new Key(position, mark.kind());
            if (village) {
                if (mark.removed()) villagesChanged |= this.villages.remove(mark.root()) != null;
                else if (mark.footprint().isPresent()) {
                    AtlasFootprint bounds = mark.footprint().get();
                    villagesChanged |= !bounds.equals(this.villages.put(mark.root(), bounds));
                }
            }
            if (mark.removed()) {
                if (this.markers.remove(key) != null && sect) this.recordedSects--;
            } else if (this.markers.put(key, mark) == null && sect) this.recordedSects++;
        }
        if (villagesChanged) this.roadCoverageDirty = true;
        this.visibleMarkers = null;
        this.visibleFootprints = null;
        this.placedLabels = null;
        for (LegendToggle toggle : this.legendToggles)
            if (toggle.layer == Layer.SECTS) toggle.setMessage(tr("sect_count", this.recordedSects));
    }

    void addRoads(List<AtlasRoad> entries) {
        this.roads.addAll(entries);
    }

    void updateRoadPreviews(List<RoadPreview> routes) {
        for (RoadPreview route : routes) {
            Edge edge = Edge.between(route.county(), route.destination());
            if (route.segments().isEmpty() && route.forecast().isEmpty()) {
                this.roadPreviews.remove(edge);
                this.roadCoverage.remove(edge);
                continue;
            }
            this.roadPreviews.put(edge, route);
            this.updateRoadCoverage(edge, route);
        }
    }

    private void updateRoadCoverage(Edge edge, RoadPreview route) {
        var paved = new LongOpenHashSet(route.pavedChunks());
        this.roadCoverage.put(edge, AtlasRoadCoverage.forDisplay(route.segments(), route.forecast(), route.pavedChunks(),
                route.surveyed(), this.villages.values(), chunk -> this.surveyedRoadChunks.contains(chunk) || paved.contains(chunk)));
    }

    void updateRoadChunks(List<Long> chunks) {
        if (this.surveyedRoadChunks.addAll(chunks)) this.roadCoverageDirty = true;
    }

    void setLoading(boolean loading) {
        if (this.loading && !loading) this.settlementView = null;
        if (!this.loading && loading) this.loadingTicks = 0;
        this.loading = loading;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("atlas.sect." + key, args);
    }

    void survey(int tile, byte[] samples) {
        if (tile >= 0 && tile < 256 && samples.length == 1024)
            this.surveys.put(tile, samples);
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
        g.text(this.font, this.fitText(this.title.getString(), numberX - this.x0 - 6), this.x0, this.y0 - 16, INK, false);
        g.text(this.font, number, numberX, this.y0 - 16, FADED, false);
        g.fill(this.x0, this.y0 - 3, this.pageRight, this.y0 - 2, 0xffad946c);
        double span = .5 / this.zoom;
        float u0 = (float) (this.u - span), u1 = (float) (this.u + span);
        float v0 = (float) (this.v - span), v1 = (float) (this.v + span);
        boolean hovering = !this.editing && !this.dragging && this.inside(mx, my);
        Direction target = hovering ? this.directionAt(mx, my) : null;
        AtlasMarker hit = hovering && target == null ? this.hit(mx, my) : null;
        int hoveredOwner = -1;
        if (hovering && target == null) {
            int owner = hit == null ? this.ownerAt(this.worldX(mx), this.worldZ(my)) : this.ownerAt(hit.x(), hit.z());
            if (this.domainName(owner) != null) hoveredOwner = owner;
        }
        int hoveredDomain = hoveredOwner < 0 ? -1 : hoveredOwner - ContinentCartography.FIRST_DOMAIN;
        g.blit(TEXTURE, this.x0, this.y0, this.x0 + this.side, this.y0 + this.side, u0, u1, v0, v1);
        if (hoveredOwner >= 0) {
            if (this.highlight == null) {
                this.highlight = new AtlasHighlight(this.pixels);
                this.minecraft.getTextureManager().register(HIGHLIGHT, this.highlight.texture());
            }
            this.highlight.select(hoveredOwner);
            g.blit(HIGHLIGHT, this.x0, this.y0, this.x0 + this.side, this.y0 + this.side, u0, u1, v0, v1);
        }
        g.outline(this.x0 - 1, this.y0 - 1, this.side + 2, this.side + 2, 0xff8c795c);
        g.enableScissor(this.x0, this.y0, this.x0 + this.side, this.y0 + this.side);
        this.borders.draw(g, this.x0, this.y0, this.side, this.u, this.v, this.zoom, hoveredOwner);
        this.drawFootprints(g, hit);
        if (this.roadsVisible()) this.drawRoads(g);
        this.drawLabels(g, hoveredDomain, hit);
        for (AtlasMarker m : this.visibleMarks()) {
            if (m.footprint().isPresent() && m.kind() != AtlasMarker.VILLAGE) continue;
            int x = this.screenX(m.x()), z = this.screenZ(m.z());
            if (m == hit) {
                int radius = m.kind() == AtlasMarker.VILLAGE || m.kind() == AtlasMarker.PIN || m.kind() == AtlasMarker.COUNTY ? 6 : 3 + m.displayKind();
                g.fill(x - radius, z - 6, x + radius + 1, z + 6, 0xfff9d995);
                g.outline(x - radius, z - 6, 2 * radius + 1, 12, 0xffa85029);
            }
            mark(g, x, z, m.displayKind(), m.estimated());
        }
        if (this.directionsVisible()) {
            for (Direction direction : this.directions)
                arrow(g, direction.x(), direction.y(), direction.rotation(), direction == target ? 10 : 8, .5f);
        }
        LocalPlayer p = this.minecraft.player;
        if (p != null && p.level().dimension().equals(this.sheet.id().dimension()) && SHOWN_LAYERS.contains(Layer.PLAYER)) {
            int px = this.screenX(p.getBlockX()), pz = this.screenZ(p.getBlockZ());
            if (this.inside(px, pz)) arrow(g, px, pz, facingRotation(p.getYRot()), 8, 0);
        }
        if (this.editing) mark(g, this.screenX(this.editX), this.screenZ(this.editZ), 0);
        g.disableScissor();

        this.legend(g, mx, my, hoveredDomain);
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
            this.control(
                    g,
                    this.pageRight - 47,
                    this.footer,
                    47,
                    tr(this.existing ? "delete" : "cancel").getString(),
                    mx,
                    my);
        } else
            g.text(
                    this.font,
                    this.font.plainSubstrByWidth(tr(this.pinsVisible() ? "controls" : "controls_no_pins")
                            .getString(), this.pageRight - this.x0),
                    this.x0,
                    this.footer + 1,
                    FADED,
                    false);
        super.extractRenderState(g, mx, my, delta);
        if (target != null) {
            AtlasNeighbor neighbor = target.neighbor();
            Component name = Component.literal(neighbor.name().localized(this.language));
            long distance = Math.round(Math.hypot(neighbor.dx(), neighbor.dz()));
            g.setTooltipForNextFrame(this.font, List.of(name, tr("direction_distance", distance)), Optional.empty(), mx, my, null);
        } else if (hit != null && hit.kind() != AtlasMarker.PIN)
            g.setTooltipForNextFrame(this.font, this.markerTooltip(hit), Optional.empty(), mx, my, null);
    }

    private boolean roadsVisible() {
        return SHOWN_LAYERS.contains(Layer.ROADS) && (this.shows(Element.ROADS) || this.shows(Element.PREDICTED_ROADS));
    }

    private boolean pinsVisible() {
        return SHOWN_LAYERS.contains(Layer.PINS) && this.shows(Element.PINS);
    }

    private boolean domainNamesVisible() {
        return SHOWN_LAYERS.contains(Layer.DOMAIN_NAMES) && this.shows(Element.DOMAIN_NAMES);
    }

    private boolean countyNamesEnabled() {
        return SHOWN_LAYERS.contains(Layer.COUNTIES) && SHOWN_LAYERS.contains(Layer.COUNTY_NAMES);
    }

    private boolean shows(Element element) {
        return element.zoom().shows(this.zoom, this.fittedZoom);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.loading) this.loadingTicks = (this.loadingTicks + 1) % (PLANNING_DOTS * PLANNING_DOT_TICKS);
        if (this.dragging || this.editing) return;
        int layers = 0;
        if (SHOWN_LAYERS.contains(Layer.SECTS))
            for (int tier = 1; tier <= 4; tier++) if (this.shows(Element.sect(tier))) layers |= 1 << (tier - 1);
        if (SHOWN_LAYERS.contains(Layer.COUNTIES) && this.shows(Element.PREDICTED_COUNTIES))
            layers |= AtlasSettlementViewC2SPayload.COUNTIES;
        if (SHOWN_LAYERS.contains(Layer.ROADS) && this.shows(Element.PREDICTED_ROADS))
            layers |= AtlasSettlementViewC2SPayload.ROADS;
        if (layers == 0) return;
        int half = Math.min(Math.min(131072, 2 * this.sheet.reach() + 2048),
                (int) Math.ceil(this.side * this.blocksPerPixel() / 2 / 512) * 512 + 512);
        int x = Math.floorDiv(this.worldX(this.x0 + this.side / 2.0), 512) * 512 + 256;
        int z = Math.floorDiv(this.worldZ(this.y0 + this.side / 2.0), 512) * 512 + 256;
        AtlasSettlementViewC2SPayload view = new AtlasSettlementViewC2SPayload(this.sheet.id(), x, z, half, layers);
        if (!view.equals(this.settlementView)) {
            this.settlementView = view;
            this.unchangedViewTicks = 0;
        } else if (++this.unchangedViewTicks == 8 && this.minecraft.getConnection() != null) {
            ClientPacketDistributor.sendToServer(view);
        }
    }

    private void drawFootprints(GuiGraphicsExtractor g, @Nullable AtlasMarker hovered) {
        for (ScreenFootprint area : this.visibleFootprints()) {
            int color = area.marker().kind() == AtlasMarker.COUNTY ? 0x995b39 : 0x566650;
            boolean active = area.marker() == hovered;
            area.shape().draw(g, color | (active ? 0x4c000000 : 0x26000000),
                    color | (active ? 0x8c000000 : 0x62000000));
        }
    }

    private List<ScreenFootprint> visibleFootprints() {
        if (this.visibleFootprints != null) return this.visibleFootprints;
        Map<Key, List<AtlasMarker>> groups = new LinkedHashMap<>();
        ArrayList<AtlasMarker> legacy = new ArrayList<>();
        for (AtlasMarker marker : this.markers.values()) {
            if (marker.kind() == AtlasMarker.VILLAGE || marker.footprint().isEmpty() || !this.showsMarker(marker))
                continue;
            if (marker.isDistrict() && marker.campusRoot().isEmpty()) {
                legacy.add(marker);
            } else {
                Key key = new Key(marker.campusRoot().orElse(marker.root()), marker.isDistrict() ? marker.displayKind() : marker.kind());
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(marker);
            }
        }
        // Existing saves can contain districts from a different generator layout. Recover their
        // connections from nearby surveyed rectangles when the original owner is unavailable.
        legacy.sort(Comparator.comparingLong(AtlasMarker::root));
        groups.entrySet().stream().filter(group -> group.getKey().kind() == 3 || group.getKey().kind() == 4)
                .sorted(Comparator.comparingLong(group -> group.getKey().position()))
                .forEach(group -> joinLegacyDistricts(group.getValue(), legacy));
        while (!legacy.isEmpty()) {
            AtlasMarker first = legacy.removeFirst();
            ArrayList<AtlasMarker> group = new ArrayList<>(List.of(first));
            joinLegacyDistricts(group, legacy);
            groups.put(new Key(first.root(), first.kind()), group);
        }
        ArrayList<ScreenFootprint> areas = new ArrayList<>();
        groups.forEach((key, group) -> {
            List<AtlasFootprint> bounds = group.stream().flatMap(marker -> marker.footprint().stream()).toList();
            ArrayList<AtlasFootprint> presentation = new ArrayList<>(bounds);
            for (int i = 0; i < bounds.size(); i++)
                for (int j = i + 1; j < bounds.size(); j++)
                    bounds.get(i).seamWith(bounds.get(j), DISTRICT_SEAM).ifPresent(presentation::add);
            List<Rectangle> rectangles = presentation.stream().map(this::projectFootprint).filter(rectangle ->
                    rectangle.x + rectangle.width > this.x0 && rectangle.y + rectangle.height > this.y0
                            && rectangle.x < this.x0 + this.side && rectangle.y < this.y0 + this.side).toList();
            if (rectangles.isEmpty()) return;
            AtlasMarker anchor = this.markers.get(key);
            if (anchor == null || anchor.estimated()) anchor = group.getFirst();
            areas.add(new ScreenFootprint(anchor, new FootprintShape(rectangles)));
        });
        this.visibleFootprints = areas;
        return this.visibleFootprints;
    }

    private static void joinLegacyDistricts(List<AtlasMarker> group, List<AtlasMarker> legacy) {
        for (int i = 0; i < group.size() && !legacy.isEmpty(); i++) {
            AtlasMarker marker = group.get(i);
            Iterator<AtlasMarker> adjacent = legacy.iterator();
            while (adjacent.hasNext()) {
                AtlasMarker candidate = adjacent.next();
                if (candidate.displayKind() != marker.displayKind()
                        || !marker.footprint().orElseThrow().near(candidate.footprint().orElseThrow(), DISTRICT_SEAM))
                    continue;
                group.add(candidate);
                adjacent.remove();
            }
        }
    }

    private Rectangle projectFootprint(AtlasFootprint box) {
        int left = this.screenX(box.minX()), top = this.screenZ(box.minZ());
        int right = Math.max(left + 2, this.screenX(box.maxX() + 1));
        int bottom = Math.max(top + 2, this.screenZ(box.maxZ() + 1));
        return new Rectangle(left, top, right - left, bottom - top);
    }

    private double blocksPerPixel() {
        return 2.0 * this.sheet.reach() / (this.side * this.zoom);
    }

    private void drawRoads(GuiGraphicsExtractor g) {
        if (this.roadCoverageDirty) {
            this.roadPreviews.forEach(this::updateRoadCoverage);
            this.roadCoverageDirty = false;
        }
        int left = this.worldX(this.x0), right = this.worldX(this.x0 + this.side);
        int top = this.worldZ(this.y0), bottom = this.worldZ(this.y0 + this.side);
        if (this.shows(Element.PREDICTED_ROADS))
            for (var coverage : this.roadCoverage.values())
                this.drawRoute(g, coverage.unpaved(), left, right, top, bottom, 0x80995b32);
        if (this.shows(Element.ROADS)) {
            for (var coverage : this.roadCoverage.values()) {
                this.drawRoute(g, coverage.paved(), left, right, top, bottom, ROAD_INK);
                this.drawRoute(g, coverage.ferries(), left, right, top, bottom, ROAD_INK);
            }
            this.drawRoads(g, this.roads, left, right, top, bottom, ROAD_INK);
        }
    }

    private void drawRoute(GuiGraphicsExtractor g, List<AtlasRoadSegment> segments, int left, int right, int top, int bottom, int ink) {
        Matrix3x2fStack pose = g.pose();
        AtlasRoadSegment previous = null;
        int phase = 0;
        for (AtlasRoadSegment segment : segments) {
            boolean outside = Math.max(segment.fromX(), segment.toX()) < left || Math.min(segment.fromX(), segment.toX()) > right
                    || Math.max(segment.fromZ(), segment.toZ()) < top || Math.min(segment.fromZ(), segment.toZ()) > bottom;
            if (previous == null || !previous.ferry() || previous.toX() != segment.fromX() || previous.toZ() != segment.fromZ())
                phase = 0;
            previous = segment;
            if (outside && !segment.ferry()) continue;
            int x = this.screenX(segment.fromX()), z = this.screenZ(segment.fromZ());
            int dx = this.screenX(segment.toX()) - x, dz = this.screenZ(segment.toZ()) - z;
            float length = (float) Math.hypot(dx, dz);
            int dashStart = -phase;
            int pixels = Math.round(length);
            if (segment.ferry()) phase = (phase + pixels) % 7;
            if (outside || segment.ferry() && pixels == 0) continue;
            pose.pushMatrix();
            pose.translate(x + 0.5f, z + 0.5f).rotate((float) Math.atan2(dz, dx));
            pose.translate(-0.5f, -0.5f);
            if (segment.ferry()) {
                for (int offset = dashStart; offset < pixels; offset += 7) {
                    int start = Math.max(0, offset), end = Math.min(offset + 4, pixels);
                    if (end > start) g.fill(start, 0, end, 1, ink);
                }
            } else {
                pose.scale(length + 1, 1);
                g.fill(0, 0, 1, 1, ink);
            }
            pose.popMatrix();
        }
    }

    private void drawRoads(GuiGraphicsExtractor g, Collection<AtlasRoad> entries, int left, int right, int top, int bottom, int ink) {
        for (AtlasRoad road : entries) {
            if (road.maxX() < left || road.minX() > right || road.maxZ() < top || road.minZ() > bottom) continue;
            int x0 = this.screenX(road.minX()), x1 = this.screenX(road.maxX() + 1);
            int z0 = this.screenZ(road.minZ()), z1 = this.screenZ(road.maxZ() + 1);
            g.fill(x0, z0, Math.max(x0 + 1, x1), Math.max(z0 + 1, z1), ink);
        }
    }

    private List<Direction> placeDirections() {
        ArrayList<Direction> placed = new ArrayList<>();
        for (AtlasNeighbor neighbor : this.sheet.neighbors()) {
            int dx = neighbor.dx(), dz = neighbor.dz();
            double edge = Math.max(Math.abs(dx), Math.abs(dz));
            double radius = this.side / 2.0 - 12;
            // Keep the arrow's bearing if two destinations project to the same part of the rim.
            while (radius >= this.side / 4.0) {
                int x = this.x0 + (int) Math.round(this.side / 2.0 + dx / edge * radius);
                int y = this.y0 + (int) Math.round(this.side / 2.0 + dz / edge * radius);
                if (x < this.x0 + 23 && y < this.y0 + 24
                        || placed.stream().anyMatch(p -> Math.hypot(x - p.x(), y - p.y()) < 16)) {
                    radius -= 16;
                    continue;
                }
                placed.add(new Direction(neighbor, x, y, (float) Math.atan2(dx, -dz)));
                break;
            }
        }
        return List.copyOf(placed);
    }

    private boolean directionsVisible() {
        return SHOWN_LAYERS.contains(Layer.DIRECTIONS) && this.zoom == MIN_ZOOM;
    }

    private @Nullable Direction directionAt(int x, int y) {
        if (!this.directionsVisible()) return null;
        for (Direction direction : this.directions) {
            if (Math.abs(x - direction.x()) < 8 && Math.abs(y - direction.y()) < 8)
                return direction;
        }
        return null;
    }

    private static float facingRotation(float yaw) {
        // The texture points north. Minecraft yaw starts at south and increases towards west.
        return (float) Math.toRadians(yaw + 180);
    }

    private static void arrow(GuiGraphicsExtractor g, int x, int y, float rotation, int radius, float textureU) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.rotate(rotation);
        g.blit(ARROWS, -radius, -radius, radius, radius, textureU, textureU + .5f, 0, 1);
        pose.popMatrix();
    }

    private List<Component> markerTooltip(AtlasMarker mark) {
        Component coords = Component.literal(mark.x() + ", " + mark.z());
        if (mark.kind() == AtlasMarker.VILLAGE)
            return List.of(mark.name().<Component>map(name -> Component.literal(name.localized(this.language))).orElseGet(() -> tr("village")), coords);
        boolean county = mark.kind() == AtlasMarker.COUNTY;
        Component type = tr(county ? "county" : mark.fallback() ? "sect_retreat" : "sect." + mark.displayKind());
        Component scale = mark.estimated() ? Component.literal("* ").append(type) : type;
        ArrayList<Component> lines = new ArrayList<>(3);
        if (county ? this.countyNamesEnabled() : SHOWN_LAYERS.contains(Layer.SECT_NAMES))
            mark.name().ifPresent(name -> lines.add(Component.literal(name.localized(this.language))));
        lines.add(scale);
        lines.add(coords);
        return lines;
    }

    private int ownerAt(int x, int z) {
        int px = this.pixel(x, this.sheet.centerX()), pz = this.pixel(z, this.sheet.centerZ());
        return this.pixels[2 * (pz * ContinentCartography.WIDTH + px)];
    }

    private @Nullable AtlasName domainName(int owner) {
        int index = owner - ContinentCartography.FIRST_DOMAIN;
        return index >= 0 && index < this.sheet.domains().size() ? this.sheet.domains().get(index) : null;
    }

    private void drawLabels(GuiGraphicsExtractor g, int domain, @Nullable AtlasMarker hovered) {
        if (this.placedLabels == null) this.placedLabels = this.placeLabels();
        for (MapLabelLayout.Label label : this.placedLabels) {
            int x = label.x(), y = label.y();
            boolean active =
                    label.marker() == null ? domain == label.domain() : hovered == label.marker();
            g.fill(x - 2, y - 1, x + label.width() + 2, y + 9, active ? 0xfffae1a4 : 0xc8f5e8c3);
            if (active) g.outline(x - 2, y - 1, label.width() + 4, 10, 0xffb06337);
            g.text(
                    this.font,
                    label.text(),
                    x,
                    y,
                    active ? 0xff7d371f : label.domain() >= 0 ? INK : 0xff65412f,
                    false);
        }
    }

    private List<MapLabelLayout.Label> placeLabels() {
        MapLabelLayout layout = new MapLabelLayout(this.font, this.x0, this.y0, this.side);
        List<AtlasMarker> marks = this.visibleMarks();
        for (AtlasMarker mark : marks) {
            int x = this.screenX(mark.x()), z = this.screenZ(mark.z());
            int radius = mark.kind() == AtlasMarker.PIN || mark.kind() == AtlasMarker.VILLAGE ? 4 : mark.kind() == AtlasMarker.COUNTY ? 5 : 2 + mark.displayKind();
            layout.reserveIcon(x, z, radius);
        }
        for (AtlasMarker mark : marks) {
            if (mark.kind() == AtlasMarker.PIN)
                layout.marker(
                        mark,
                        this.fitText(mark.label(), this.side / 2),
                        this.screenX(mark.x()),
                        this.screenZ(mark.z()));
            else if (mark.kind() == AtlasMarker.COUNTY && this.countyNamesEnabled() && this.shows(Element.COUNTY_NAMES)) {
                String name = mark.name().map(value -> value.localized(this.language)).orElseGet(() -> tr("county").getString());
                layout.sideMarker(mark, this.fitText(name, this.side / 2), this.screenX(mark.x()), this.screenZ(mark.z()));
            } else if (mark.kind() == AtlasMarker.VILLAGE && this.shows(Element.VILLAGE_NAMES))
                mark.name().ifPresent(name -> layout.sideMarker(mark, this.fitText(name.localized(this.language), this.side / 2),
                        this.screenX(mark.x()), this.screenZ(mark.z())));
        }
        if (this.domainNamesVisible()) this.placeDomainLabels(layout);
        if (SHOWN_LAYERS.contains(Layer.SECT_NAMES) && this.shows(Element.SECT_NAMES))
            this.placeSectLabels(layout, marks);
        return layout.labels();
    }

    private void placeDomainLabels(MapLabelLayout layout) {
        double pixelsPerCell = (this.side * this.zoom) / ContinentCartography.WIDTH;
        int centralDomain = -1;
        boolean centralAnchorVisible = false;
        if (this.zoom > 3) {
            int cx = this.pixel(this.worldX(this.x0 + this.side / 2), this.sheet.centerX());
            int cz = this.pixel(this.worldZ(this.y0 + this.side / 2), this.sheet.centerZ());
            centralDomain =
                    this.pixels[2 * (cz * ContinentCartography.WIDTH + cx)]
                            - ContinentCartography.FIRST_DOMAIN;
        }
        for (MapLabelLayout.Domain domain : this.domainAnchors) {
            String name = this.sheet.domains().get(domain.index()).localized(this.language);
            if (Math.sqrt(domain.area()) * pixelsPerCell < Math.max(17, this.font.width(name) * .7))
                continue;
            int x =
                    this.screenX(
                            this.sheet.centerX()
                                    + ContinentCartography.offset(domain.x(), this.sheet.reach()));
            int y =
                    this.screenZ(
                            this.sheet.centerZ()
                                    + ContinentCartography.offset(domain.z(), this.sheet.reach()));
            if (!this.inside(x, y)) continue;
            layout.domain(domain.index(), this.fitText(name, this.side / 2), x, y);
            if (domain.index() == centralDomain) centralAnchorVisible = true;
        }
        if (!centralAnchorVisible && centralDomain >= 0 && centralDomain < this.sheet.domains().size()) {
            String name = this.sheet.domains().get(centralDomain).localized(this.language);
            layout.domain(centralDomain, this.fitText(name, this.side / 2), this.x0 + this.side / 2, this.y0 + this.side / 2);
        }
    }

    private void placeSectLabels(MapLabelLayout layout, List<AtlasMarker> marks) {
        for (int tier = 4; tier >= 1; tier--) {
            for (AtlasMarker mark : marks) {
                if (mark.displayKind() != tier || mark.name().isEmpty()) continue;
                String name = mark.name().get().localized(this.language);
                layout.marker(mark, this.fitText(name, this.side / 2), this.screenX(mark.x()), this.screenZ(mark.z()));
            }
        }
    }

    private String fitText(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }

    private final class SettingsButton extends Button {
        private SettingsButton() {
            super(ContinentMapScreen.this.pageRight - SETTINGS_SIZE, ContinentMapScreen.this.y0 - 22,
                    SETTINGS_SIZE, SETTINGS_SIZE, tr("settings.button"), button -> ContinentMapScreen.this.openSettings(),
                    DEFAULT_NARRATION);
            this.setTooltip(Tooltip.create(this.getMessage()));
        }

        @Override
        protected void extractContents(@NonNull GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = this.getX(), y = this.getY();
            int inset = (SETTINGS_SIZE - SETTINGS_ICON_SIZE) / 2;
            g.fill(x, y, x + SETTINGS_SIZE, y + SETTINGS_SIZE, this.isHoveredOrFocused() && this.active ? 0xffc7b188 : 0xffdfcea7);
            g.outline(x, y, SETTINGS_SIZE, SETTINGS_SIZE, this.isFocused() ? INK : 0xffa78c65);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, SETTINGS_ICON, x + inset, y + inset, SETTINGS_ICON_SIZE, SETTINGS_ICON_SIZE,
                    this.active ? 1.0f : 0.45f);
        }
    }

    private final class LegendToggle extends AbstractButton {
        private final Layer layer;

        private LegendToggle(Layer layer, int row) {
            super(ContinentMapScreen.this.rail, row, ContinentMapScreen.this.pageRight - ContinentMapScreen.this.rail, ContinentMapScreen.this.legendSpacing(), switch (layer) {
                case SECTS -> tr("sect_count", ContinentMapScreen.this.recordedSects);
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
            if (!SHOWN_LAYERS.remove(this.layer)) SHOWN_LAYERS.add(this.layer);
            ContinentMapScreen.this.visibleMarkers = null;
            ContinentMapScreen.this.visibleFootprints = null;
            ContinentMapScreen.this.placedLabels = null;
        }

        @Override
        protected void extractContents(@NonNull GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = this.getX(), y = this.getY();
            int iconY = y + Math.min(5, this.getHeight() / 2);
            boolean shown = SHOWN_LAYERS.contains(this.layer);
            int color = shown ? INK : HIDDEN;
            if (this.isHoveredOrFocused()) g.fill(x - 2, y, x + this.getWidth(), y + this.getHeight(), 0xffdfcea7);
            switch (this.layer) {
                case SECTS -> drawMark(g, x + 4, iconY, 3, false, color);
                case PINS -> drawMark(g, x + 4, iconY, 0, false, shown ? RED : HIDDEN);
                case DOMAIN_NAMES, SECT_NAMES, COUNTY_NAMES ->
                        g.text(ContinentMapScreen.this.font, "A", x + 1, y + 1, color, false);
                case DIRECTIONS -> g.text(ContinentMapScreen.this.font, "↑", x + 1, y + 1, color, false);
                case PLAYER ->
                        g.text(ContinentMapScreen.this.font, "▲", x + 1, y + 1, shown ? 0xff1d625c : HIDDEN, false);
                case COUNTIES -> drawMark(g, x + 4, iconY, AtlasMarker.COUNTY, false, shown ? COUNTY_INK : HIDDEN);
                case VILLAGES -> drawMark(g, x + 4, iconY, AtlasMarker.VILLAGE, false, shown ? VILLAGE_INK : HIDDEN);
                case ROADS -> g.fill(x, iconY, x + 9, iconY + 1, shown ? ROAD_INK : HIDDEN);
            }
            g.text(ContinentMapScreen.this.font, ContinentMapScreen.this.fitText(this.getMessage().getString(), this.getWidth() - 12), x + 12, y + 1, color, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, tr(SHOWN_LAYERS.contains(this.layer) ? "layer_shown" : "layer_hidden", this.getMessage()));
            output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
        }
    }

    private void legend(GuiGraphicsExtractor g, int mx, int my, int hoveredDomain) {
        if (this.loading) this.drawPlanningStatus(g);
        else g.text(this.font, tr("legend"), this.rail, this.y0 + 4, INK, false);
        int terrainBottom = this.zoomY() - DETAILS_HEIGHT;
        if (this.inside(mx, my) && this.showsPlaceDetails())
            terrainBottom = this.drawPlaceDetails(g, this.worldX(mx), this.worldZ(my), hoveredDomain);
        if (this.terrainLegendY() + this.legendSpacing() <= this.zoomY())
            this.drawTerrainLegend(g, mx, my,
                    this.terrainLegendY() + (AtlasInk.LAND.length + 1) * TERRAIN_ROW_HEIGHT > terrainBottom);
        g.text(this.font, "N", this.x0 + 7, this.y0 + 4, INK, false);
        int ax = this.x0 + 9, ay = this.y0 + 16;
        g.fill(ax, ay - 3, ax + 1, ay + 5, INK);
        g.fill(ax - 1, ay - 1, ax + 2, ay + 1, INK);
    }

    private int drawPlaceDetails(GuiGraphicsExtractor g, int x, int z, int hoveredDomain) {
        int px = this.pixel(x, this.sheet.centerX()), pz = this.pixel(z, this.sheet.centerZ());
        int at = 2 * (pz * ContinentCartography.WIDTH + px);
        int owner = this.pixels[at];
        int width = this.pageRight - this.rail, coordsY = this.zoomY() - 11;
        AtlasName domain = this.domainName(owner);
        List<FormattedCharSequence> lines = List.of();
        if (domain == null || this.domainNamesVisible()) {
            Component name = domain == null
                    ? tr(switch (owner) {
                case ContinentCartography.ISLAND -> "island";
                case ContinentCartography.SHELF -> "shelf";
                default -> (this.pixels[at + 1] & ContinentCartography.FAR_SEA) != 0 ? "far_sea" : "ocean";
            })
                    : Component.literal(domain.localized(this.language));
            lines = this.font.split(name, width);
        }
        int nameHeight = Math.max(1, lines.size()) * TERRAIN_ROW_HEIGHT;
        int nameSpace = coordsY - this.terrainLegendY() - 2 * TERRAIN_ROW_HEIGHT - 1;
        float scale = Math.min(1, nameSpace / (float) nameHeight);
        int nameY = coordsY - Math.round(nameHeight * scale);
        if (!lines.isEmpty()) {
            int color = domain != null && owner - ContinentCartography.FIRST_DOMAIN == hoveredDomain ? RED : INK;
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(this.rail, nameY).scale(scale);
            for (int i = 0; i < lines.size(); i++)
                g.text(this.font, lines.get(i), 0, i * TERRAIN_ROW_HEIGHT, color, false);
            pose.popMatrix();
        }
        byte[] tile = this.surveys.get((pz / 32) * 16 + px / 32);
        int biome = tile == null ? 0 : tile[(pz % 32) * 32 + px % 32];
        if (biome > 0 && biome <= this.sheet.biomes().size()) {
            Identifier id = this.sheet.biomes().get(biome - 1);
            String name = Component.translatableWithFallback(id.toLanguageKey("biome"), id.toString()).getString();
            g.text(this.font, this.fitText(name, width), this.rail, nameY - TERRAIN_ROW_HEIGHT, INK, false);
        }
        g.text(this.font, this.font.plainSubstrByWidth(x + ", " + z, width), this.rail, coordsY, FADED, false);
        return nameY - TERRAIN_ROW_HEIGHT - 1;
    }

    private void drawPlanningStatus(GuiGraphicsExtractor g) {
        Component status = tr("loading");
        int textWidth = this.font.width(status);
        int dotWidth = this.font.width(".");
        float scale = Math.min(1, (this.pageRight - this.rail) / (float) (textWidth + PLANNING_DOTS * dotWidth));
        var pose = g.pose();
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
                g.text(this.font, this.fitText(text.getString(), this.pageRight - this.rail - 12), x + 12, y, INK, false);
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

    private int pixel(int coord, int center) {
        return Math.clamp(
                (int) Math.floor(this.normal(coord, center) * ContinentCartography.WIDTH),
                0,
                ContinentCartography.WIDTH - 1);
    }

    private void scale(GuiGraphicsExtractor g) {
        double perPixel = 2.0 * this.sheet.reach() / (this.side * this.zoom),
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

    private static void mark(GuiGraphicsExtractor g, int x, int y, int kind) {
        mark(g, x, y, kind, false);
    }

    private static void mark(GuiGraphicsExtractor g, int x, int y, int kind, boolean estimated) {
        drawMark(g, x, y, kind, estimated, kind == 0 ? RED : kind == AtlasMarker.COUNTY
                ? estimated ? 0xffae795a : COUNTY_INK : kind == AtlasMarker.VILLAGE ? VILLAGE_INK : estimated ? 0xff8c6a46 : INK);
    }

    private static void drawMark(GuiGraphicsExtractor g, int x, int y, int kind, boolean estimated, int ink) {
        if (kind == 0) {
            g.fill(x - 2, y - 4, x + 3, y - 1, ink);
            g.fill(x - 1, y - 1, x + 2, y + 1, ink);
            g.fill(x, y + 1, x + 1, y + 2, ink);
        } else if (kind == AtlasMarker.COUNTY) {
            g.fill(x - 4, y - 2, x + 5, y + 4, ink);
            g.fill(x - 4, y - 4, x - 2, y - 2, ink);
            g.fill(x - 1, y - 4, x + 2, y - 2, ink);
            g.fill(x + 3, y - 4, x + 5, y - 2, ink);
            g.fill(x, y + 1, x + 1, y + 4, 0xfff5e4bd);
        } else if (kind == AtlasMarker.VILLAGE) {
            g.fill(x - 2, y, x + 3, y + 4, ink);
            g.fill(x - 3, y - 1, x + 4, y, ink);
            g.fill(x - 2, y - 2, x + 3, y - 1, ink);
            g.fill(x - 1, y - 3, x + 2, y - 2, ink);
            g.fill(x, y + 2, x + 1, y + 4, 0xfff5e4bd);
        } else {
            int w = 1 + kind;
            g.fill(x - w, y - 1, x + w + 1, y, ink);
            g.fill(x - w + 1, y - 2, x + w, y - 1, ink);
            g.fill(x, y - 3, x + 1, y - 2, ink);
            g.fill(x - w + 1, y, x - w + 2, y + 3, ink);
            g.fill(x + w - 1, y, x + w, y + 3, ink);
            if (!estimated) g.fill(x - w, y + 3, x + w + 1, y + 4, ink);
        }
    }

    private List<AtlasMarker> visibleMarks() {
        if (this.visibleMarkers != null) return this.visibleMarkers;
        ArrayList<AtlasMarker> pins = new ArrayList<>();
        ArrayList<PlacedMarker> candidates = new ArrayList<>();
        for (AtlasMarker m : this.markers.values()) {
            if (m.isDistrict() || !this.showsMarker(m)) continue;
            boolean pin = m.kind() == AtlasMarker.PIN;
            boolean county = m.kind() == AtlasMarker.COUNTY;
            int x = this.screenX(m.x()), z = this.screenZ(m.z());
            if (!this.inside(x, z)) continue;
            if (pin) pins.add(m);
            else candidates.add(new PlacedMarker(m, x, z, county ? 8 : 6));
        }
        candidates.sort(Comparator.comparing((PlacedMarker pos) -> pos.marker().estimated())
                .thenComparingInt(pos -> pos.marker().kind() == AtlasMarker.VILLAGE ? 0 : -pos.marker().displayKind())
                .thenComparingLong(pos -> pos.marker().root()));
        List<PlacedMarker> placed = new ArrayList<>();
        for (PlacedMarker candidate : candidates) {
            if (placed.stream().anyMatch(other -> {
                int separation = candidate.clearance() + other.clearance();
                return Math.abs(candidate.x() - other.x()) < separation && Math.abs(candidate.y() - other.y()) < separation;
            })) continue;
            placed.add(candidate);
        }
        this.visibleMarkers = new ArrayList<>(placed.stream().map(PlacedMarker::marker).toList());
        this.visibleMarkers.addAll(pins);
        return this.visibleMarkers;
    }

    private boolean showsMarker(AtlasMarker marker) {
        if (marker.kind() == AtlasMarker.PIN) return this.pinsVisible();
        if (marker.kind() == AtlasMarker.COUNTY)
            return SHOWN_LAYERS.contains(Layer.COUNTIES) && this.shows(marker.estimated() ? Element.PREDICTED_COUNTIES : Element.COUNTIES);
        if (marker.kind() == AtlasMarker.VILLAGE)
            return SHOWN_LAYERS.contains(Layer.VILLAGES) && this.shows(Element.VILLAGES);
        return SHOWN_LAYERS.contains(Layer.SECTS) && this.shows(Element.sect(marker.displayKind()));
    }

    private AtlasMarker hit(double x, double y) {
        AtlasMarker best = null;
        double nearest = 30;
        for (AtlasMarker m : this.visibleMarks()) {
            if (m.footprint().isPresent() && m.kind() != AtlasMarker.VILLAGE) continue;
            double dx = x - this.screenX(m.x()), dz = y - this.screenZ(m.z()), d = dx * dx + dz * dz;
            if (d <= nearest) {
                nearest = d;
                best = m;
            }
        }
        if (best != null) return best;
        nearest = Double.POSITIVE_INFINITY;
        for (ScreenFootprint area : this.visibleFootprints()) {
            if (!area.contains(x, y)) continue;
            AtlasMarker marker = area.marker();
            double dx = x - this.screenX(marker.x()), dz = y - this.screenZ(marker.z()), distance = dx * dx + dz * dz;
            if (distance < nearest) {
                nearest = distance;
                best = marker;
            }
        }
        return best;
    }

    private int zoomY() {
        return this.y0 + this.side - 32;
    }

    private boolean showsZoomControls() {
        return this.terrainLegendY() <= this.zoomY();
    }

    private boolean inside(double x, double y) {
        return x >= this.x0 && x < this.x0 + this.side && y >= this.y0 && y < this.y0 + this.side;
    }

    private double normal(int x, int center) {
        return .5 + (x - (double) center) / (2 * this.sheet.reach());
    }

    private int screenX(int x) {
        return this.x0 + (int) Math.round((.5 + (this.normal(x, this.sheet.centerX()) - this.u) * this.zoom) * this.side);
    }

    private int screenZ(int z) {
        return this.y0 + (int) Math.round((.5 + (this.normal(z, this.sheet.centerZ()) - this.v) * this.zoom) * this.side);
    }

    private int worldX(double x) {
        return this.sheet.centerX()
                + (int) Math.round((this.u - .5 + ((x - this.x0) / this.side - .5) / this.zoom) * 2 * this.sheet.reach());
    }

    private int worldZ(double y) {
        return this.sheet.centerZ()
                + (int) Math.round((this.v - .5 + ((y - this.y0) / this.side - .5) / this.zoom) * 2 * this.sheet.reach());
    }

    private void constrain() {
        double half = .5 / this.zoom;
        this.u = Math.clamp(this.u, half, 1 - half);
        this.v = Math.clamp(this.v, half, 1 - half);
        this.visibleMarkers = null;
        this.visibleFootprints = null;
        this.placedLabels = null;
    }

    private void changeZoom(double x, double y, double steps) {
        double before = this.zoom;
        this.zoom = Math.clamp(this.zoom * Math.pow(1.5, steps), MIN_ZOOM, MAX_ZOOM);
        this.u += ((x - this.x0) / this.side - .5) * (1 / before - 1 / this.zoom);
        this.v += ((y - this.y0) / this.side - .5) * (1 / before - 1 / this.zoom);
        this.constrain();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!this.inside(x, y) || this.editing) return false;
        this.changeZoom(x, y, vertical);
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
            if (x >= this.rail + 40) this.fitLand();
            else this.changeZoom(this.x0 + this.side * .5, this.y0 + this.side * .5, x >= this.rail + 20 ? 1 : -1);
            return true;
        }
        if (!this.inside(x, y)) return super.mouseClicked(event, twice);
        this.setFocused(null);
        if (event.button() == 1) {
            if (!this.pinsVisible()) return false;
            AtlasMarker m = this.hit(x, y);
            this.existing = m != null && m.kind() == 0;
            this.editX = this.existing ? m.x() : this.worldX(x);
            this.editZ = this.existing ? m.z() : this.worldZ(y);
            this.label.setValue(this.existing ? m.label() : "");
            this.label.setHint(tr("pin_name"));
            this.editing = true;
            this.settingsButton.active = false;
            this.label.setVisible(true);
            this.setFocused(this.label);
            return true;
        }
        this.dragging = event.button() == 0;
        return this.dragging;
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
        this.dragging = false;
        return super.mouseReleased(event);
    }

    private void submit(boolean delete) {
        String text = this.label.getValue().strip();
        if (!delete && text.isEmpty()) return;
        ClientPacketDistributor.sendToServer(
                new AtlasEditC2SPayload(this.sheet.id(), this.editX, this.editZ, delete ? "" : text));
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
        this.dragging = false;
        this.settingsOpen = true;
        this.minecraft.setScreen(new AtlasSettingsScreen(this, this.minecraft.options));
    }

    void returnFromSettings() {
        this.settingsOpen = false;
        this.constrain();
    }

    void closeAtlas() {
        if (this.stack != null) {
            ItemStack stack = this.minecraft.player == null ? this.stack
                    : AtlasClient.namedStack(this.minecraft.player.getInventory(), this.stackSlot, this.stack, this.sheet);
            VIEWS.put(stack, new View(this.sheet.id(), this.u, this.v, this.zoom));
        }
        if (this.highlight != null) {
            this.minecraft.getTextureManager().release(HIGHLIGHT);
            this.highlight = null;
        }
        if (this.uploaded) {
            this.minecraft.getTextureManager().release(TEXTURE);
            this.uploaded = false;
        }
        if (this.minecraft.getConnection() != null)
            ClientPacketDistributor.sendToServer(new AtlasCloseC2SPayload(this.sheet.id()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
