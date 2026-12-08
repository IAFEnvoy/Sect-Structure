package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags.Use;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.CountyRoadMaterials;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Fixed dry joints let adjoining stretches fit independently from either end.
 */
final class CountyRoadSections {
    static final int GATE_REACH = 128;
    private static final int SPAN = 96, DETOUR = 64, JOINT_SEARCH = 24;
    private static final int[] OFFSETS = {8, 16, 28, 44, 58};

    private CountyRoadSections() {
    }

    record Section(List<BlockPos> guide, long county, long destination, @Nullable BlockPos firstApproach,
                   @Nullable BlockPos lastApproach,
                   @Nullable Direction firstJoint, @Nullable Direction lastJoint, BoundingBox search) {
        boolean affects(ChunkPos chunk) {
            return this.intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ());
        }

        boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            if (!this.search.intersects(minX, minZ, maxX, maxZ)) return false;
            if (this.firstApproach != null || this.lastApproach != null) return true;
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
        List<BlockPos> rough = link.points();
        boolean fromGate = !CountyRoads.isJunction(link.county()), toGate = !CountyRoads.isJunction(link.destination());
        List<BlockPos> pavement = rough.subList(fromGate ? 1 : 0, rough.size() - (toGate ? 1 : 0));
        // Round the whole road before choosing joints, so sections on either side of a bend follow one curve.
        List<BlockPos> guide = CountyRoadFallbacks.sample(CountyRoadCurves.round(pavement, 48));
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
            int start = cuts.get(i - 1), finish = cuts.get(i);
            List<BlockPos> points = new ArrayList<>(List.of(guide.get(start).atY(0)));
            for (int j = start + 1; j < finish; j++)
                if (guide.get(j).getY() != 0)
                    points.add(guide.get(j).atY(0)); // sample marks the original curve vertices
            points.add(guide.get(finish).atY(0));
            int margin = i == 1 || i + 1 == cuts.size() ? GATE_REACH : DETOUR;
            BoundingBox bounds = BoundingBox.encapsulatingPositions(points).orElseThrow().inflatedBy(margin, 0, margin);
            result.add(new Section(List.copyOf(points), link.county(), link.destination(),
                    i == 1 && !CountyRoads.isJunction(link.county()) ? rough.getFirst() : null,
                    i + 1 == cuts.size() && !CountyRoads.isJunction(link.destination())
                            ? rough.getLast() : null, jointHeading(guide, start), jointHeading(guide, finish), bounds));
        }
        return List.copyOf(result);
    }

    static @Nullable Direction jointHeading(List<BlockPos> line, int index) {
        if (index == 0 || index == line.size() - 1) return null;
        return CountyRoads.heading(line.get(Math.max(0, index - 3)), line.get(Math.min(line.size() - 1, index + 3)));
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

    static List<CountyRoadFallbacks.Section> fit(Section section, Structure.GenerationContext context,
                                                 ChunkGeneratorStructureState state, CultivationRealmPlan geography,
                                                 CultivationRealmPlan.Site site, Holder<Structure> county) {
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        SectTerrain.Ground survey = CountyRoadContours.surveyGround(geography);
        List<BlockPos> guide = section.guide();
        CountyRoads.End first = section.firstApproach() == null ? null : CountyRoads.localGate(context, state, section.county(), section.firstApproach());
        CountyRoads.End last = section.lastApproach() == null ? null : CountyRoads.localGate(context, state, section.destination(), section.lastApproach());
        if (section.firstApproach() != null && first == null || section.lastApproach() != null && last == null)
            return List.of();
        BlockPos start = first == null ? jointHeight(guide.getFirst(), section.firstJoint(), terrain) : first.position();
        BlockPos end = last == null ? jointHeight(guide.getLast(), section.lastJoint(), terrain) : last.position();
        List<BlockPos> path = align(guide, start, end, first, last);
        if (path.size() < 2) return List.of();
        List<BoundingBox> obstacles = CountyRoads.localReservations(context, state, site, section.search(), county, null);
        Predicate<BlockPos> clear = CountyRoads.obstacleMask(obstacles).and(pos ->
                section.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        int maxBridge = ((CultivationRealmChunkGenerator) context.chunkGenerator()).countyBridgeMaxLength();
        for (BlockPos point : CountyRoadFallbacks.sample(path)) {
            if (geography.sample(point.getX(), point.getZ()).ocean() && terrain.waterDepth(point.getX(), point.getZ()) > 0)
                return CountyRoadFallbacks.divide(path, terrain, clear, maxBridge, context.seed());
        }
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
        List<BlockPos> adjusted = CountyRoadContours.follow(path, survey, clear, direct.isEmpty()).controls();
        if (adjusted != path) {
            Optional<CountyRoadFallbacks.Section> contours = road(adjusted, terrain, clear, 0);
            if (contours.isPresent()) return List.of(contours.get());
        }
        if (direct.isPresent()) return List.of(direct.get());
        List<BlockPos> dry = CountyRoadDetours.findDry(path.getFirst(), first == null
                ? CountyRoads.heading(path.getFirst(), path.get(1)) : first.outward(), path.getLast(), last == null
                ? CountyRoads.heading(path.getLast(), path.get(path.size() - 2)) : last.outward(), geography, clear);
        if (!dry.isEmpty()) {
            Optional<CountyRoadFallbacks.Section> detour = road(align(dry, start, end, first, last), terrain, clear, 0);
            if (detour.isPresent()) return List.of(detour.get());
        }
        for (List<BlockPos> fallback : List.of(path, softened(path))) {
            Optional<CountyRoadFallbacks.Section> connected = road(fallback, terrain, clear, maxBridge);
            if (connected.isPresent()) return List.of(connected.get());
        }
        return CountyRoadFallbacks.divide(path, terrain, clear, maxBridge, context.seed());
    }

    private static List<BlockPos> align(List<BlockPos> guide, BlockPos start, BlockPos end,
                                        CountyRoads.@Nullable End first, CountyRoads.@Nullable End last) {
        List<BlockPos> result = new ArrayList<>();
        result.add(start);
        if (first != null) result.add(first.landing().atY(0));
        for (int i = 1; i < guide.size() - 1; i++) {
            BlockPos point = guide.get(i);
            if (first != null && !first.faces(point) || last != null && !last.faces(point)) continue;
            if (!result.getLast().atY(0).equals(point.atY(0))) result.add(point);
        }
        if (last != null) result.add(last.landing().atY(0));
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
        for (CountyRoadFallbacks.Section section : sections) {
            if (section.boats().isEmpty()) continue;
            BlockPos endTread = section.treads().getLast().position().atY(0);
            boolean forward = endTread.distSqr(section.to().atY(0)) < endTread.distSqr(section.from().atY(0));
            BlockPos landing = forward ? section.from() : section.to(), end = forward ? section.to() : section.from();
            CultivationRealmPlan.Theme theme = geography.themeAt(landing.getX(), landing.getZ());
            Identifier style = CountyRoadMaterials.choose(context.registryAccess(), Use.DOCK, theme, context.seed() ^ landing.asLong());
            docks.add(CountyRoadMaterials.Dock.between(landing, end, style));
        }
        return List.copyOf(docks);
    }

    static BlockPos jointHeight(BlockPos point, @Nullable Direction heading, SectTerrain.Ground terrain) {
        int ground = terrain.at(point.getX(), point.getZ());
        return point.atY(heading == null ? ground : SectStairway.surveyedCliffDeck(point, heading, terrain, _ -> true).orElse(ground));
    }

    private static BlockPos between(BlockPos from, BlockPos to, double fraction) {
        return new BlockPos(from.getX() + (int) Math.round((to.getX() - from.getX()) * fraction), 0,
                from.getZ() + (int) Math.round((to.getZ() - from.getZ()) * fraction));
    }
}
