package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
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

    private record Junction(Exit exit, BlockPos road, double distance) {
    }

    record Through(BlockPos from, Direction fromOutward, BlockPos to, Direction toOutward, List<BlockPos> street) {
    }

    static List<Through> through(Structure.GenerationContext context, List<StructurePiece> village, BlockPos from, BlockPos to,
                                 SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        Map<BlockPos, Set<BlockPos>> network = new HashMap<>();
        for (StructurePiece piece : village) {
            if (!(piece instanceof PoolElementStructurePiece street) || !(street.getElement() instanceof SinglePoolElement single)
                    || !single.getTemplateLocation().getPath().contains("/streets/")) continue;
            StructureTemplate template = context.structureTemplateManager().getOrCreate(single.getTemplateLocation());
            StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(street.getRotation());
            for (Block material : STREET_SURFACES)
                template.filterBlocks(street.getPosition(), settings, material).forEach(info -> network.putIfAbsent(info.pos().atY(0), new HashSet<>()));
        }
        network.forEach((tile, neighbors) -> {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = tile.relative(direction);
                if (network.containsKey(next)) neighbors.add(next);
            }
        });
        List<Exit> exits = exits(context, village, clear, terrain).stream().filter(exit -> !network.containsKey(exit.position().atY(0))).toList();
        List<Through> result = new ArrayList<>();
        for (Exit entry : exits.stream().sorted(Comparator.comparingDouble(e -> e.position().distSqr(from))).limit(5).toList()) {
            BlockPos first = entry.position().relative(entry.outward().getOpposite()).atY(0);
            if (!network.containsKey(first)) continue;
            Map<BlockPos, BlockPos> previous = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(first);
            previous.put(first, first);
            while (!queue.isEmpty()) {
                BlockPos point = queue.remove();
                for (BlockPos next : network.get(point).stream().sorted().toList())
                    if (previous.putIfAbsent(next, point) == null) queue.add(next);
            }
            exits.stream().filter(exit -> !exit.equals(entry) && exit.outward() != entry.outward()
                            && previous.containsKey(exit.position().relative(exit.outward().getOpposite()).atY(0)))
                    .min(Comparator.comparingDouble(exit -> exit.position().distSqr(to))).ifPresent(exit -> {
                        List<BlockPos> path = new ArrayList<>();
                        BlockPos point = exit.position().relative(exit.outward().getOpposite()).atY(0);
                        path.add(exit.position());
                        while (!point.equals(first)) {
                            path.add(point);
                            point = previous.get(point);
                        }
                        path.add(first);
                        path.add(entry.position());
                        result.add(new Through(entry.position(), entry.outward(), exit.position(), exit.outward(), List.copyOf(path.reversed())));
                    });
        }
        return List.copyOf(result);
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
        List<Exit> exits = exits(context, village, open, terrain);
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
        List<Junction> options = nearest.values().stream().sorted(Comparator.comparingDouble(Junction::distance)
                .thenComparing(Junction::road).thenComparing(junction -> junction.exit().position())).limit(20).toList();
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

    private static List<Exit> exits(Structure.GenerationContext context, List<StructurePiece> village,
                                    Predicate<BlockPos> open, SectTerrain.Ground terrain) {
        Set<Exit> exits = new LinkedHashSet<>();
        for (StructurePiece piece : village) {
            if (!(piece instanceof PoolElementStructurePiece street) || !(street.getElement() instanceof SinglePoolElement single)
                    || !single.getTemplateLocation().getPath().contains("/streets/")) continue;
            StructureTemplate template = context.structureTemplateManager().getOrCreate(single.getTemplateLocation());
            StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(street.getRotation());
            Set<BlockPos> surface = new HashSet<>();
            for (Block material : STREET_SURFACES)
                template.filterBlocks(street.getPosition(), settings, material).forEach(info -> surface.add(info.pos().atY(0)));
            BoundingBox bounds = street.getBoundingBox();
            for (BlockPos tile : surface.stream().sorted().toList()) {
                for (Direction outward : Direction.Plane.HORIZONTAL) {
                    BlockPos outside = tile.relative(outward);
                    Direction across = outward.getClockWise();
                    if (bounds.intersects(outside.getX(), outside.getZ(), outside.getX(), outside.getZ())
                            || !surface.contains(tile.relative(across)) || !surface.contains(tile.relative(across.getOpposite()))
                            || !open.test(outside) || !open.test(outside.relative(across)) || !open.test(outside.relative(across.getOpposite())))
                        continue;
                    int y = terrain.at(tile.getX(), tile.getZ());
                    if (terrain.waterDepth(tile.getX(), tile.getZ()) == 0)
                        exits.add(new Exit(outside.atY(y), outward));
                }
            }
        }
        return List.copyOf(exits);
    }
}
