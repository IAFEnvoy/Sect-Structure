package com.iafenvoy.mxt.sect.worldgen.structure;

import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.util.*;
import java.util.function.Predicate;

public final class SectFrontage {
    private static final int HOUSE_WIDTH = 17;
    private static final int HOUSE_DEPTH = 19;
    private static final int FACILITY_WIDTH = 13;
    private static final int FACILITY_DEPTH = 16;
    private static final int SHORT_LANE = 4;
    private static final int LONG_LANE = 7;
    private static final int SIDE_STREET_LENGTH = 19;
    private static final int MAIN_HALL_LANE = 11;
    private static final int DOOR_HALF_WIDTH = 2;
    private static final int ROAD_EDGE = LargeSectStructure.ROAD_HALF_WIDTH;
    private static final int MAX_WIDTH = ROAD_EDGE + LONG_LANE + FACILITY_DEPTH;
    private static final int STREET_REACH = ROAD_EDGE + SIDE_STREET_LENGTH + HOUSE_DEPTH;

    private SectFrontage() {
    }

    static List<BoundingBox> reservations(SectTerrain.Plan plan, SectTerrain.Road road) {
        if (road.compact()) return List.of();
        if (road.split() != null) {
            List<BoundingBox> reserved = new ArrayList<>();
            for (int stage : new int[]{road.from(), road.to()})
                for (StreetRun run : splitRuns(plan, road, stage))
                    reserved.add(strip(run.tiles(), run.heading(), MAX_WIDTH));
            return reserved;
        }
        int from = cornerInset(plan, road, road.from());
        int to = cornerInset(plan, road, road.to());
        if (road.stairway().isPresent()) {
            Direction reverse = road.destinationExit();
            List<BlockPos> first = stairApproach(road.tiles(), road.direction(), from);
            List<BlockPos> last = stairApproach(road.tiles().reversed(), reverse, to);
            List<BoundingBox> reserved = new ArrayList<>(2);
            if (!first.isEmpty()) reserved.add(strip(first, road.direction(), STREET_REACH));
            if (!last.isEmpty()) reserved.add(strip(last, reverse, STREET_REACH));
            return reserved;
        }
        int end = road.tiles().size() - to;
        return from < end ? List.of(strip(road.tiles().subList(from, end), road.direction(), STREET_REACH)) : List.of();
    }

    static BoundingBox turnoffReservation(SectTerrain.Turnoff turnoff) {
        Direction outward = turnoff.outward();
        BlockPos mouth = turnoff.center();
        return strip(List.of(mouth.relative(outward, ROAD_EDGE + 1), mouth.relative(outward, STREET_REACH)),
                outward, HOUSE_WIDTH / 2);
    }

    static BoundingBox strip(List<BlockPos> tiles, Direction heading, int halfWidth) {
        Direction side = heading.getClockWise();
        return BoundingBox.fromCorners(tiles.getFirst().relative(side, -halfWidth), tiles.getLast().relative(side, halfWidth));
    }

