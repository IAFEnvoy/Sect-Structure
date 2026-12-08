package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags.Use;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.CountyDock;
import com.iafenvoy.mxt.sect.world.road.CountyRoadMaterials;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

/** Fixed dry joints let adjoining stretches fit independently from either end. */
final class CountyRoadSections {
    static final int GATE_REACH = 128;
    private static final int SPAN = 96, DETOUR = 64, JOINT_SEARCH = 24;
    private static final int[] OFFSETS = {8, 16, 28, 44, 58};

    private CountyRoadSections() {
    }

    record Section(List<BlockPos> guide, long county, long destination, boolean first, boolean last,
                   BoundingBox search) {
        boolean affects(ChunkPos chunk) {
            return this.intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ());
        }

        boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            if (!this.search.intersects(minX, minZ, maxX, maxZ)) return false;
            if (this.first || this.last) return true;
            for (int i = 1; i < this.guide.size(); i++) {
                if (CountyRoads.intersects(this.guide.get(i - 1), this.guide.get(i),
                        minX - DETOUR, minZ - DETOUR, maxX + DETOUR, maxZ + DETOUR)) return true;
            }
            return false;
        }

        double distanceTo(BlockPos point) {
            double nearest = Double.POSITIVE_INFINITY;
            for (int i = 1; i < this.guide.size(); i++) {
                BlockPos from = this.guide.get(i - 1), to = this.guide.get(i);
                double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
                double x = point.getX() - from.getX(), z = point.getZ() - from.getZ();
                double length = dx * dx + dz * dz;
                if (length == 0) continue;
                double fraction = Math.clamp((x * dx + z * dz) / length, 0, 1);
                nearest = Math.min(nearest, Math.hypot(x - fraction * dx, z - fraction * dz));
            }
            return nearest;
        }
    }

    static List<Section> divide(CountyRoads.Link link, CultivationRealmPlan geography) {
        List<BlockPos> guide = new ArrayList<>();
        for (AtlasRoadSegment leg : link.segments()) {
            BlockPos from = new BlockPos(leg.fromX(), 0, leg.fromZ());
            BlockPos to = new BlockPos(leg.toX(), 0, leg.toZ());
            int rows = Math.max(Math.abs(to.getX() - from.getX()), Math.abs(to.getZ() - from.getZ()));
            if (rows == 0) continue;
            for (int row = 0; row < rows; row++) guide.add(between(from, to, (double) row / rows));
        }
        var lastLeg = link.segments().getLast();
        guide.add(new BlockPos(lastLeg.toX(), 0, lastLeg.toZ()));
        int end = guide.size() - 1;
        List<Integer> cuts = new ArrayList<>(List.of(0));
        for (int next = GATE_REACH; next <= end - GATE_REACH; ) {
            int cut = joint(guide, geography, next, end - GATE_REACH);
            if (cut < 0) next += JOINT_SEARCH;
            else {
                cuts.add(cut);
                next = cut + SPAN;
            }
        }
        cuts.add(end);
        List<Section> result = new ArrayList<>();
        for (int i = 1; i < cuts.size(); i++) {
            List<BlockPos> points = controls(guide, cuts.get(i - 1), cuts.get(i));
            int margin = i == 1 || i + 1 == cuts.size() ? GATE_REACH : DETOUR;
            var bounds = BoundingBox.encapsulatingPositions(points).orElseThrow().inflatedBy(margin, 0, margin);
            result.add(new Section(points, link.county(), link.destination(), i == 1, i + 1 == cuts.size(), bounds));
        }
        return List.copyOf(result);
    }

    private static int joint(List<BlockPos> line, CultivationRealmPlan geography, int target, int end) {
        for (int offset = 0; offset < JOINT_SEARCH && target + offset <= end; offset++) {
            int index = target + offset;
            BlockPos point = line.get(index);
            double floor = height(geography, point);
            double before = Math.max(height(geography, line.get(index - 24)), height(geography, line.get(index - 48)));
            double after = Math.max(height(geography, line.get(index + 24)), height(geography, line.get(index + 48)));
            if (floor + 8 <= Math.min(before, after)) continue;
            Direction across = CountyRoads.heading(line.get(index - 3), line.get(index + 3)).getClockWise();
            boolean dry = true;
            for (int along : new int[]{-6, 0, 6}) {
                for (int lane : new int[]{-3, 0, 3}) {
                    BlockPos test = line.get(index + along).relative(across, lane);
                    if (geography.sample(test.getX(), test.getZ()).waterLevel() != 0) {
                        dry = false;
                        break;
                    }
                }
                if (!dry) break;
            }
            if (dry) return index;
        }
        return -1;
    }

    private static double height(CultivationRealmPlan geography, BlockPos point) {
        return geography.sample(point.getX(), point.getZ()).floor();
    }

    private static List<BlockPos> controls(List<BlockPos> line, int start, int end) {
        List<BlockPos> points = new ArrayList<>(List.of(line.get(start)));
        for (int i = start + 16; i < end - 8; i += 16) {
            BlockPos point = line.get(i);
            BlockPos before = points.getLast(), after = line.get(Math.min(end, i + 16));
            if (Math.abs(CountyRoadCurves.distance(before, point) + CountyRoadCurves.distance(point, after)
                    - CountyRoadCurves.distance(before, after)) > .15) points.add(point);
        }
        points.add(line.get(end));
        return List.copyOf(points);
    }

    static List<CountyRoadFallbacks.Section> fit(Section section, Structure.GenerationContext context,
                                                 ChunkGeneratorStructureState state, CultivationRealmPlan geography,
                                                 CultivationRealmPlan.Site site, Holder<Structure> county) {
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        SectTerrain.Ground survey = CountyRoadContours.surveyGround(geography);
        List<BlockPos> guide = section.guide();
        CountyRoads.End first = section.first() ? CountyRoads.localGate(context, state, section.county(), guide) : null;
        CountyRoads.End last = section.last() ? CountyRoads.localGate(context, state, section.destination(), guide.reversed()) : null;
        if (section.first() && first == null || section.last() && last == null) return List.of();
        List<BlockPos> path = align(guide, terrain, first, last);
        List<BoundingBox> obstacles = CountyRoads.localReservations(context, state, site, section.search(), county, null);
        Predicate<BlockPos> clear = CountyRoads.obstacleMask(obstacles).and(pos ->
                section.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        int maxBridge = ((CultivationRealm) context.chunkGenerator()).countyBridgeMaxLength();
        Optional<CountyRoadFallbacks.Section> direct = road(path, terrain, clear, 0);
        int baseline = Math.max(path.getFirst().getY(), path.getLast().getY());
        if (direct.isPresent() && low(direct.get(), baseline)) return List.of(direct.get());

        Direction left = CountyRoads.heading(path.getFirst(), path.getLast()).getClockWise();
        List<BlockPos> bypass = new ArrayList<>();
        for (int offset : OFFSETS) {
            for (Direction side : List.of(left, left.getOpposite())) {
                bypass.clear();
                bypass.add(path.getFirst());
                if (first != null) bypass.add(first.landing().atY(0));
                BlockPos a = first == null ? path.getFirst() : first.landing();
                BlockPos b = last == null ? path.getLast() : last.landing();
                bypass.add(between(a, b, .30).relative(side, offset));
                bypass.add(between(a, b, .70).relative(side, offset));
                if (last != null) bypass.add(last.landing().atY(0));
                bypass.add(path.getLast());
                if (!quickClear(bypass, survey, clear)) continue;
                Optional<CountyRoadFallbacks.Section> fitted = road(bypass, terrain, clear, 0);
                if (fitted.isPresent() && low(fitted.get(), baseline)) return List.of(fitted.get());
            }
        }
        var adjusted = CountyRoadContours.follow(path, survey, clear, direct.isEmpty()).controls();
        if (adjusted != path) {
            var contours = road(adjusted, terrain, clear, 0);
            if (contours.isPresent()) return List.of(contours.get());
        }
        if (direct.isPresent()) return List.of(direct.get());
        List<BlockPos> dry = CountyRoadDetours.findDry(path.getFirst(), first == null
                        ? CountyRoads.heading(path.getFirst(), path.get(1)) : first.outward(), path.getLast(), last == null
                        ? CountyRoads.heading(path.getLast(), path.get(path.size() - 2)) : last.outward(), geography, clear);
        if (!dry.isEmpty()) {
            var detour = road(align(dry, terrain, first, last), terrain, clear, 0);
            if (detour.isPresent()) return List.of(detour.get());
        }
        for (List<BlockPos> fallback : List.of(path, softened(path))) {
            var connected = road(fallback, terrain, clear, maxBridge);
            if (connected.isPresent()) return List.of(connected.get());
        }
        return CountyRoadFallbacks.divide(path, terrain, clear, maxBridge);
    }

    private static List<BlockPos> align(List<BlockPos> guide, SectTerrain.Ground terrain,
                                        CountyRoads.@Nullable End first, CountyRoads.@Nullable End last) {
        List<BlockPos> result = new ArrayList<>();
        if (first == null) result.add(atGround(guide.getFirst(), terrain));
        else {
            result.add(first.position());
            result.add(first.landing().atY(0));
        }
        for (int i = 1; i < guide.size() - 1; i++) {
            BlockPos point = guide.get(i);
            if (first != null && !first.faces(point) || last != null && !last.faces(point)) continue;
            if (CountyRoadCurves.distance(result.getLast(), point) >= 8) result.add(point);
        }
        if (last != null) result.add(last.landing().atY(0));
        BlockPos end = last == null ? atGround(guide.getLast(), terrain) : last.position();
        if (!result.getLast().atY(0).equals(end.atY(0))) result.add(end);
        return result;
    }

    private static List<BlockPos> softened(List<BlockPos> path) {
        return path.size() <= 4 ? path : List.of(path.getFirst(), path.get(1), path.get(path.size() - 2), path.getLast());
    }

    private static boolean quickClear(List<BlockPos> line, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        for (int i = 1; i < line.size(); i++) {
            BlockPos from = line.get(i - 1), to = line.get(i);
            int steps = Math.max(1, (int) Math.ceil(CountyRoadCurves.distance(from, to) / 8));
            for (int step = 0; step < steps; step++) {
                BlockPos point = between(from, to, (double) step / steps);
                if (!clear.test(point) || terrain.waterDepth(point.getX(), point.getZ()) > 0) return false;
            }
        }
        return true;
    }

    private static Optional<CountyRoadFallbacks.Section> road(List<BlockPos> path, SectTerrain.Ground terrain,
                                                              Predicate<BlockPos> clear, int maxBridge) {
        List<BlockPos> controls = CountyRoadCurves.openCorners(path);
        if (!CountyRoadCurves.reasonable(controls)) return Optional.empty();
        List<BlockPos> curve = CountyRoadCurves.round(controls, 8);
        return SectStairway.fitCountySurfaceRoad(curve, terrain, clear, maxBridge, false)
                .map(route -> new CountyRoadFallbacks.Section(curve.getFirst(), curve.getLast(),
                        CountyRoadFallbacks.trace(curve), route.surface()));
    }

    private static boolean low(CountyRoadFallbacks.Section section, int baseline) {
        return section.treads().stream().noneMatch(tread -> tread.position().getY() > baseline + 8);
    }

    static List<CountyRoadMaterials.Dock> docks(List<CountyRoadFallbacks.Section> sections, Structure.GenerationContext context,
                                                CultivationRealmPlan geography) {
        List<CountyRoadMaterials.Dock> docks = new ArrayList<>();
        for (var section : sections) {
            if (section.boats().isEmpty()) continue;
            BlockPos endTread = section.treads().getLast().position().atY(0);
            boolean forward = endTread.distSqr(section.to().atY(0)) < endTread.distSqr(section.from().atY(0));
            BlockPos landing = forward ? section.from() : section.to(), end = forward ? section.to() : section.from();
            var theme = geography.themeAt(landing.getX(), landing.getZ());
            var style = CountyRoadMaterials.choose(context.registryAccess(), Use.DOCK, theme, context.seed() ^ landing.asLong());
            docks.add(CountyRoadMaterials.Dock.between(landing, end, style));
        }
        return List.copyOf(docks);
    }

    private static BlockPos atGround(BlockPos point, SectTerrain.Ground terrain) {
        return point.atY(terrain.at(point.getX(), point.getZ()));
    }

    private static BlockPos between(BlockPos from, BlockPos to, double fraction) {
        return new BlockPos(from.getX() + (int) Math.round((to.getX() - from.getX()) * fraction), 0,
                from.getZ() + (int) Math.round((to.getZ() - from.getZ()) * fraction));
    }
}
