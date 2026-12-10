package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.FeaturePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.*;
import java.util.function.Predicate;

final class CountyVillagePaths {
    static final int MAX_LENGTH = 192, VILLAGE_REACH = 128;
    private static final List<Block> STREET_SURFACES = List.of(Blocks.DIRT_PATH, Blocks.SANDSTONE, Blocks.SPRUCE_PLANKS,
            Blocks.OAK_PLANKS, Blocks.ACACIA_PLANKS, Blocks.COBBLESTONE);

    private CountyVillagePaths() {
    }

    private record Exit(BlockPos position, Direction outward) {
    }

    private record Street(BoundingBox bounds, Map<BlockPos, Integer> surface, Set<BlockPos> solid) {
    }

    private record Junction(Exit exit, BlockPos road, double distance) implements Comparable<Junction> {
        @Override
        public int compareTo(Junction other) {
            int order = Double.compare(this.distance, other.distance);
            if (order != 0) return order;
            order = this.road.compareTo(other.road);
            return order != 0 ? order : this.exit.position().compareTo(other.exit.position());
        }
    }

    record Through(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, List<BlockPos> street) {
    }

    static List<Through> through(Structure.GenerationContext context, List<StructurePiece> village, BlockPos from, BlockPos to, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        List<Street> streets = streets(context, village, terrain);
        Map<BlockPos, Integer> network = new HashMap<>();
        Set<BlockPos> solid = new HashSet<>();
        for (Street street : streets) {
            street.surface().forEach((tile, height) -> network.merge(tile, height, Math::max));
            solid.addAll(street.solid());
        }
        List<BoundingBox> occupied = village.stream().filter(piece -> !isStreet(piece)).map(CountyVillagePaths::streetObstacle).toList();
        network.entrySet().removeIf(entry -> {
            BlockPos tile = entry.getKey().atY(entry.getValue());
            if (solid.contains(tile.above()) || solid.contains(tile.above(2))) return true;
            BoundingBox headroom = BoundingBox.fromCorners(tile.above(), tile.above(2));
            return occupied.stream().anyMatch(headroom::intersects);
        });
        List<Exit> exits = exits(streets, clear).stream().filter(exit -> !network.containsKey(exit.position().atY(0)))
                .filter(exit -> Objects.equals(network.get(inside(exit)), exit.position().getY())).toList();
        List<Through> result = new ArrayList<>();
        for (Exit entry : exits.stream().filter(exit -> CountyRoadDetours.onOutwardSide(exit.position(), exit.outward(), from))
                .sorted(Comparator.comparingDouble(exit -> CountyRoadCurves.distance(exit.position(), from))).limit(5).toList()) {
            BlockPos first = inside(entry);
            Map<BlockPos, BlockPos> previous = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(first);
            previous.put(first, first);
            while (!queue.isEmpty()) {
                BlockPos point = queue.remove();
                int y = network.get(point);
                for (Direction direction : Direction.Plane.HORIZONTAL) {
                    BlockPos next = point.relative(direction);
                    Integer nextY = network.get(next);
                    if (nextY != null && Math.abs(nextY - y) <= 1 && previous.putIfAbsent(next, point) == null)
                        queue.add(next);
                }
            }
            exits.stream().filter(exit -> !exit.equals(entry) && exit.outward() != entry.outward()
                            && CountyRoadDetours.onOutwardSide(exit.position(), exit.outward(), to)
                            && previous.containsKey(inside(exit)))
                    .sorted(Comparator.comparingDouble(exit -> CountyRoadCurves.distance(exit.position(), to))).limit(3).forEach(exit -> {
                        List<BlockPos> path = new ArrayList<>();
                        BlockPos point = inside(exit);
                        path.add(exit.position());
                        while (!point.equals(first)) {
                            path.add(point.atY(network.get(point)));
                            point = previous.get(point);
                        }
                        path.add(first.atY(network.get(first)));
                        path.add(entry.position());
                        result.add(new Through(entry.position(), entry.outward(), exit.position(), exit.outward(), List.copyOf(path.reversed())));
                    });
        }
        return result.stream().sorted(Comparator.comparingDouble(passage -> CountyRoadCurves.distance(from, passage.from())
                + passage.street().size() + CountyRoadCurves.distance(passage.to(), to))).toList();
    }

    private static BlockPos inside(Exit exit) {
        return exit.position().relative(exit.outward().getOpposite()).atY(0);
    }

