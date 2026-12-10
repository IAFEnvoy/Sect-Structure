package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.*;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasBiomeSurvey;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.Element;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.Nullable;

import java.awt.*;
import java.util.*;
import java.util.List;

import static com.iafenvoy.mxt.sect.config.AtlasDisplaySettings.MAX_ZOOM;

final class MapWidget {
    enum Layer {SECTS, PINS, DOMAIN_NAMES, SECT_NAMES, DIRECTIONS, PLAYER, COUNTIES, COUNTY_NAMES, VILLAGES, ROADS}

    record View(ContinentId id, double u, double v, double zoom) {
    }

    record Hover(int domain, List<Component> tooltip) {
    }

    record PlaceDetails(@Nullable Component name, @Nullable Identifier biome, boolean highlighted) {
    }

    private record Key(long position, int kind) {
    }

    private record PlacedMarker(AtlasMarker marker, int x, int y, int clearance) implements Comparable<PlacedMarker> {
        @Override
        public int compareTo(PlacedMarker other) {
            int order = Boolean.compare(this.marker.estimated(), other.marker.estimated());
            if (order != 0) return order;
            order = Integer.compare(this.priority(), other.priority());
            return order != 0 ? order : Long.compare(this.marker.root(), other.marker.root());
        }

        private int priority() {
            return this.marker.kind() == AtlasMarker.VILLAGE ? 0 : -this.marker.displayKind();
        }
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

    static final int INK = 0xff493b2b, RED = 0xff9c4434;
    static final int COUNTY_INK = 0xff813e2d, VILLAGE_INK = 0xff795731, ROAD_INK = 0xff995b32;
    private static final int DISTRICT_SEAM = 32;
    private static final double MIN_ZOOM = 1;
    private static final Identifier TEXTURE = Sect.id("dynamic/continent_sheet"),
            HIGHLIGHT = Sect.id("dynamic/continent_highlight"),
            ARROWS = Sect.id("textures/gui/atlas_arrows.png");
    private static final EnumSet<Layer> SHOWN_LAYERS = EnumSet.allOf(Layer.class);

    private final Minecraft minecraft = Minecraft.getInstance();
    private final AtlasSheet sheet;
    private final byte[] pixels;
    private final String language;
    private final List<MapLabelLayout.Domain> domainAnchors;
    private final AtlasBorders borders;
    private @Nullable AtlasHighlight highlight;
    private @Nullable List<MapLabelLayout.Label> placedLabels;
    private int x0, y0, side;
    private double fittedZoom = MIN_ZOOM, zoom = MIN_ZOOM, u = .5, v = .5;
    private boolean uploaded, dragging;

    private record ScreenFootprint(AtlasMarker marker, FootprintShape shape) {
        boolean contains(double x, double z) {
            return this.shape.contains(x, z);
        }
    }

    MapWidget(AtlasSheet sheet, byte[] pixels, String language, @Nullable View view) {
        this.sheet = sheet;
        this.pixels = AtlasInk.smoothDomainPixels(pixels);
        this.language = language;
        this.domainAnchors = MapLabelLayout.domains(this.pixels, sheet.domains().size());
        this.borders = new AtlasBorders(this.pixels);
        this.fitLand();
        if (view != null && view.id().equals(sheet.id())) {
            this.u = view.u();
            this.v = view.v();
            this.zoom = view.zoom();
            this.constrain();
        }
    }

    void setBounds(int x, int y, int size) {
        this.x0 = x;
        this.y0 = y;
        this.side = size;
        this.directions = this.placeDirections();
        if (!this.uploaded) {
            long salt = ((long) this.sheet.centerX() << 32) ^ this.sheet.centerZ();
            this.minecraft.getTextureManager().register(TEXTURE, new DynamicTexture(() -> "Continent atlas", AtlasInk.paint(this.pixels, salt)));
            this.uploaded = true;
        }
        this.invalidateLayout();
    }

    View view() {
        return new View(this.sheet.id(), this.u, this.v, this.zoom);
    }

    boolean layerVisible(Layer layer) {
        return SHOWN_LAYERS.contains(layer);
    }

    void toggleLayer(Layer layer) {
        if (!SHOWN_LAYERS.remove(layer)) SHOWN_LAYERS.add(layer);
        this.invalidateLayout();
    }

    int sectCount() {
        return this.recordedSects;
    }

    void invalidateLayout() {
        this.visibleMarkers = null;
        this.visibleFootprints = null;
        this.placedLabels = null;
    }

    boolean dragging() {
        return this.dragging;
    }

    void setDragging(boolean dragging) {
        this.dragging = dragging;
    }

    void drag(double dx, double dy) {
        this.u -= dx / (this.side * this.zoom);
        this.v -= dy / (this.side * this.zoom);
        this.constrain();
    }

    void fitLand() {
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
        this.invalidateLayout();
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
        LongOpenHashSet paved = new LongOpenHashSet(route.pavedChunks());
        this.roadCoverage.put(edge, AtlasRoadCoverage.forDisplay(route.segments(), route.forecast(),
                this.villages.values(), chunk -> this.surveyedRoadChunks.contains(chunk) || paved.contains(chunk)));
    }