    static Optional<MainHall> mainHall(Structure.GenerationContext context, SectTerrain.Plan plan, SectTerrain.Ground terrain,
                                       SectStructureSpacing spacing, List<BoundingBox> reserved) {
        List<BlockPos> plazas = plan.plazas();
        double centerX = plazas.stream().mapToInt(BlockPos::getX).average().orElseThrow();
        double centerZ = plazas.stream().mapToInt(BlockPos::getZ).average().orElseThrow();
        StructureTemplatePool pool = LargeSectStructure.pool(context, "hall").value();
        List<HallSite> sites = new ArrayList<>();
        for (int stage = 1; stage < plazas.size(); stage++) {
            BlockPos plaza = plazas.get(stage);
            StructurePoolElement hall = pool.getRandomTemplate(RandomSource.create(context.seed() ^ plaza.asLong()));
            int depth = hall.getSize(context.structureTemplateManager(), Rotation.NONE).getZ();
            int reach = SectTerrain.PLAZA_RADIUS + 1 + MAIN_HALL_LANE + depth / 2;
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                BlockPos center = plaza.relative(facing, reach);
                double dx = center.getX() - centerX;
                double dz = center.getZ() - centerZ;
                sites.add(new HallSite(stage, facing, hall, dx * dx + dz * dz));
            }
        }
        sites.sort(Comparator.comparingDouble(HallSite::distance));
        for (HallSite site : sites) {
            BlockPos mouth = plazas.get(site.stage()).relative(site.facing(), SectTerrain.PLAZA_RADIUS - ROAD_EDGE);
            Optional<Lot> lot = fitLot(context, mouth, site.facing(), MAIN_HALL_LANE, site.hall(), terrain, spacing, reserved);
            if (lot.isPresent()) return Optional.of(new MainHall(site.stage(), lot.get()));
        }
        return Optional.empty();
    }

    static Optional<Lot> fitTurnoff(Structure.GenerationContext context, SectTerrain.Turnoff turnoff, BlockPos owner,
                                    SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved) {
        BlockPos mouth = turnoff.center();
        Direction facing = turnoff.outward();
        List<StructureTemplatePool> pools = List.of(LargeSectStructure.pool(context, "frontage_house").value(),
                LargeSectStructure.pool(context, "dining_hall").value(), LargeSectStructure.pool(context, "steward_office").value());
        RandomSource random = RandomSource.create(context.seed() ^ mouth.asLong());
        int first = random.nextInt(pools.size());
        for (int index = 0; index < pools.size(); index++) {
            StructurePoolElement building = pools.get((first + index) % pools.size()).getRandomTemplate(random);
            for (int length : new int[]{SIDE_STREET_LENGTH, LONG_LANE + 4, LONG_LANE}) {
                Optional<Lot> lot = fitLot(context, mouth, facing, length, building, terrain, spacing, reserved);
                if (lot.isPresent() && withinReferenceRange(lot.get(), owner)) return lot;
            }
        }
        return Optional.empty();
    }

    private static boolean withinReferenceRange(Lot lot, BlockPos owner) {
        return withinReferenceRange(lot.building().getBoundingBox(), ChunkPos.containing(owner));
    }

    private static boolean withinReferenceRange(BoundingBox box, ChunkPos origin) {
        BoundingBox bounds = box.inflatedBy(12, 0, 12);
        return Math.floorDiv(bounds.minX(), 16) >= origin.x() - 8 && Math.floorDiv(bounds.maxX(), 16) <= origin.x() + 8
                && Math.floorDiv(bounds.minZ(), 16) >= origin.z() - 8 && Math.floorDiv(bounds.maxZ(), 16) <= origin.z() + 8;
    }

    static List<Lot> fit(Structure.GenerationContext context, SectTerrain.Plan plan, SectTerrain.Road road, int stage, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved, List<StructureTemplatePool> facilities) {
        if (road.compact()) return List.of();
        if (road.split() != null)
            return fitSplitRoad(context, plan, road, stage, terrain, spacing, reserved, facilities);
        boolean firstHalf = road.from() == stage;
        Direction heading = road.direction();
        List<BlockPos> tiles = road.tiles();
        int inset = cornerInset(plan, road, stage);
        if (road.stairway().isPresent()) {
            if (!firstHalf) {
                heading = road.destinationExit();
                tiles = tiles.reversed();
            }
            tiles = stairApproach(tiles, heading, inset);
        } else {
            int middle = tiles.size() / 2;
            tiles = firstHalf ? tiles.subList(inset, middle) : tiles.subList(middle, tiles.size() - inset);
        }
        return fitLots(context, tiles, heading, plan.mountain(), terrain, spacing, reserved, facilities, true, _ -> true);
    }

    private static List<Lot> fitSplitRoad(Structure.GenerationContext context, SectTerrain.Plan plan, SectTerrain.Road road, int stage,
                                          SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved, List<StructureTemplatePool> facilities) {
        ChunkPos owner = ChunkPos.containing(plan.plazas().get(stage));
        List<Lot> lots = new ArrayList<>();
        for (StreetRun run : splitRuns(plan, road, stage))
            lots.addAll(fitLots(context, run.tiles(), run.heading(), plan.mountain(), terrain, spacing, reserved, facilities,
                    false, lot -> withinReferenceRange(lot.building().getBoundingBox(), owner)
                            && withinReferenceRange(strip(lot.lane(), lot.facing(), ROAD_EDGE), owner)));
        return List.copyOf(lots);
    }

    private static List<StreetRun> splitRuns(SectTerrain.Plan plan, SectTerrain.Road road, int stage) {
        boolean first = road.from() == stage;
        List<BlockPos> tiles = first ? road.tiles() : road.tiles().reversed();
        SectTerrain.RoadSplit split = Objects.requireNonNull(road.split());
        int end = 1;
        while (end < tiles.size() && split.firstHalf(tiles.get(end)) == first) end++;
        int start = cornerInset(plan, road, stage);
        Direction heading = road.exit(stage);
        List<StreetRun> runs = new ArrayList<>(2);
        for (int row = 1; row < end; row++) {
            BlockPos prev = tiles.get(row - 1).atY(0);
            BlockPos next = tiles.get(row).atY(0);
            if (prev.relative(heading).equals(next)) continue;
            addRun(runs, tiles, heading, start, row - 1 - ROAD_EDGE);
            start = row + ROAD_EDGE;
            heading = Direction.getNearest(next.getX() - prev.getX(), 0, next.getZ() - prev.getZ(), heading);
        }
        addRun(runs, tiles, heading, start, end);
        return runs;
    }

    private static void addRun(List<StreetRun> runs, List<BlockPos> tiles, Direction heading, int start, int end) {
        if (end - start >= FACILITY_WIDTH) runs.add(new StreetRun(tiles.subList(start, end), heading));
    }

    private record StreetRun(List<BlockPos> tiles, Direction heading) {
    }

    private static List<Lot> fitLots(Structure.GenerationContext context, List<BlockPos> tiles, Direction heading,
                                     boolean mountain, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved,
                                     List<StructureTemplatePool> facilities, boolean sideStreets, Predicate<Lot> allowed) {
        int stride = FACILITY_WIDTH + 1;
        int count = (tiles.size() + 1) / stride;
        int spare = tiles.size() + 1 - count * stride;
        List<Lot> lots = new ArrayList<>();
        if (sideStreets)
            placeSideStreet(context, tiles, heading, mountain, terrain, spacing, reserved, facilities, lots);
        Direction side = heading.getClockWise();
        for (int i = 0; i < count; i++) {
            int begin = stride * i + spare * i / count;
            int end = stride * (i + 1) + spare * (i + 1) / count - 1;
            for (Direction facing : List.of(side, side.getOpposite())) {
                StructureTemplatePool pool = facilities.get((i + (facing == side ? 0 : 1)) % facilities.size());
                Optional<Lot> lot = lotInSlot(context, tiles, heading, mountain, terrain, spacing, reserved, begin, end, facing, pool, allowed);
                lot.ifPresent(fitted -> {
                    lots.add(fitted);
                    reserve(fitted, reserved);
                });
            }
        }
        return List.copyOf(lots);
    }

    private static List<BlockPos> stairApproach(List<BlockPos> tiles, Direction heading, int inset) {
        BlockPos first = tiles.getFirst().atY(0);
        int turn = 1;
        while (turn < tiles.size() && first.relative(heading, turn).equals(tiles.get(turn).atY(0))) turn++;
        // Use the straight approach and leave the full turning landing clear.
        int end = Math.max(0, turn - ROAD_EDGE - 1);
        return tiles.subList(Math.min(inset, end), end);
    }

    private static int cornerInset(SectTerrain.Plan plan, SectTerrain.Road road, int stage) {
        boolean junction = plan.roads().stream().anyMatch(other -> (other.from() == stage || other.to() == stage)
                && other.exit(stage).getAxis() != road.exit(stage).getAxis());
        return junction ? MAX_WIDTH - SectTerrain.PLAZA_RADIUS : 0;
    }

    private static void placeSideStreet(Structure.GenerationContext context, List<BlockPos> spine, Direction heading, boolean mountain, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved, List<StructureTemplatePool> facilities, List<Lot> lots) {
        int spurLength = mountain ? LONG_LANE : SHORT_LANE;
        int flankReach = ROAD_EDGE + spurLength + FACILITY_DEPTH;
        int centerMargin = HOUSE_WIDTH / 2;
        if (spine.size() <= flankReach + centerMargin) return;
        RandomSource random = RandomSource.create(context.seed() ^ spine.getFirst().asLong());
        Direction preferredSide = random.nextBoolean() ? heading.getClockWise() : heading.getCounterClockWise();
        Direction preferredTurn = random.nextBoolean() ? heading : heading.getOpposite();
        StructureTemplatePool houses = LargeSectStructure.pool(context, "frontage_house").value();
        for (Direction street : List.of(preferredSide, preferredSide.getOpposite())) {
            for (Direction turn : List.of(preferredTurn, preferredTurn.getOpposite())) {
                int first = turn == heading ? centerMargin : flankReach;
                int last = spine.size() - 1 - (turn == heading ? flankReach : centerMargin);
                int middle = (first + last) / 2;
                for (int row : new int[]{middle, first, last}) {
                    if (!landing(spine, heading, mountain, terrain, row)) continue;
                    Optional<Lot> end = fitLot(context, spine.get(row), street, SIDE_STREET_LENGTH, houses.getRandomTemplate(random), terrain, spacing, reserved);
                    if (end.isEmpty()) continue;
                    ArrayList<BoundingBox> occupied = new ArrayList<>(reserved);
                    reserve(end.get(), occupied);
                    Optional<Lot> side = turnOffStreet(context, end.get().lane(), street, turn, spurLength, facilities.getFirst().getRandomTemplate(random), mountain, terrain, spacing, occupied);
                    if (side.isEmpty()) continue;
                    lots.add(end.get());
                    lots.add(side.get());
                    reserve(end.get(), reserved);
                    reserve(side.get(), reserved);
                    int oppositeRoom = turn == heading ? row : spine.size() - 1 - row;
                    if (oppositeRoom >= flankReach)
                        turnOffStreet(context, end.get().lane(), street, turn.getOpposite(), spurLength, facilities.getLast().getRandomTemplate(random), mountain, terrain, spacing, reserved).ifPresent(other -> {
                            lots.add(other);
                            reserve(other, reserved);
                        });
                    return;
                }
            }
        }
    }

    private static Optional<Lot> turnOffStreet(Structure.GenerationContext context, List<BlockPos> street, Direction heading, Direction turn, int length, StructurePoolElement house, boolean mountain, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved) {
        int margin = FACILITY_WIDTH / 2;
        for (int row = street.size() - 1 - margin; row >= margin; row--)
            if (landing(street, heading, mountain, terrain, row)) {
                Optional<Lot> lot = fitLot(context, street.get(row), turn, length, house, terrain, spacing, reserved);
                if (lot.isPresent()) return lot;
            }
        return Optional.empty();
    }

    private static Optional<Lot> lotInSlot(Structure.GenerationContext context, List<BlockPos> tiles, Direction heading, boolean mountain, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved, int from, int to, Direction facing, StructureTemplatePool pool, Predicate<Lot> allowed) {
        int middle = (from + to - 1) / 2;
        long seed = tiles.get(middle).asLong() ^ context.seed() ^ facing.get3DDataValue();
        StructurePoolElement element = pool.getRandomTemplate(RandomSource.create(seed));
        Vec3i size = element.getSize(context.structureTemplateManager(), Rotation.NONE);
        int margin = size.getX() / 2;
        int first = from + margin;
        int last = to - (size.getX() - margin);
        int maxOffset = Math.max(last - middle, middle - first);
        for (int offset = 0; offset <= maxOffset * 2; offset++) {
            int distance = (offset + 1) / 2;
            int row = middle + (offset % 2 == 0 ? distance : -distance);
            if (row < first || row > last || !landing(tiles, heading, mountain, terrain, row)) continue;
            Optional<Lot> lot = fitLot(context, tiles.get(row), facing, mountain ? LONG_LANE : SHORT_LANE, element, terrain, spacing, reserved);
            if (lot.isPresent() && allowed.test(lot.get())) return lot;
        }
        return Optional.empty();
    }

    private static Optional<Lot> fitLot(Structure.GenerationContext context, BlockPos mouth, Direction facing, int laneLength, StructurePoolElement element, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved) {
        StructureTemplateManager manager = context.structureTemplateManager();
        Vec3i size = element.getSize(manager, Rotation.NONE);
        Direction across = facing.getClockWise();
        BlockPos laneStart = mouth.relative(facing, ROAD_EDGE + 1);
        Rotation rotation = LargeSectStructure.rotation(facing);
        BlockPos origin = LargeSectStructure.templateOrigin(laneStart.relative(facing, laneLength), facing, size.getZ(), size.getX() / 2);
        BoundingBox building = element.getBoundingBox(manager, origin, rotation);
        BoundingBox laneBounds = BoundingBox.fromCorners(laneStart.relative(across, -ROAD_EDGE),
                laneStart.relative(facing, laneLength - 1).relative(across, ROAD_EDGE));
        if (overlaps(building, reserved) || overlaps(laneBounds, reserved)) return Optional.empty();

        int deck = mouth.getY();
        SectTerraces.Range range = SectTerraces.lotRange(building, deck, terrain);
        int rise = Math.min(3, (laneLength - 1) / 2);
        int minY = context.heightAccessor().getMinY() + LargeSectStructure.DECK_HEIGHT;
        int maxY = context.heightAccessor().getMaxY() - (building.maxY() - deck);
        int minimum = Math.max(minY, deck + Math.max(-rise, range.min()));
        int maximum = Math.min(maxY, deck + Math.min(rise, range.max()));
        if (minimum > maximum) return Optional.empty();
        int height = Math.clamp(deck, minimum, maximum);
        List<BlockPos> lane = SectTerrain.gradeRoad(laneStart, height, laneLength, facing, terrain, minY, maxY, 8);
        if (lane.isEmpty() || !spacing.clear(List.of(building, laneBounds))) return Optional.empty();
        int shift = height - deck;
        PoolElementStructurePiece piece = new PoolElementStructurePiece(manager, element, origin.above(shift), element.getGroundLevelDelta(), rotation, building.moved(0, shift, 0), JigsawStructure.DEFAULT_LIQUID_SETTINGS);
        return Optional.of(new Lot(piece, lane, facing, mouth.relative(facing, ROAD_EDGE)));
    }

    static void reserve(Lot lot, List<BoundingBox> reserved) {
        reserved.add(lot.building().getBoundingBox());
        reserved.add(strip(lot.lane(), lot.facing(), ROAD_EDGE));
    }

    private static boolean overlaps(BoundingBox box, List<BoundingBox> reserved) {
        return reserved.stream().anyMatch(other -> other.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()));
    }

    private static boolean landing(List<BlockPos> tiles, Direction heading, boolean mountain, SectTerrain.Ground terrain, int row) {
        int height = tiles.get(row).getY();
        for (int i = row - DOOR_HALF_WIDTH; i <= row + DOOR_HALF_WIDTH; i++)
            if (tiles.get(i).getY() != height || LargeSectStructure.riseDirection(tiles, i, heading) != null || LargeSectStructure.needsBridge(tiles.get(i), heading, terrain, mountain))
                return false;
        return true;
    }

    record MainHall(int stage, Lot lot) {
    }

    private record HallSite(int stage, Direction facing, StructurePoolElement hall, double distance) {
    }

    record Lot(PoolElementStructurePiece building, List<BlockPos> lane, Direction facing, BlockPos curb) {
    }

    public static final class Entrance extends StructurePiece {
        private static final int HEADROOM = 3;

        Entrance(Lot lot) {
            super(SectStructurePieceTypes.ROAD_ENTRANCE.get(), 0, BoundingBox.fromCorners(
                    lot.curb().relative(lot.facing().getClockWise(), -DOOR_HALF_WIDTH),
                    lot.curb().relative(lot.facing().getClockWise(), DOOR_HALF_WIDTH).above(HEADROOM)));
        }

        public Entrance(CompoundTag tag) {
            super(SectStructurePieceTypes.ROAD_ENTRANCE.get(), tag);
            this.boundingBox = new BoundingBox(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ(), this.boundingBox.maxX(), this.boundingBox.minY() + HEADROOM, this.boundingBox.maxZ());
        }

        public BlockPos curb() {
            return this.boundingBox.getCenter().atY(this.boundingBox.minY());
        }

        @Override
        protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        }

        @Override
        public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
            for (BlockPos deck : BlockPos.betweenClosed(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ(), this.boundingBox.maxX(), this.boundingBox.minY(), this.boundingBox.maxZ()))
                if (chunkBounds.isInside(deck)) {
                    level.setBlock(deck, Blocks.POLISHED_ANDESITE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    for (int height = 1; height <= HEADROOM; height++)
                        level.setBlock(deck.above(height), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
        }
    }
}