    static Map<Long, List<SectStairway.Tread>> connect(Structure.GenerationContext context, List<StructurePiece> village,
                                                       List<CountyRoadMerge.Path> roads, List<BoundingBox> counties,
                                                       Predicate<BlockPos> inCountyBelt) {
        if (roads.isEmpty()) return Map.of();
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        List<BoundingBox> occupied = new ArrayList<>(counties);
        village.forEach(piece -> occupied.add(piece.getBoundingBox()));
        Predicate<BlockPos> open = pos -> inCountyBelt.test(pos) && occupied.stream().noneMatch(box ->
                box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        List<Exit> exits = exits(streets(context, village, terrain), open);
        if (exits.isEmpty()) return Map.of();
        Map<BlockPos, SectStairway.Tread> existing = new HashMap<>();
        for (CountyRoadMerge.Path route : roads)
            for (SectStairway.Tread tread : route.road().surface())
                existing.putIfAbsent(tread.position().atY(0), tread);
        Map<Long, Junction> nearest = new HashMap<>();
        for (CountyRoadMerge.Path path : roads) {
            List<BlockPos> line = path.road().line();
            for (int i = 8; i < line.size() - 8; i += 4) {
                BlockPos landing = line.get(i);
                SectStairway.Tread tread = existing.get(landing.atY(0));
                if (tread == null || !tread.position().equals(landing) || tread.bridge() || tread.rail() || tread.rise() != null)
                    continue;
                long area = ChunkPos.pack(landing.getX() >> 3, landing.getZ() >> 3);
                for (Exit exit : exits) {
                    if (exit.outward().getStepX() * (landing.getX() - exit.position().getX())
                            + exit.outward().getStepZ() * (landing.getZ() - exit.position().getZ()) < 0) continue;
                    double distance = CountyRoadCurves.distance(exit.position(), landing);
                    if (distance < 5 || distance > MAX_LENGTH) continue;
                    Junction current = nearest.get(area);
                    if (current == null || distance < current.distance())
                        nearest.put(area, new Junction(exit, landing, distance));
                }
            }
        }
        Predicate<BlockPos> passable = pos -> open.test(pos) && terrain.waterDepth(pos.getX(), pos.getZ()) == 0;
        List<Junction> options = nearest.values().stream().sorted().limit(20).toList();
        for (Junction junction : options) {
            Exit exit = junction.exit();
            List<BlockPos> waypoints = CountyRoadCurves.round(List.of(exit.position(), exit.position().relative(exit.outward(), 4), junction.road()));
            List<SectStairway.Tread> paving = SectStairway.connectCountyVillagePath(waypoints, terrain, passable)
                    .map(SectStairway.Route::surface).orElse(List.of());
            if (paving.isEmpty() || paving.stream().anyMatch(tread -> {
                SectStairway.Tread road = existing.get(tread.position().atY(0));
                return road != null && (!road.position().equals(tread.position()) || road.bridge() || road.rail());
            })) continue;
            Map<Long, List<SectStairway.Tread>> chunks = new HashMap<>();
            for (SectStairway.Tread tread : paving)
                if (!existing.containsKey(tread.position().atY(0)))
                    chunks.computeIfAbsent(ChunkPos.containing(tread.position()).pack(), _ -> new ArrayList<>()).add(tread);
            if (chunks.isEmpty()) continue;
            List<BoundingBox> footprint = chunks.values().stream()
                    .map(treads -> BoundingBox.encapsulatingPositions(treads.stream().map(SectStairway.Tread::position).toList()).orElseThrow()).toList();
            if (SectStructureSpacing.clearVillagePath(context, footprint) && LargeSectStructure.clearOfDistricts(context, footprint))
                return Map.copyOf(chunks);
        }
        return Map.of();
    }

    private static List<Street> streets(Structure.GenerationContext context, List<StructurePiece> village, SectTerrain.Ground terrain) {
        List<Street> streets = new ArrayList<>();
        for (StructurePiece piece : village) {
            if (!isStreet(piece)) continue;
            PoolElementStructurePiece street = (PoolElementStructurePiece) piece;
            SinglePoolElement single = (SinglePoolElement) street.getElement();
            StructureTemplate template = context.structureTemplateManager().getOrCreate(single.getTemplateLocation());
            if (template.palettes.isEmpty()) continue;
            StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(street.getRotation());
            boolean followsTerrain = single.getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING;
            Map<BlockPos, Integer> surface = new HashMap<>();
            Set<BlockPos> solid = new HashSet<>();
            for (StructureTemplate.StructureBlockInfo info : settings.getRandomPalette(template.palettes, street.getPosition()).blocks()) {
                if (info.state().isAir() || info.state().is(Blocks.JIGSAW) || info.state().is(Blocks.STRUCTURE_BLOCK))
                    continue;
                BlockPos pos = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(street.getPosition());
                boolean pavement = STREET_SURFACES.contains(info.state().getBlock());
                if (!pavement && info.state().getCollisionShape(EmptyBlockGetter.INSTANCE, pos).isEmpty()) continue;
                int x = pos.getX(), z = pos.getZ();
                int y = followsTerrain ? terrain.at(x, z) + info.pos().getY() : pos.getY();
                solid.add(pos.atY(y));
                if (pavement && terrain.waterDepth(x, z) == 0)
                    surface.merge(pos.atY(0), y, Math::max);
            }
            streets.add(new Street(street.getBoundingBox(), surface, solid));
        }
        return streets;
    }

    private static boolean isStreet(StructurePiece piece) {
        return piece instanceof PoolElementStructurePiece street && street.getElement() instanceof SinglePoolElement single
                && single.getTemplateLocation().getPath().contains("/streets/");
    }

    private static BoundingBox streetObstacle(StructurePiece piece) {
        BoundingBox bounds = piece.getBoundingBox();
        // Village decoration features such as hay piles can extend past their one-block jigsaw piece.
        return piece instanceof PoolElementStructurePiece element && element.getElement() instanceof FeaturePoolElement
                ? bounds.inflatedBy(3, 2, 3) : bounds;
    }

    private static List<Exit> exits(List<Street> streets, Predicate<BlockPos> open) {
        Set<Exit> exits = new LinkedHashSet<>();
        for (Street street : streets) {
            Map<BlockPos, Integer> surface = street.surface();
            for (BlockPos tile : surface.keySet().stream().sorted().toList()) {
                for (Direction outward : Direction.Plane.HORIZONTAL) {
                    BlockPos outside = tile.relative(outward);
                    Direction across = outward.getClockWise();
                    if (street.bounds().intersects(outside.getX(), outside.getZ(), outside.getX(), outside.getZ())
                            || !surface.containsKey(tile.relative(across)) || !surface.containsKey(tile.relative(across.getOpposite()))
                            || !open.test(outside) || !open.test(outside.relative(across)) || !open.test(outside.relative(across.getOpposite())))
                        continue;
                    exits.add(new Exit(outside.atY(surface.get(tile)), outward));
                }
            }
        }
        return List.copyOf(exits);
    }
}