    void updateRoadChunks(List<Long> chunks) {
        if (this.surveyedRoadChunks.addAll(chunks)) this.roadCoverageDirty = true;
    }

    void survey(int tile, byte[] samples) {
        if (tile >= 0 && tile < AtlasBiomeSurvey.TILES * AtlasBiomeSurvey.TILES
                && samples.length == AtlasBiomeSurvey.SIDE * AtlasBiomeSurvey.SIDE)
            this.surveys.put(tile, samples);
    }

    Hover draw(GuiGraphicsExtractor g, int mx, int my, @Nullable BlockPos editingPin) {
        double span = .5 / this.zoom;
        float u0 = (float) (this.u - span), u1 = (float) (this.u + span);
        float v0 = (float) (this.v - span), v1 = (float) (this.v + span);
        boolean hovering = editingPin == null && !this.dragging && this.inside(mx, my);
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
        if (editingPin != null)
            mark(g, this.screenX(editingPin.getX()), this.screenZ(editingPin.getZ()), AtlasMarker.PIN, false);
        g.disableScissor();

        if (target != null) {
            AtlasNeighbor neighbor = target.neighbor();
            Component name = Component.literal(neighbor.name().localized(this.language));
            long distance = Math.round(Math.hypot(neighbor.dx(), neighbor.dz()));
            return new Hover(hoveredDomain, List.of(name, tr("direction_distance", distance)));
        }
        return new Hover(hoveredDomain, hit != null && hit.kind() != AtlasMarker.PIN ? this.markerTooltip(hit) : List.of());
    }

    private boolean roadsVisible() {
        return SHOWN_LAYERS.contains(Layer.ROADS) && (this.shows(Element.ROADS) || this.shows(Element.PREDICTED_ROADS));
    }

    boolean pinsVisible() {
        return SHOWN_LAYERS.contains(Layer.PINS) && this.shows(Element.PINS);
    }

    private boolean domainNamesVisible() {
        return SHOWN_LAYERS.contains(Layer.DOMAIN_NAMES) && this.shows(Element.DOMAIN_NAMES);
    }

    private boolean countyNamesEnabled() {
        return SHOWN_LAYERS.contains(Layer.COUNTIES) && SHOWN_LAYERS.contains(Layer.COUNTY_NAMES);
    }

    boolean shows(Element element) {
        return element.zoom().shows(this.zoom, this.fittedZoom);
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
        for (AtlasMarker marker : this.markers.values()) {
            if (marker.kind() == AtlasMarker.VILLAGE || marker.footprint().isEmpty() || !this.showsMarker(marker))
                continue;
            Key key = new Key(marker.campusRoot().orElse(marker.root()), marker.isDistrict() ? marker.displayKind() : marker.kind());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(marker);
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

    private Rectangle projectFootprint(AtlasFootprint box) {
        int left = this.screenX(box.minX()), top = this.screenZ(box.minZ());
        int right = Math.max(left + 2, this.screenX(box.maxX() + 1));
        int bottom = Math.max(top + 2, this.screenZ(box.maxZ() + 1));
        return new Rectangle(left, top, right - left, bottom - top);
    }

    double blocksPerPixel() {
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
            for (AtlasRoadCoverage coverage : this.roadCoverage.values())
                this.drawRoute(g, coverage.unpaved(), left, right, top, bottom, 0x80995b32);
        if (this.shows(Element.ROADS)) {
            for (AtlasRoadCoverage coverage : this.roadCoverage.values()) {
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
        Component type = tr(county ? "county" : "sect." + mark.displayKind());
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
                    this.minecraft.font,
                    label.text(),
                    x,
                    y,
                    active ? 0xff7d371f : label.domain() >= 0 ? INK : 0xff65412f,
                    false);
        }
    }

    private List<MapLabelLayout.Label> placeLabels() {
        MapLabelLayout layout = new MapLabelLayout(this.minecraft.font, this.x0, this.y0, this.side);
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
                        fitText(this.minecraft.font, mark.label(), this.side / 2),
                        this.screenX(mark.x()),
                        this.screenZ(mark.z()));
            else if (mark.kind() == AtlasMarker.COUNTY && this.countyNamesEnabled() && this.shows(Element.COUNTY_NAMES)) {
                String name = mark.name().map(value -> value.localized(this.language)).orElseGet(() -> tr("county").getString());
                layout.sideMarker(mark, fitText(this.minecraft.font, name, this.side / 2), this.screenX(mark.x()), this.screenZ(mark.z()));
            } else if (mark.kind() == AtlasMarker.VILLAGE && this.shows(Element.VILLAGE_NAMES))
                mark.name().ifPresent(name -> layout.sideMarker(mark, fitText(this.minecraft.font, name.localized(this.language), this.side / 2),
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
            if (Math.sqrt(domain.area()) * pixelsPerCell < Math.max(17, this.minecraft.font.width(name) * .7))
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
            layout.domain(domain.index(), fitText(this.minecraft.font, name, this.side / 2), x, y);
            if (domain.index() == centralDomain) centralAnchorVisible = true;
        }
        if (!centralAnchorVisible && centralDomain >= 0 && centralDomain < this.sheet.domains().size()) {
            String name = this.sheet.domains().get(centralDomain).localized(this.language);
            layout.domain(centralDomain, fitText(this.minecraft.font, name, this.side / 2), this.x0 + this.side / 2, this.y0 + this.side / 2);
        }
    }

    private void placeSectLabels(MapLabelLayout layout, List<AtlasMarker> marks) {
        for (int tier = 4; tier >= 1; tier--) {
            for (AtlasMarker mark : marks) {
                if (mark.displayKind() != tier || mark.name().isEmpty()) continue;
                String name = mark.name().get().localized(this.language);
                layout.marker(mark, fitText(this.minecraft.font, name, this.side / 2), this.screenX(mark.x()), this.screenZ(mark.z()));
            }
        }
    }

    static String fitText(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
    }

    private static void mark(GuiGraphicsExtractor g, int x, int y, int kind, boolean estimated) {
        drawMark(g, x, y, kind, estimated, kind == 0 ? RED : kind == AtlasMarker.COUNTY
                ? estimated ? 0xffae795a : COUNTY_INK : kind == AtlasMarker.VILLAGE ? VILLAGE_INK : estimated ? 0xff8c6a46 : INK);
    }

    static void drawMark(GuiGraphicsExtractor g, int x, int y, int kind, boolean estimated, int ink) {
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
        Collections.sort(candidates);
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

    @Nullable AtlasMarker hit(double x, double y) {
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

    boolean inside(double x, double y) {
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

    int worldX(double x) {
        return this.sheet.centerX()
                + (int) Math.round((this.u - .5 + ((x - this.x0) / this.side - .5) / this.zoom) * 2 * this.sheet.reach());
    }

    int worldZ(double y) {
        return this.sheet.centerZ()
                + (int) Math.round((this.v - .5 + ((y - this.y0) / this.side - .5) / this.zoom) * 2 * this.sheet.reach());
    }

    private void constrain() {
        double half = .5 / this.zoom;
        this.u = Math.clamp(this.u, half, 1 - half);
        this.v = Math.clamp(this.v, half, 1 - half);
        this.invalidateLayout();
    }

    void changeZoom(double x, double y, double steps) {
        double before = this.zoom;
        this.zoom = Math.clamp(this.zoom * Math.pow(1.5, steps), MIN_ZOOM, MAX_ZOOM);
        this.u += ((x - this.x0) / this.side - .5) * (1 / before - 1 / this.zoom);
        this.v += ((y - this.y0) / this.side - .5) * (1 / before - 1 / this.zoom);
        this.constrain();
    }

    private int pixel(int coord, int center) {
        return Math.clamp(
                (int) Math.floor(this.normal(coord, center) * ContinentCartography.WIDTH),
                0,
                ContinentCartography.WIDTH - 1);
    }

    PlaceDetails placeDetails(int x, int z, int hoveredDomain) {
        int px = this.pixel(x, this.sheet.centerX()), pz = this.pixel(z, this.sheet.centerZ());
        int at = 2 * (pz * ContinentCartography.WIDTH + px);
        int owner = this.pixels[at];
        AtlasName domain = this.domainName(owner);
        Component name = null;
        if (domain == null) {
            name = tr(switch (owner) {
                case ContinentCartography.ISLAND -> "island";
                case ContinentCartography.SHELF -> "shelf";
                default -> (this.pixels[at + 1] & ContinentCartography.FAR_SEA) != 0 ? "far_sea" : "ocean";
            });
        } else if (this.domainNamesVisible()) {
            name = Component.literal(domain.localized(this.language));
        }
        int sx = px * AtlasBiomeSurvey.WIDTH / ContinentCartography.WIDTH;
        int sz = pz * AtlasBiomeSurvey.WIDTH / ContinentCartography.WIDTH;
        int side = AtlasBiomeSurvey.SIDE;
        byte[] tile = this.surveys.get((sz / side) * AtlasBiomeSurvey.TILES + sx / side);
        int biomeIndex = tile == null ? 0 : tile[(sz % side) * side + sx % side];
        Identifier biome = biomeIndex > 0 && biomeIndex <= this.sheet.biomes().size() ? this.sheet.biomes().get(biomeIndex - 1) : null;
        return new PlaceDetails(name, biome, domain != null && owner - ContinentCartography.FIRST_DOMAIN == hoveredDomain);
    }

    public static Component tr(String key, Object... args) {
        return Component.translatable("atlas.sect." + key, args);
    }

    void releaseTextures() {
        if (this.highlight != null) {
            this.minecraft.getTextureManager().release(HIGHLIGHT);
            this.highlight = null;
        }
        if (this.uploaded) {
            this.minecraft.getTextureManager().release(TEXTURE);
            this.uploaded = false;
        }
    }
}
