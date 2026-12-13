package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class SectStairway extends StructurePiece {
    public static final int HALF_WIDTH = 3;
    public static final int COUNTY_ROAD_HALF_WIDTH = 2;
    public static final int COUNTY_SURFACE_CUT = 2;
    private static final int COUNTY_MAX_CUT = 4, COUNTY_GATE_MAX_CUT = 8;
    private static final int MIN_SWITCHBACK_RISE = 3, MAX_SWITCHBACK_RISE = 15;
    private static final int SWITCHBACK_CUT = 3, SWITCHBACK_FILL = 8;
    private static final int HEADROOM = 3;
    private static final int RAIL = 8, RAIL_CONNECTION_SHIFT = 4, RAIL_CONNECTION_MASK = 15, RAIL_DROP_SHIFT = 9;
    private static final int CORNER_LAMP = 1 << 8;
    private static final int BRIDGE = 1 << 13, PIER = 1 << 14;
    private static final int POLISHED_STAIRS = 1 << 15;
    private static final int VILLAGE_PATH = 1 << 16;
    private static final int DEEP_CUT = 1 << 17;
    private static final int UPPER_RAIL = 1 << 18;
    private static final int SURFACE_CLEARANCE = 1 << 19;
    private static final int CLIFF_WALK = 1 << 20, CLIFF_BRACE_SHIFT = 21, CLIFF_WALL_SHIFT = 24;
    private static final int STEP_LANDING = 1 << 26;
    private static final int TIMBER_DOCK = 1 << 27;
    private static final int ROAD_LAMP = 1 << 28;
    private static final int DOCK_ENTRY_STEP = 1 << 29;
    private static final int MOUNTAIN_ROAD = 1 << 30;
    private static final int MOUNTAIN_STONE = 1 << 31;
    public static final int MAX_COUNTY_BRIDGE_LENGTH = 128;
    public static final int MAX_COUNTY_BRIDGE_DEPTH = 12;
    private static final int BRIDGE_CLEARANCE = 3, MAIN_BRIDGE_CLEARANCE = 4;
    private static final int COUNTY_ROAD_FILL = 2, COUNTY_BANK_FILL = 4, COUNTY_BANK_ROWS = 8;
    private static final int COUNTY_EXTRA_GRADING = 3, COUNTY_DETOUR_GRADING = 7;
    private final int[] treads;
    private final boolean slabs;
    private final int clearance;
    private final @Nullable CountyRoute countyRoute;
    private @Nullable CountyRoadMaterials mountainMaterials;
    private final List<CountyDock.Boat> boats;
    private final List<BlockPos> villageStreet;

    public record CountyRoute(long county, long destination, List<AtlasRoadSegment> segments,
                              CountyRoadMaterials materials) {
    }

    public SectStairway(List<Tread> surface) {
        this(surface, true);
    }

    public SectStairway(List<Tread> surface, boolean slabs) {
        this(surface, slabs, null);
    }

    public SectStairway(List<Tread> surface, boolean slabs, @Nullable CountyRoute countyRoute) {
        this(surface, slabs, countyRoute, slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM, Set.of());
    }

    private SectStairway(List<Tread> surface, boolean slabs, @Nullable CountyRoute countyRoute, int clearance, Set<BlockPos> slopedTreads) {
        this(surface, slabs, countyRoute, clearance, slopedTreads, bounds(surface), 0);
    }

    private SectStairway(List<Tread> surface, boolean slabs, @Nullable CountyRoute countyRoute, int clearance,
                         Set<BlockPos> slopedTreads, BoundingBox footprint, int surfaceFlags) {
        super(SectStructurePieceTypes.STAIRWAY.get(), 0, footprint);
        this.slabs = slabs;
        this.clearance = clearance;
        this.countyRoute = countyRoute;
        this.boats = List.of();
        this.villageStreet = List.of();
        this.treads = new int[surface.size() * 4];
        for (int i = 0; i < surface.size(); i++) {
            Tread tread = surface.get(i);
            BlockPos pos = tread.position();
            this.treads[i * 4] = pos.getX();
            this.treads[i * 4 + 1] = pos.getY();
            this.treads[i * 4 + 2] = pos.getZ();
            Direction uphill = tread.rise();
            int rise = uphill == null ? 0 : uphill.get3DDataValue() + 1;
            // Consecutive rising rows need the upper half of the lower stair to reach the next tread.
            boolean steep = tread.roughStep() == 2 || uphill != null && !slopedTreads.isEmpty()
                    && (slopedTreads.contains(pos.relative(uphill).above()) || slopedTreads.contains(pos.relative(uphill.getOpposite()).below()));
            int rail = tread.rail() ? RAIL | tread.railConnections() << RAIL_CONNECTION_SHIFT : 0;
            CountyCliffWalks.Tile ledge = tread.ledge();
            int cliff = ledge == null ? 0 : CLIFF_WALK | ledge.braceDepth() << CLIFF_BRACE_SHIFT
                    | ledge.wall().get2DDataValue() << CLIFF_WALL_SHIFT;
            this.treads[i * 4 + 3] = rise | rail | (tread.cornerLamp() ? CORNER_LAMP : 0) | tread.dropSides() << RAIL_DROP_SHIFT
                    | (tread.bridge() ? BRIDGE : 0) | (tread.pier() ? PIER : 0) | (steep ? POLISHED_STAIRS : 0)
                    | (tread.deepCut() ? DEEP_CUT : 0) | (tread.dock() ? TIMBER_DOCK : 0)
                    | (tread.upperRail() ? UPPER_RAIL : 0)
                    | (tread.surfaceClearance() ? SURFACE_CLEARANCE : 0) | (tread.stepLanding() ? STEP_LANDING : 0)
                    | (tread.dockEntryStep() ? DOCK_ENTRY_STEP : 0) | cliff | surfaceFlags;
        }
    }

    public static SectStairway countyRoadPiece(List<Tread> footprint, Set<BlockPos> occupied, CountyRoute route) {
        return countyRoadPiece(footprint, occupied, route, Set.of());
    }

    public static SectStairway countyRoadPiece(List<Tread> footprint, Set<BlockPos> occupied, CountyRoute route, Set<BlockPos> roadColumns) {
        List<Tread> paving = footprint.stream().filter(tread -> occupied.add(tread.position().atY(0))).toList();
        Set<BlockPos> sloped = footprint.stream().filter(tread -> tread.rise() != null).map(Tread::position).collect(Collectors.toSet());
        SectStairway piece = new SectStairway(paving, true, route, SectTerrain.MAX_ROAD_CUT + COUNTY_EXTRA_GRADING, sloped, bounds(footprint), 0);
        for (int i = 0; i < paving.size(); i++) {
            Tread tread = paving.get(i);
            if (tread.dock() || tread.rise() != null || tread.roughStep() != 0) continue;
            if (tread.bridge()) {
                if (tread.pier()) piece.treads[i * 4 + 3] |= ROAD_LAMP;
                continue;
            }
            if (roadColumns.isEmpty() || route.segments().isEmpty()) continue;
            AtlasRoadSegment first = route.segments().getFirst();
            AtlasRoadSegment last = route.segments().getLast();
            BlockPos pos = tread.position();
            if (Math.max(Math.abs(pos.getX() - first.fromX()), Math.abs(pos.getZ() - first.fromZ())) < 4
                    || Math.max(Math.abs(pos.getX() - last.toX()), Math.abs(pos.getZ() - last.toZ())) < 4) continue;
            Direction wall = tread.ledge() == null ? null : tread.ledge().wall();
            if (SectRailings.isRoadLampPosition(pos.atY(0), wall, roadColumns::contains))
                piece.treads[i * 4 + 3] |= ROAD_LAMP;
        }
        return piece;
    }

    public static SectStairway villagePath(List<Tread> paving) {
        return new SectStairway(paving, false, null, SectTerrain.MAX_ROAD_CUT, Set.of(), bounds(paving), VILLAGE_PATH);
    }

    public int[] packedTreads() {
        return this.treads.clone();
    }

    public static boolean isTimber(int flags) {
        return (flags & (BRIDGE | CLIFF_WALK)) != 0;
    }

    public static int mountainSurfaceHeight(int y, int flags) {
        return 2 * y - ((flags & POLISHED_STAIRS) != 0 ? 1 : 0);
    }

    public static boolean hasRoadLamp(int flags) {
        return (flags & ROAD_LAMP) != 0;
    }

    public static SectStairway mountainRoadPiece(List<Tread> paving, Set<BlockPos> lamps) {
        return mountainRoadPiece(paving, lamps, pos -> false);
    }

    public static SectStairway mountainRoadPiece(List<Tread> paving, Set<BlockPos> lamps, Predicate<BlockPos> stone) {
        return mountainRoadPiece(paving, lamps, stone, null);
    }

    public static SectStairway mountainRoadPiece(List<Tread> paving, Set<BlockPos> lamps, Predicate<BlockPos> stone,
                                                 @Nullable CountyRoadMaterials materials) {
        SectStairway piece = materials == null ? new SectStairway(paving, false)
                : new SectStairway(paving, true, null, HEADROOM, Set.of());
        piece.mountainMaterials = materials;
        for (int i = 0; i < paving.size(); i++) {
            piece.treads[i * 4 + 3] |= MOUNTAIN_ROAD;
            if (stone.test(paving.get(i).position())) piece.treads[i * 4 + 3] |= MOUNTAIN_STONE;
            if (lamps.contains(paving.get(i).position())) piece.treads[i * 4 + 3] |= ROAD_LAMP;
        }
        return piece;
    }

    public static SectStairway plannedPiece(ChunkPos chunk, int[] treads, @Nullable CountyRoute route) {
        return plannedPiece(chunk, treads, route, List.of());
    }

    public static SectStairway plannedPiece(ChunkPos chunk, int[] treads, @Nullable CountyRoute route, List<CountyDock.Boat> boats) {
        return plannedPiece(chunk, treads, route, boats, List.of());
    }

    public static SectStairway plannedPiece(ChunkPos chunk, int[] treads, @Nullable CountyRoute route, List<CountyDock.Boat> boats,
                                            List<BlockPos> villageStreet) {
        if (treads.length == 0 && boats.isEmpty() && villageStreet.isEmpty()) {
            BlockPos center = chunk.getMiddleBlockPosition(0);
            return new SectStairway(BoundingBox.fromCorners(center, center), treads, route, boats, villageStreet);
        }
        List<BlockPos> columns = new ArrayList<>(treads.length / 4 + boats.size() + villageStreet.size());
        for (int i = 0; i < treads.length; i += 4) columns.add(new BlockPos(treads[i], treads[i + 1], treads[i + 2]));
        for (CountyDock.Boat boat : boats) columns.add(boat.water());
        columns.addAll(villageStreet);
        BoundingBox bounds = BoundingBox.encapsulatingPositions(columns).orElseThrow()
                .inflatedBy(0, treads.length == 0 ? 1 : SectGroundPiece.FOUNDATION_DEPTH + 2, 0);
        return new SectStairway(bounds, treads, route, boats, villageStreet);
    }

    private SectStairway(BoundingBox bounds, int[] treads, @Nullable CountyRoute route, List<CountyDock.Boat> boats, List<BlockPos> villageStreet) {
        super(SectStructurePieceTypes.STAIRWAY.get(), 0, bounds);
        this.treads = treads;
        this.slabs = route != null;
        this.clearance = SectTerrain.MAX_ROAD_CUT + (route == null ? 0 : COUNTY_EXTRA_GRADING);
        this.countyRoute = route;
        this.boats = List.copyOf(boats);
        this.villageStreet = List.copyOf(villageStreet);
    }

    public SectStairway(CompoundTag tag) {
        super(SectStructurePieceTypes.STAIRWAY.get(), tag);
        this.treads = tag.getIntArray("treads").orElseThrow();
        this.slabs = tag.getBoolean("slabs").orElseThrow();
        this.clearance = tag.getIntOr("clearance", this.slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM);
        int[] berths = tag.getIntArray("dock_boats").orElseGet(() -> new int[0]);
        ArrayList<CountyDock.Boat> boats = new ArrayList<>(berths.length / 4);
        for (int i = 0; i + 3 < berths.length; i += 4)
            boats.add(new CountyDock.Boat(new BlockPos(berths[i], berths[i + 1], berths[i + 2]), berths[i + 3]));
        this.boats = List.copyOf(boats);
        this.villageStreet = Arrays.stream(tag.getLongArray("village_street").orElseGet(() -> new long[0])).mapToObj(BlockPos::of).toList();
        this.countyRoute = tag.getLong("county_destination").map(destination -> {
            int[] trace = tag.getIntArray("county_trace").filter(values -> values.length % 4 == 0).orElseThrow();
            List<AtlasRoadSegment> segments = new ArrayList<>(trace.length / 4);
            BitSet ferries = BitSet.valueOf(tag.getLongArray("county_ferries").orElseGet(() -> new long[0]));
            for (int i = 0; i < trace.length; i += 4)
                segments.add(new AtlasRoadSegment(trace[i], trace[i + 1], trace[i + 2], trace[i + 3], ferries.get(i / 4)));
            return new CountyRoute(tag.getLong("county_root").orElseThrow(), destination, List.copyOf(segments),
                    tag.read("county_materials", CountyRoadMaterials.CODEC).orElseThrow());
        }).orElse(null);
        this.mountainMaterials = tag.read("mountain_materials", CountyRoadMaterials.CODEC).orElse(null);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putIntArray("treads", this.treads);
        tag.putBoolean("slabs", this.slabs);
        if (!this.boats.isEmpty()) {
            int[] berths = new int[this.boats.size() * 4];
            int i = 0;
            for (CountyDock.Boat boat : this.boats) {
                berths[i++] = boat.water().getX();
                berths[i++] = boat.water().getY();
                berths[i++] = boat.water().getZ();
                berths[i++] = boat.yaw();
            }
            tag.putIntArray("dock_boats", berths);
        }
        if (this.clearance != (this.slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM))
            tag.putInt("clearance", this.clearance);
        if (!this.villageStreet.isEmpty())
            tag.putLongArray("village_street", this.villageStreet.stream().mapToLong(BlockPos::asLong).toArray());
        if (this.mountainMaterials != null)
            tag.store("mountain_materials", CountyRoadMaterials.CODEC, this.mountainMaterials);
        if (this.countyRoute != null) {
            tag.putLong("county_root", this.countyRoute.county());
            tag.putLong("county_destination", this.countyRoute.destination());
            int[] trace = new int[this.countyRoute.segments().size() * 4];
            BitSet ferries = new BitSet();
            int i = 0;
            for (AtlasRoadSegment segment : this.countyRoute.segments()) {
                if (segment.ferry()) ferries.set(i / 4);
                trace[i++] = segment.fromX();
                trace[i++] = segment.fromZ();
                trace[i++] = segment.toX();
                trace[i++] = segment.toZ();
            }
            tag.putIntArray("county_trace", trace);
            if (!ferries.isEmpty()) tag.putLongArray("county_ferries", ferries.toLongArray());
            tag.store("county_materials", CountyRoadMaterials.CODEC, this.countyRoute.materials());
        }
    }

    public @Nullable CountyRoute countyRoute() {
        return this.countyRoute;
    }

    private static boolean mountainGap(WorldGenLevel level, BlockPos.MutableBlockPos cursor, int x, int y, int z) {
        // Older road pieces can infer a timber span from the sampled gap.
        for (int depth = 1; depth <= 3; depth++)
            if (level.getBlockState(cursor.set(x, y - depth, z)).isFaceSturdy(level, cursor, Direction.UP))
                return false;
        return true;
    }

    public List<CountyDock.Boat> boats() {
        return this.boats;
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunk, @NonNull ChunkPos position, @NonNull BlockPos pivot) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        CountyRoadMaterials materials = this.countyRoute == null ? this.mountainMaterials : this.countyRoute.materials();
        RegistryAccess registryAccess = level.registryAccess();
        Map<Identifier, Optional<MaterialSet>> resolved = new HashMap<>();
        Map<BlockPos, Integer> upperDecks = new HashMap<>();
        if (this.mountainMaterials != null) {
            for (int i = 0; i < this.treads.length; i += 4) {
                if ((this.treads[i + 3] & BRIDGE) == 0) continue;
                BlockPos column = new BlockPos(this.treads[i], 0, this.treads[i + 2]);
                upperDecks.merge(column, this.treads[i + 1], Math::min);
            }
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], y = this.treads[i + 1], z = this.treads[i + 2], flags = this.treads[i + 3];
            if (!chunk.intersects(x, z, x, z)) continue;
            boolean cliffWalk = (flags & CLIFF_WALK) != 0;
            boolean mountain = (flags & MOUNTAIN_ROAD) != 0;
            boolean mountainSlabs = mountain && this.mountainMaterials != null;
            boolean bridge = (flags & BRIDGE) != 0 || mountain && this.mountainMaterials == null
                    && (flags & MOUNTAIN_STONE) == 0 && !cliffWalk && mountainGap(level, cursor, x, y, z);
            boolean village = (flags & VILLAGE_PATH) != 0;
            MaterialSet material = materialAt(materials, resolved, registryAccess, x, z, flags);
            int clear = this.treadClearance(flags);
            if (mountainSlabs && !bridge) {
                int upper = upperDecks.getOrDefault(new BlockPos(x, 0, z), Integer.MAX_VALUE);
                clear = openMountainCut(level, cursor, x, y, z, upper);
            }
            if (this.countyRoute != null || village || mountainSlabs && !bridge)
                clearCutStalks(level, cursor, x, y, z, clear);
            SectGroundPiece.prepareColumn(level, cursor, x, z, y - 2, y, y + clear, !bridge && !cliffWalk && !mountain);
            BlockPos.MutableBlockPos floor = cursor.set(x, y, z);
            int rise = flags & 7;
            if (bridge) {
                Block pillar = material == null ? Blocks.SPRUCE_LOG : material.pillar();
                Block slab = material == null ? Blocks.SPRUCE_SLAB : material.slab();
                Block stairs = material == null ? Blocks.SPRUCE_STAIRS : material.stairs();
                if ((flags & PIER) != 0) SectGroundPiece.placePier(level, cursor, x, z, y, pillar);
                if ((flags & TIMBER_DOCK) != 0) {
                    SlabType half = (flags & DOCK_ENTRY_STEP) != 0 ? SlabType.BOTTOM : SlabType.TOP;
                    BlockState surface = rise == 0 ? slab.defaultBlockState().setValue(SlabBlock.TYPE, half)
                            : stairFacing(stairs, rise);
                    if ((flags & PIER) != 0) {
                        surface = pillar.defaultBlockState();
                        level.setBlock(cursor.set(x, y + 1, z), surface, SectGroundPiece.pavingUpdates(level));
                        level.setBlock(cursor.set(x, y + 2, z), Blocks.LANTERN.defaultBlockState(), SectGroundPiece.pavingUpdates(level));
                    }
                    level.setBlock(cursor.set(x, y, z), surface, SectGroundPiece.pavingUpdates(level));
                    continue;
                }
                BlockState deck = mountainSlabs ? mountainSlab(slab, flags)
                        : (flags & (PIER | ROAD_LAMP)) == (PIER | ROAD_LAMP) ? pillar.defaultBlockState()
                        : rise != 0 ? stairFacing(stairs, rise)
                        : (material == null ? Blocks.SPRUCE_PLANKS : material.block()).defaultBlockState();
                level.setBlock(cursor.set(x, y, z), deck, SectGroundPiece.pavingUpdates(level));
                continue;
            }
            if (cliffWalk) {
                CountyCliffWalks.Tile ledge = new CountyCliffWalks.Tile(Direction.from2DDataValue(flags >>> CLIFF_WALL_SHIFT & 3),
                        flags >>> CLIFF_BRACE_SHIFT & 7);
                ledge.placeTimbers(level, floor.immutable(), flags >>> RAIL_DROP_SHIFT & SectRailings.ALL_SIDES,
                        material == null ? Blocks.SPRUCE_LOG : material.pillar());
                BlockState deck = mountainSlabs ? mountainSlab(material == null ? Blocks.SPRUCE_SLAB : material.slab(), flags)
                        : rise == 0 ? (material == null ? Blocks.SPRUCE_PLANKS : material.block()).defaultBlockState()
                        : stairFacing(material == null ? Blocks.SPRUCE_STAIRS : material.stairs(), rise);
                level.setBlock(floor, deck, SectGroundPiece.pavingUpdates(level));
                continue;
            }
            Block foundation = village ? Blocks.DIRT : material == null ? Blocks.STONE_BRICKS : material.block();
            if (mountainSlabs) {
                // Close shallow cave mouths in the roadbed. Always place the continuous, planned pavement.
                BlockPos underside = floor.below(3);
                if (level.getBlockState(underside).canBeReplaced())
                    level.setBlock(underside, Blocks.ANDESITE.defaultBlockState(), SectGroundPiece.pavingUpdates(level));
            }
            level.setBlock(floor.below(2), (village ? Blocks.DIRT : Blocks.ANDESITE).defaultBlockState(), SectGroundPiece.pavingUpdates(level));
            level.setBlock(floor.below(), foundation.defaultBlockState(), SectGroundPiece.pavingUpdates(level));
            BlockState surface = Blocks.POLISHED_ANDESITE.defaultBlockState();
            if (village) surface = Blocks.DIRT_PATH.defaultBlockState();
            else if (mountainSlabs && (rise != 0 || (flags & POLISHED_STAIRS) != 0)) {
                surface = mountainSlab(material == null ? Blocks.POLISHED_ANDESITE_SLAB : material.slab(), flags);
            } else if (material != null) {
                if (rise == 0) surface = CountyRoadPalette.surface(material, level.getSeed(), floor);
                else if ((flags & POLISHED_STAIRS) != 0) surface = stairFacing(material.stairs(), rise);
                else surface = material.slab().defaultBlockState();
            } else if (rise != 0) {
                if (this.slabs && (flags & POLISHED_STAIRS) == 0)
                    surface = Blocks.POLISHED_ANDESITE_SLAB.defaultBlockState();
                else {
                    Block stairs = (flags & POLISHED_STAIRS) != 0 ? Blocks.POLISHED_ANDESITE_STAIRS : Blocks.STONE_BRICK_STAIRS;
                    surface = stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.from3DDataValue(rise - 1));
                }
            }
            level.setBlock(floor, surface, SectGroundPiece.pavingUpdates(level));
            if ((flags & STEP_LANDING) != 0)
                level.setBlock(cursor.set(x, y + 1, z), (material == null ? Blocks.POLISHED_ANDESITE_SLAB : material.slab()).defaultBlockState(),
                        SectGroundPiece.pavingUpdates(level));
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], z = this.treads[i + 2], flags = this.treads[i + 3];
            if ((flags & (RAIL | CORNER_LAMP | ROAD_LAMP)) == 0 || !chunk.intersects(x, z, x, z)) continue;
            int connections = flags >>> RAIL_CONNECTION_SHIFT & RAIL_CONNECTION_MASK;
            int dropSides = flags >>> RAIL_DROP_SHIFT & SectRailings.ALL_SIDES;
            BlockPos.MutableBlockPos post = cursor.set(x, this.treads[i + 1] + 1, z);
            MaterialSet material = materialAt(materials, resolved, registryAccess, x, z, flags);
            if (this.mountainMaterials != null && level.isEmptyBlock(post.below())) continue;
            boolean cliff = (flags & RAIL) != 0 && (this.mountainMaterials != null || (flags & (BRIDGE | CLIFF_WALK)) != 0 ||
                    SectRailings.hasCliff(level, post.below(), dropSides));
            boolean upperRail = cliff && (flags & UPPER_RAIL) != 0;
            if (cliff && level.isEmptyBlock(post)) {
                Block fence = material == null ? Blocks.DARK_OAK_FENCE : material.fence();
                SectRailings.placeFence(level, post, connections, fence);
                // Fence arms connect only within one Y level. Carry the lower post up to the neighboring rail.
                if (upperRail && !level.isOutsideBuildHeight(post.above()) && level.isEmptyBlock(post.above()))
                    SectRailings.placeFence(level, post.above(), connections, fence);
            }
            if ((flags & ROAD_LAMP) != 0)
                SectRailings.placeRoadLamp(level, post.below(), (flags & (BRIDGE | CLIFF_WALK)) != 0, material, upperRail);
            else if ((flags & (BRIDGE | CLIFF_WALK)) == 0 && ((flags & CORNER_LAMP) != 0
                    || this.countyRoute == null && cliff && SectRailings.isLampPosition(post, connections)))
                SectRailings.placeLamp(level, post.below());
        }
        for (CountyDock.Boat boat : this.boats)
            if (chunk.isInside(boat.water())) boat.place(level);
    }

    private static int openMountainCut(WorldGenLevel level, BlockPos.MutableBlockPos cursor, int x, int y, int z, int upperDeck) {
        int limit = Math.min(Math.min(7, upperDeck - 2 - y), level.getMaxY() - y);
        int clear = Math.min(4, limit);
        if (limit <= clear || upperDeck != Integer.MAX_VALUE) return Math.max(HEADROOM, clear);
        for (int rise = clear + 1; rise <= limit; rise++) {
            BlockState state = level.getBlockState(cursor.set(x, y + rise, z));
            if (state.isAir() || state.is(Blocks.SNOW)) return rise;
            if (!SectTerrain.isNaturalTerrain(state)) break;
        }
        return clear;
    }

    private static BlockState mountainSlab(Block slab, int flags) {
        return slab.defaultBlockState().setValue(SlabBlock.TYPE, (flags & POLISHED_STAIRS) == 0 ? SlabType.TOP : SlabType.BOTTOM);
    }

    private static BlockState stairFacing(Block stairs, int rise) {
        return stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.from3DDataValue(rise - 1));
    }

    private static @Nullable MaterialSet materialAt(@Nullable CountyRoadMaterials materials, Map<Identifier, Optional<MaterialSet>> resolved, RegistryAccess registries, int x, int z, int flags) {
        if (materials == null || (flags & VILLAGE_PATH) != 0) return null;
        Identifier id = materials.at(x, z, (flags & TIMBER_DOCK) != 0, (flags & (BRIDGE | CLIFF_WALK)) != 0);
        return resolved.computeIfAbsent(id, key -> Optional.ofNullable(CountyRoadMaterials.resolve(registries, key))).orElse(null);
    }

    public boolean covers(BlockPos pos) {
        for (int i = 0; i < this.treads.length; i += 4)
            if (this.treads[i] == pos.getX() && this.treads[i + 1] == pos.getY() && this.treads[i + 2] == pos.getZ())
                return true;
        return false;
    }

    boolean blocksVegetation(BlockPos pos, boolean footing, int growth) {
        for (BlockPos street : this.villageStreet) {
            if (street.getX() == pos.getX() && street.getZ() == pos.getZ()
                    && SectPaving.vegetationAt(pos.getY(), growth, street.getY(), street.getY() + HEADROOM, footing))
                return true;
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            int y = this.treads[i + 1];
            if (this.treads[i] == pos.getX() && this.treads[i + 2] == pos.getZ() && SectPaving.vegetationAt(pos.getY(), growth, y, y + this.treadClearance(this.treads[i + 3]), footing))
                return true;
        }
        return false;
    }

    private int treadClearance(int flags) {
        if ((flags & SURFACE_CLEARANCE) != 0) return HEADROOM;
        return (flags & DEEP_CUT) == 0 ? this.clearance : SectTerrain.MAX_ROAD_CUT + COUNTY_DETOUR_GRADING;
    }

    private static void clearCutStalks(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int y, int z, int clearance) {
        int top = y + clearance;
        for (int height = y - 2; height <= top; height++) {
            BlockState state = level.getBlockState(pos.set(x, height, z));
            boolean bamboo = state.is(Blocks.BAMBOO) || state.is(Blocks.BAMBOO_SAPLING);
            if (!bamboo && !state.is(BlockTags.LOGS)) continue;
            do {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), SectGroundPiece.pavingUpdates(level));
                if (!bamboo) updateLeavesBeside(level, pos);
                pos.move(Direction.UP);
                state = level.getBlockState(pos);
            } while (bamboo ? state.is(Blocks.BAMBOO) : state.is(BlockTags.LOGS));
            height = pos.getY() - 1;
        }
    }

    private static void updateLeavesBeside(WorldGenLevel level, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (level instanceof WorldGenRegion region) {
                ChunkPos chunk = ChunkPos.containing(neighbor), center = region.getCenter();
                if (Math.abs(chunk.x() - center.x()) > 1 || Math.abs(chunk.z() - center.z()) > 1) continue;
            }
            if (level instanceof ServerLevel server) {
                ChunkPos chunk = ChunkPos.containing(neighbor);
                if (server.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) continue;
            }
            BlockState leaves = level.getBlockState(neighbor);
            if (leaves.is(BlockTags.LEAVES)) level.scheduleTick(neighbor, leaves.getBlock(), 1);
        }
    }

    public void forEachTread(Consumer<BlockPos> consumer) {
        for (int i = 0; i < this.treads.length; i += 4)
            consumer.accept(new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]));
    }

    static Optional<SectStairway> detour(Structure.GenerationContext context, List<BoundingBox> obstacles, List<SectStreetLayout.End> ends, SectTerrain.Ground terrain) {
        for (SectStreetLayout.End start : ends)
            for (SectStreetLayout.End end : ends) {
                if (start.facing().getOpposite() != end.facing() || ends.stream().anyMatch(other -> other != start && other != end && other.connected()))
                    continue;
                Optional<Route> route = plan(start.position(), end.position(), end.facing(), terrain, pos ->
                        canReach(context.chunkPos(), pos) && obstacles.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())));
                if (route.isPresent()) return Optional.of(new SectStairway(route.get().surface()));
            }
        return Optional.empty();
    }

    public static boolean canReach(ChunkPos source, BlockPos pos) {
        return Math.abs(Math.floorDiv(pos.getX(), 16) - source.x()) <= 8 && Math.abs(Math.floorDiv(pos.getZ(), 16) - source.z()) <= 8;
    }

    public static Optional<Route> plan(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < 25 || Math.abs(end.getY() - start.getY()) < 5 || !start.atY(0).relative(forward, distance).equals(end.atY(0)))
            return Optional.empty();
        int firstTurn = distance / 2;
        int backtrack = Math.clamp(distance / 8, 8, 16);
        int returnTurn = firstTurn - backtrack;
        int lastTurn = firstTurn + backtrack;
        for (int separation : new int[]{9, 12, 15}) {
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise())) {
                BlockPos origin = start.atY(0);
                List<BlockPos> waypoints = List.of(origin, origin.relative(forward, firstTurn),
                        origin.relative(forward, firstTurn).relative(side, separation),
                        origin.relative(forward, returnTurn).relative(side, separation),
                        origin.relative(forward, returnTurn).relative(side, separation * 2),
                        origin.relative(forward, lastTurn).relative(side, separation * 2),
                        origin.relative(forward, lastTurn), end.atY(0));
                Optional<Route> route = fit(waypoints, start.getY(), end.getY(), terrain, allowed, 0);
                if (route.isPresent()) return route;
            }
        }
        return Optional.empty();
    }

    public static Optional<Route> bend(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain) {
        int forwardDistance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        BlockPos origin = start.atY(0);
        BlockPos finish = end.atY(0);
        for (int offset : new int[]{0, -8, 8, -16, 16, -24, 24}) {
            int middle = forwardDistance / 2 + offset;
            if (middle < 2 * HALF_WIDTH + 1 || forwardDistance - middle < 2 * HALF_WIDTH + 1) continue;
            BlockPos firstTurn = origin.relative(forward, middle);
            BlockPos secondTurn = finish.relative(forward.getOpposite(), forwardDistance - middle);
            Optional<Route> route = fit(List.of(origin, firstTurn, secondTurn, finish), start.getY(), end.getY(), terrain, _ -> true, 2);
            if (route.isPresent()) return route;
        }
        return Optional.empty();
    }

    public static Optional<Route> bypass(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < 32) return Optional.empty();
        int fold = Math.clamp(distance / 8, 7, 15);
        for (int separation : new int[]{8, 16, 24}) {
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise())) {
                for (int shift : new int[]{0, -fold, fold}) {
                    List<BlockPos> waypoints = switchbackTurns(start.atY(0), end.atY(0), forward, side, distance, distance / 2 + shift, fold, separation, false);
                    Optional<Route> route = fit(waypoints, start.getY(), end.getY(), terrain, allowed, 2).filter(splittable);
                    if (route.isPresent()) return route;
                }
            }
        }
        return Optional.empty();
    }

    public static Optional<Route> connect(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return fit(waypoints.stream().map(pos -> pos.atY(0)).toList(), waypoints.getFirst().getY(), waypoints.getLast().getY(), terrain, allowed, SectTerraces.DISTRICT_MAX_FILL - SectTerraces.MAX_FILL);
    }

    public static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, 0, true, MAX_COUNTY_BRIDGE_LENGTH);
    }

    public static Optional<Route> fitCountyMainRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return fitCountyMainRoad(waypoints, terrain, allowed, MAX_COUNTY_BRIDGE_LENGTH);
    }

    public static Optional<Route> fitCountyDetour(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return fitCountyDetour(waypoints, terrain, allowed, MAX_COUNTY_BRIDGE_LENGTH);
    }

    public static Optional<Route> fitCountyMainRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int maxBridge) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, COUNTY_EXTRA_GRADING, true, maxBridge);
    }

    public static Optional<Route> fitCountyDetour(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int maxBridge) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, COUNTY_DETOUR_GRADING, true, maxBridge);
    }

    public static Optional<Route> fitCountySwitchback(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, COUNTY_DETOUR_GRADING, false, 0, true);
    }

    public static Optional<Route> fitCountyMountainRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int maxBridge) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, COUNTY_DETOUR_GRADING, true, maxBridge, true);
    }

    public static Optional<Route> fitMountainSectSwitchback(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return connectCountyRoad(waypoints, terrain, allowed, 1, COUNTY_DETOUR_GRADING, false, 0, true, COUNTY_SURFACE_CUT);
    }

    public static Optional<Route> fitCountySurfaceRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int maxBridge, boolean switchback) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, 0, true, maxBridge, switchback, COUNTY_SURFACE_CUT);
    }

    public static Optional<Route> fitCountyGateRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain,
                                                    Predicate<BlockPos> allowed, int maxBridge, boolean firstGate, boolean lastGate) {
        return connectCountyRoad(waypoints, terrain, allowed, COUNTY_ROAD_HALF_WIDTH, 0, true, maxBridge, true,
                COUNTY_SURFACE_CUT, false, new GateGrade(firstGate, lastGate));
    }

    private record GateGrade(boolean first, boolean last) {
        int distance(int row, int length) {
            return Math.min(this.first ? row : Integer.MAX_VALUE, this.last ? length - 1 - row : Integer.MAX_VALUE);
        }

        int extraAt(int row, int length) {
            // Match the paved exit's elevation, then taper back to the usual road profile.
            return Math.max(0, SectTerrain.MAX_ROAD_CUT + COUNTY_DETOUR_GRADING - COUNTY_SURFACE_CUT - this.distance(row, length) / 3);
        }
    }

    public static Optional<Route> fitCountyGapBridge(BlockPos from, BlockPos to, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int maxBridge) {
        return fitCountyGapBridge(from, to, terrain, allowed, maxBridge, false);
    }

    public static Optional<Route> fitCountyGapBridge(BlockPos from, BlockPos to, SectTerrain.Ground terrain,
                                                     Predicate<BlockPos> allowed, int maxBridge, boolean raisedGate) {
        return fitGapBridge(from, to, terrain, allowed, maxBridge, raisedGate, false);
    }

    public static Optional<Route> fitMountainSectGapBridge(BlockPos from, BlockPos to, SectTerrain.Ground terrain,
                                                           Predicate<BlockPos> allowed, int maxBridge) {
        return fitGapBridge(from, to, terrain, allowed, maxBridge, false, true);
    }

    private static Optional<Route> fitGapBridge(BlockPos from, BlockPos to, SectTerrain.Ground terrain,
                                                Predicate<BlockPos> allowed, int maxBridge, boolean raisedGate, boolean hillside) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ(), dy = to.getY() - from.getY();
        int length = Math.max(Math.abs(dx), Math.abs(dz));
        if (length < CountyBridgeSpans.MIN_DRY_SPAN || from.atY(0).distSqr(to.atY(0)) > maxBridge * maxBridge
                || !CountyBridgeSpans.dryGrade(length, dy)) return Optional.empty();
        int width = hillside ? COUNTY_ROAD_HALF_WIDTH : countyHalfWidth(dx, dz);
        Optional<Route> bridge = fitGapBridge(from, to, terrain, allowed, length, width, raisedGate, hillside);
        return bridge.isPresent() || hillside || width == COUNTY_ROAD_HALF_WIDTH ? bridge
                : fitGapBridge(from, to, terrain, allowed, length, COUNTY_ROAD_HALF_WIDTH, raisedGate, false);
    }

    private static Optional<Route> fitGapBridge(BlockPos from, BlockPos to, SectTerrain.Ground terrain, Predicate<BlockPos> allowed,
                                                int length, int halfWidth, boolean raisedGate, boolean hillside) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ(), dy = to.getY() - from.getY();
        Direction heading = Math.abs(dx) >= Math.abs(dz)
                ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        List<Row> rows = new ArrayList<>(length + 1);
        int[] heights = new int[length + 1];
        boolean[] bridge = new boolean[length + 1];
        CountyCliffWalks.Ledge[] ledges = new CountyCliffWalks.Ledge[length + 1];
        int drop = 0, deepRows = 0, deepestRun = 0;
        for (int i = 0; i <= length; i++) {
            double fraction = (double) i / length;
            BlockPos center = from.atY(0).offset((int) Math.round(dx * fraction), 0, (int) Math.round(dz * fraction));
            int y = from.getY() + (int) Math.round(dy * Math.clamp((i - 1.0) / (length - 2), 0, 1));
            int width = !hillside && (i == 0 || i == length) ? COUNTY_ROAD_HALF_WIDTH : halfWidth;
            List<BlockPos> floor = row(center, heading, false, false, width);
            Land land = sample(floor, terrain, allowed, true);
            if (land == null || land.wet() && (!hillside || i == 0 || i == length || y - land.water() < MAIN_BRIDGE_CLEARANCE)
                    || land.high() - y > COUNTY_SURFACE_CUT + (hillside ? 3 : 0)
                    || !hillside && y - land.bed() > SectGroundPiece.FOUNDATION_DEPTH - 2) return Optional.empty();
            Row row = new Row(center, heading, floor, land, width);
            rows.add(row);
            heights[i] = y;
            if (i > 0 && i < length || i == 0 && raisedGate && y > land.low() + COUNTY_BANK_FILL) {
                bridge[i] = true;
                drop = Math.max(drop, y - land.mean());
                deepRows = y - land.mean() >= 10 ? deepRows + 1 : 0;
                deepestRun = Math.max(deepestRun, deepRows);
            } else {
                CountyCliffWalks.Ledge ledge = CountyCliffWalks.candidate(row, terrain);
                if (ledge != null && y >= ledge.lower() && y <= ledge.upper()) ledges[i] = ledge;
                else if (y > land.low() + COUNTY_BANK_FILL) return Optional.empty();
            }
        }
        if (hillside && deepestRun < 5 || !CountyBridgeSpans.steepDryGorge(drop, from.atY(0).distSqr(to.atY(0))))
            return Optional.empty();
        Optional<Route> fitted = rasterize(rows, heights, terrain, false, bridge, ledges);
        return !hillside ? fitted : fitted.map(route -> new Route(route.line(), route.surface().stream().map(tread -> {
            BlockPos pos = tread.position();
            boolean pier = tread.pier() && pos.getY() - terrain.solidAt(pos.getX(), pos.getZ()) <= SectGroundPiece.FOUNDATION_DEPTH - 2;
            return new Tread(pos, tread.rise(), tread.railConnections(), tread.cornerLamp(), tread.dropSides(), tread.bridge(),
                    pier, tread.deepCut(), tread.dock(), tread.surfaceClearance(), tread.ledge(), tread.rise() == null ? 0 : 2,
                    tread.dockEntryStep(), tread.upperRail());
        }).toList()));
    }

    public static OptionalInt surveyedCliffDeck(BlockPos center, Direction heading, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        List<BlockPos> floor = row(center, heading, false, false, COUNTY_ROAD_HALF_WIDTH);
        Land land = sample(floor, terrain, allowed, true);
        if (land == null) return OptionalInt.empty();
        CountyCliffWalks.Ledge ledge = CountyCliffWalks.candidate(new Row(center, heading, floor, land, COUNTY_ROAD_HALF_WIDTH), terrain);
        return ledge == null || ledge.lower() > ledge.upper() ? OptionalInt.empty() : OptionalInt.of(ledge.preferred());
    }

    public static Optional<Route> fitCountyVillageJunction(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return connectCountyRoad(waypoints, terrain, allowed, 1, COUNTY_EXTRA_GRADING, false, 0);
    }

    public static Optional<Route> fitCountyRoughRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, boolean dockApproach) {
        int halfWidth = dockApproach ? 1 : COUNTY_ROAD_HALF_WIDTH;
        return connectCountyRoad(waypoints, terrain, allowed, halfWidth, COUNTY_EXTRA_GRADING, false, 0, true, COUNTY_SURFACE_CUT, true);
    }

    public static Optional<Route> connectCountyVillagePath(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return connectCountyRoad(waypoints, terrain, allowed, 1, 0, false, 32);
    }

    private static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int halfWidth, int extraGrading, boolean raisedBridges, int maxBridge) {
        return connectCountyRoad(waypoints, terrain, allowed, halfWidth, extraGrading, raisedBridges, maxBridge, false);
    }

    private static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int halfWidth, int extraGrading, boolean raisedBridges, int maxBridge, boolean switchback) {
        return connectCountyRoad(waypoints, terrain, allowed, halfWidth, extraGrading, raisedBridges, maxBridge,
                switchback, SectTerrain.MAX_ROAD_CUT);
    }

    private static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int halfWidth, int extraGrading, boolean raisedBridges, int maxBridge, boolean switchback, int cutLimit) {
        return connectCountyRoad(waypoints, terrain, allowed, halfWidth, extraGrading, raisedBridges, maxBridge, switchback, cutLimit, false);
    }

    private static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int halfWidth, int extraGrading, boolean raisedBridges, int maxBridge, boolean switchback, int cutLimit, boolean rough) {
        return connectCountyRoad(waypoints, terrain, allowed, halfWidth, extraGrading, raisedBridges, maxBridge, switchback,
                cutLimit, rough, null);
    }

    private static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int halfWidth, int extraGrading, boolean raisedBridges, int maxBridge, boolean switchback, int cutLimit, boolean rough, @Nullable GateGrade gate) {
        if (waypoints.size() < 2) return Optional.empty();
        List<BlockPos> horizontal = waypoints.stream().map(pos -> pos.atY(0)).toList();
        int startY = waypoints.getFirst().getY(), endY = waypoints.getLast().getY();
        boolean widen = halfWidth == COUNTY_ROAD_HALF_WIDTH && hasWideCountyLeg(horizontal);
        if (widen) {
            GradedPath wide = grade(horizontal, startY, endY, terrain, allowed, extraGrading, false, true,
                    halfWidth, true, raisedBridges, maxBridge, switchback, cutLimit, rough, true, gate);
            if (wide != null) {
                Optional<Route> route = rasterize(wide.rows(), wide.heights(), terrain, false, wide.bridges(), wide.ledges());
                if (route.isPresent()) return route;
            }
        }
        GradedPath path = grade(horizontal, startY, endY, terrain, allowed, extraGrading, false, true,
                halfWidth, true, raisedBridges, maxBridge, switchback, cutLimit, rough, false, gate);
        if (path == null) return Optional.empty();
        return rasterize(path.rows(), path.heights(), terrain, false, path.bridges(), path.ledges());
    }

    public static Route countyApproach(BlockPos start, BlockPos end, SectTerrain.Ground terrain) {
        return countyApproach(start, end, terrain, false);
    }

    public static boolean countyGateAcrossGorge(BlockPos start, BlockPos end, SectTerrain.Ground terrain, int maxBridge) {
        Direction out = direction(start, end);
        Direction across = out.getClockWise();
        int y = start.getY();
        // Keep the gate grade when the apron ends over a ravine with a reachable opposite bank.
        int firstDrop = -1, deepest = 0;
        int length = start.atY(0).distManhattan(end.atY(0));
        for (int row = 0; row <= length + Math.min(64, maxBridge); row++) {
            BlockPos center = start.relative(out, row);
            int high = Integer.MIN_VALUE, low = Integer.MAX_VALUE;
            for (int side = -COUNTY_ROAD_HALF_WIDTH; side <= COUNTY_ROAD_HALF_WIDTH; side++) {
                BlockPos lane = center.relative(across, side);
                if (terrain.waterDepth(lane.getX(), lane.getZ()) > 0) return false;
                int height = terrain.at(lane.getX(), lane.getZ());
                high = Math.max(high, height);
                low = Math.min(low, height);
            }
            if (high > y + COUNTY_SURFACE_CUT && row >= length) return false;
            if (y - low > SectGroundPiece.FOUNDATION_DEPTH - 2) return false;
            if (y - high >= 4 && firstDrop < 0) firstDrop = row;
            if (firstDrop < 0) {
                if (row >= length) return false;
                continue;
            }
            deepest = Math.max(deepest, y - high);
            if (y - low <= COUNTY_BANK_FILL) {
                int span = row - firstDrop;
                return firstDrop <= length && row > length && span >= CountyBridgeSpans.MIN_DRY_SPAN && span <= maxBridge
                        && CountyBridgeSpans.steepDryGorge(deepest, (double) span * span);
            }
        }
        return false;
    }

    public static Route countyApproach(BlockPos start, BlockPos end, SectTerrain.Ground terrain, boolean bridgeApproach) {
        Direction heading = direction(start, end);
        int length = start.atY(0).distManhattan(end.atY(0));
        List<Row> rows = new ArrayList<>(length + 1);
        int[] heights = new int[length + 1];
        boolean[] bridges = bridgeApproach ? new boolean[length + 1] : null;
        for (int i = 0; i <= length; i++) {
            BlockPos center = start.atY(0).relative(heading, i);
            heights[i] = start.getY() + Math.round((end.getY() - start.getY()) * (float) i / length);
            int height = heights[i];
            if (bridges != null)
                bridges[i] = height - terrain.at(center.getX(), center.getZ()) >= 4;
            rows.add(new Row(center, heading, row(center, heading, false, false, HALF_WIDTH), new Land(height, height, height), HALF_WIDTH));
        }
        return rasterize(rows, heights, terrain, false, bridges, null).orElseThrow();
    }

    public static SectStairway countyApproachPiece(Route approach, int cut) {
        Set<BlockPos> slopedTreads = approach.surface().stream().filter(tread -> tread.rise() != null)
                .map(Tread::position).collect(Collectors.toSet());
        SectStairway piece = new SectStairway(approach.surface(), true, null, cut + HEADROOM, slopedTreads);
        for (int i = 3; i < piece.treads.length; i += 4)
            if ((piece.treads[i] & (BRIDGE | PIER)) == (BRIDGE | PIER)) piece.treads[i] |= ROAD_LAMP;
        return piece;
    }

    public static Optional<Route> compactLink(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        GradedPath path = grade(waypoints.stream().map(pos -> pos.atY(0)).toList(), waypoints.getFirst().getY(),
                waypoints.getLast().getY(), terrain, allowed, 0, true, true);
        return path == null ? Optional.empty() : rasterize(path.rows(), path.heights(), terrain, true);
    }

    public static Optional<Route> switchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        return switchbacks(start, end, forward, terrain, allowed, splittable, false);
    }

    public static Optional<Route> shortSwitchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        return switchbacks(start, end, forward, terrain, allowed, splittable, true);
    }

    private static Optional<Route> switchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable, boolean shortLink) {
        int rise = Math.abs(end.getY() - start.getY());
        if (rise < MIN_SWITCHBACK_RISE || rise > MAX_SWITCHBACK_RISE) return Optional.empty();
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < (shortLink ? 22 : 32) || !start.atY(0).relative(forward, distance).equals(end.atY(0)))
            return Optional.empty();
        BlockPos origin = start.atY(0);
        BlockPos finish = end.atY(0);
        int middle = distance / 2;
        int fold = Math.min(distance - 16, Math.clamp(distance / 8, 7, 15));
        Route best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int separation : new int[]{6, 9, 12})
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise()))
                for (int shift : new int[]{0, -fold, fold})
                    for (boolean folded : new boolean[]{true, false}) {
                        List<BlockPos> waypoints = switchbackTurns(origin, finish, forward, side, distance, middle + shift, fold, separation, folded);
                        GradedPath path = grade(waypoints, start.getY(), end.getY(), terrain, allowed, 0, true, shortLink);
                        if (path == null) continue;
                        int cost = path.cost() + 2 * path.rows().size();
                        if (cost >= bestCost) continue;
                        Optional<Route> route = rasterize(path.rows(), path.heights(), terrain, true).filter(splittable);
                        if (route.isPresent()) {
                            best = route.get();
                            bestCost = cost;
                        }
                    }
        return Optional.ofNullable(best);
    }

    private static List<BlockPos> switchbackTurns(BlockPos origin, BlockPos finish, Direction forward, Direction side, int distance, int middle, int fold, int separation, boolean folded) {
        int entryRow = Math.clamp(middle - (folded ? 0 : fold), folded ? fold + 4 : 5, distance - 12);
        int exitRow = Math.clamp(middle + (folded ? fold : 2L * fold), entryRow + 5, distance - 5);
        BlockPos entry = origin.relative(forward, entryRow);
        BlockPos exit = finish.relative(forward.getOpposite(), distance - exitRow);
        BlockPos firstTurn = entry.relative(side, separation);
        List<BlockPos> turns = new ArrayList<>(8);
        Collections.addAll(turns, origin, entry, firstTurn);
        BlockPos lastTurn = firstTurn.relative(forward, exitRow - entryRow);
        if (folded) {
            BlockPos returnTurn = firstTurn.relative(forward.getOpposite(), fold);
            Collections.addAll(turns, returnTurn, returnTurn.relative(side, separation));
            lastTurn = lastTurn.relative(side, separation);
        }
        if (!lastTurn.equals(exit)) Collections.addAll(turns, lastTurn, exit);
        turns.add(finish);
        return turns;
    }

    private static Optional<Route> fit(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int terrainAllowance) {
        GradedPath path = grade(waypoints, startY, endY, terrain, allowed, terrainAllowance, false, false);
        return path == null ? Optional.empty() : rasterize(path.rows(), path.heights(), terrain, false);
    }

    private static @Nullable GradedPath grade(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int terrainAllowance, boolean narrow, boolean levelEntry) {
        return grade(waypoints, startY, endY, terrain, allowed, terrainAllowance, narrow, levelEntry, HALF_WIDTH, false, false, 0, false,
                SectTerrain.MAX_ROAD_CUT, false, false, null);
    }

    private static @Nullable GradedPath grade(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int terrainAllowance, boolean narrow, boolean levelEntry, int halfWidth, boolean county, boolean raisedBridges, int maxBridge, boolean switchback, int cutLimit, boolean rough, boolean widen, @Nullable GateGrade gate) {
        if (waypoints.size() < 2) return null;
        List<BlockPos> line = new ArrayList<>();
        List<Direction> headings = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        List<Integer> bends = new ArrayList<>();
        for (int i = 0; i < waypoints.size() - 1; i++) {
            BlockPos from = waypoints.get(i), to = waypoints.get(i + 1);
            int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            int length = Math.max(Math.abs(dx), Math.abs(dz));
            if (length == 0 || !county && dx != 0 && dz != 0) return null;
            Direction heading = Math.abs(dx) >= Math.abs(dz)
                    ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
            int width = widen ? countyHalfWidth(dx, dz) : halfWidth;
            boolean bend = i > 0 && (!switchback || headings.getLast() != heading);
            boolean turn = bend && headings.getLast() != heading;
            if (bend) bends.add(line.size());
            for (int step = 0; step < length; step++) {
                line.add(from.offset((int) Math.round(dx * (double) step / length), 0,
                        (int) Math.round(dz * (double) step / length)));
                headings.add(heading);
                widths.add((county ? turn : bend) && step == 0 ? Math.max(width, widths.getLast()) : width);
            }
        }
        line.add(waypoints.getLast());
        headings.add(headings.getLast());
        widths.set(0, halfWidth);
        widths.add(halfWidth);

        int sign = endY >= startY ? 1 : -1;
        List<Row> rows = new ArrayList<>(line.size());
        int[] lower = new int[line.size()];
        int[] upper = new int[line.size()];
        int[] rise = new int[line.size()];
        int cut = narrow ? SWITCHBACK_CUT : SectTerrain.MAX_ROAD_CUT;
        int fill = narrow ? SWITCHBACK_FILL : SectTerraces.MAX_FILL + terrainAllowance;
        for (int i = 0; i < line.size(); i++) {
            BlockPos center = line.get(i);
            Direction heading = headings.get(i);
            int width = widths.get(i);
            List<BlockPos> floor = row(center, heading, !county && bends.contains(i), narrow, width);
            if (county && i > 0 && headings.get(i - 1) != heading)
                roundCountyTurn(floor, center, heading, halfWidth);
            Land land = sample(floor, terrain, allowed, county);
            if (land == null) return null;
            rows.add(new Row(center, heading, floor, land, width));
            if (!county) {
                int minDeck = land.high() - cut;
                int maxDeck = land.low() + fill;
                lower[i] = sign > 0 ? minDeck : -maxDeck;
                upper[i] = sign > 0 ? maxDeck : -minDeck;
                if (lower[i] > upper[i]) return null;
            }
            int landing = switchback ? 2 : narrow ? 3 : HALF_WIDTH + 1;
            boolean atGate = gate != null && gate.extraAt(i, line.size()) > 0;
            boolean afterStart = i > (levelEntry && (gate == null || !gate.first()) ? 1 : 0);
            boolean beforeEnd = i < line.size() - 1 || gate != null && gate.last();
            if (afterStart && beforeEnd && (gate == null && switchback || narrow || i % 2 == 0 || atGate) && canRise(i, bends, landing))
                rise[i] = 1;
            if (rough && rise[i] == 1 && i > 2 && i + 2 < line.size()
                    && center.equals(line.get(i - 1).relative(heading)) && !land.wet() && !rows.get(i - 1).land().wet()
                    && Math.abs(land.mean() - rows.get(i - 1).land().mean()) >= 2)
                rise[i] = 2;
        }
        if (county) {
            List<CountyBridgeSpans.Span> spans = CountyBridgeSpans.crossings(rows, raisedBridges, maxBridge, terrain);
            if (spans == null) return null;
            CountyCliffWalks.Ledge[] ledges = halfWidth == COUNTY_ROAD_HALF_WIDTH || switchback && halfWidth == 1
                    ? CountyCliffWalks.survey(rows, terrain) : null;
            GradedPath result = gradeCrossings(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, spans,
                    raisedBridges, maxBridge, ledges, gate);
            if (result != null && maxBridge >= CountyBridgeSpans.MIN_DRY_SPAN)
                CountyBridgeSpans.replaceDryFill(rows, result.heights(), result.bridges(), result.ledges(), maxBridge, terrain);
            return result;
        }
        int length = rows.size();
        if (!narrow) {
            int[] land = rows.stream().mapToInt(row -> row.land().mean() * sign).toArray();
            int[] heights = SectTerrain.gradeDryRoad(lower, upper, rise, land, startY * sign, endY * sign);
            if (heights.length == 0) return null;
            for (int i = 0; i < heights.length; i++) heights[i] *= sign;
            return new GradedPath(rows, heights, 0);
        }
        if (!pin(lower, upper, 0, startY * sign) || !pin(lower, upper, length - 1, endY * sign)) return null;
        for (int i = length - 2; i >= 0; i--) {
            lower[i] = Math.max(lower[i], lower[i + 1] - rise[i + 1]);
            upper[i] = Math.min(upper[i], upper[i + 1]);
            if (lower[i] > upper[i]) return null;
        }
        return smoothSwitchback(rows, lower, upper, rise, startY, endY, sign);
    }

    private static @Nullable GradedPath gradeCrossings(List<Row> rows, int[] lower, int[] upper, int[] rise, int startY, int endY, int cutLimit, int terrainAllowance, List<CountyBridgeSpans.Span> spans, boolean raisedBridges, int maxBridge, CountyCliffWalks.Ledge @Nullable [] ledges, @Nullable GateGrade gate) {
        int clearance = raisedBridges ? MAIN_BRIDGE_CLEARANCE : BRIDGE_CLEARANCE;
        if (raisedBridges && maxBridge > 0) {
            List<CountyBridgeSpans.Span> highBanks = CountyBridgeSpans.slopedCrossings(rows, spans, maxBridge, true);
            List<CountyBridgeSpans.Span> gorges = CountyBridgeSpans.withDrySpans(rows, highBanks, maxBridge, ledges);
            for (List<CountyBridgeSpans.Span> candidate : Stream.of(gorges, highBanks, spans).distinct().toList()) {
                if (candidate.stream().noneMatch(CountyBridgeSpans.Span::raised)) continue;
                GradedPath high = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, candidate, true, clearance, ledges, false, gate);
                if (high != null) return high;
            }
            if (!spans.isEmpty()) {
                List<CountyBridgeSpans.Span> slopes = CountyBridgeSpans.slopedCrossings(rows, spans, maxBridge, false);
                if (!slopes.equals(highBanks) && !slopes.equals(spans)) {
                    GradedPath high = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, slopes, true, clearance, ledges, false, gate);
                    if (high != null) return high;
                }
            }
            List<CountyBridgeSpans.Span> previous = spans;
            for (int drop : new int[]{4, 8, 12}) {
                List<CountyBridgeSpans.Span> lowerDecks = CountyBridgeSpans.lowerDecks(rows, spans, maxBridge, drop);
                if (lowerDecks.equals(previous)) continue;
                GradedPath high = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, lowerDecks, true, clearance, ledges, false, gate);
                if (high != null) return high;
                previous = lowerDecks;
            }
        }
        GradedPath preferred = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, 0, spans, false, clearance, ledges, false, gate);
        if (preferred == null && terrainAllowance != 0)
            preferred = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, spans, false, clearance, ledges, false, gate);
        if (preferred != null || spans.isEmpty()) return preferred;
        preferred = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, spans, false, clearance, ledges, true, gate);
        if (preferred != null || !raisedBridges) return preferred;
        preferred = gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, spans, false, BRIDGE_CLEARANCE, ledges, false, gate);
        return preferred != null ? preferred : gradeCounty(rows, lower, upper, rise, startY, endY, cutLimit, terrainAllowance, spans, false, BRIDGE_CLEARANCE, ledges, true, gate);
    }

    private static @Nullable GradedPath gradeCounty(List<Row> rows, int[] lower, int[] upper, int[] steps, int startY, int endY, int cutLimit, int extraGrading, List<CountyBridgeSpans.Span> spans, boolean raised, int clearance, CountyCliffWalks.Ledge @Nullable [] ledges, boolean slopedLow, @Nullable GateGrade gate) {
        int length = rows.size();
        boolean[] bridge = new boolean[length];
        boolean[] bank = new boolean[length];
        int[] ground = new int[length];
        if (!spans.isEmpty()) steps = steps.clone();
        if (ledges != null && !spans.isEmpty()) ledges = ledges.clone();
        for (CountyBridgeSpans.Span span : spans) {
            if (span.dry() && !raised) continue;
            boolean high = raised && span.raised();
            int start = high ? span.firstBank() + 1 : span.firstWet();
            int end = high ? span.lastBank() - 1 : span.lastWet();
            Arrays.fill(bridge, start, end + 1, true);
            if (!high) {
                int spacing = Math.max(CountyBridgeSpans.STEP_SPACING, Math.ceilDiv(end - start, 8));
                for (int row = start + 1; row <= end; row++)
                    steps[row] = slopedLow && (row - start) % spacing == spacing / 2 ? 1 : 0;
            }
            Arrays.fill(bank, Math.max(0, start - COUNTY_BANK_ROWS), Math.min(length, end + COUNTY_BANK_ROWS + 1), true);
            if (ledges != null) {
                // The deck and its two abutments own their rows; dry approaches still follow the hillside.
                int first = high ? (span.dry() ? start : span.firstBank()) : Math.max(0, start - 1);
                int last = high ? (span.dry() ? end : span.lastBank()) : Math.min(length - 1, end + 1);
                Arrays.fill(ledges, first, last + 1, null);
            }
        }
        if (ledges != null && Arrays.stream(steps).anyMatch(step -> step == 2)) {
            steps = steps.clone();
            for (int i = 1; i < length; i++)
                if (ledges[i - 1] != null || ledges[i] != null) steps[i] = Math.min(1, steps[i]);
        }
        for (int i = 0; i < length; i++) {
            Land land = rows.get(i).land();
            CountyCliffWalks.Ledge ledge = ledges == null ? null : ledges[i];
            if (ledge != null) {
                lower[i] = ledge.lower();
                upper[i] = ledge.upper();
                ground[i] = ledge.preferred();
                continue;
            }
            lower[i] = land.high() - Math.min(COUNTY_MAX_CUT, cutLimit + extraGrading);
            int extraFill = bank[i] ? Math.min(1, extraGrading) : (extraGrading + 1) / 2;
            upper[i] = land.low() + (bank[i] ? COUNTY_BANK_FILL : COUNTY_ROAD_FILL) + extraFill;
            ground[i] = land.mean();
            if (land.wet()) {
                lower[i] = Math.max(lower[i], land.water() + clearance);
                upper[i] = Math.min(Math.max(upper[i], land.water() + clearance + 2), land.bed() + SectGroundPiece.FOUNDATION_DEPTH - 2);
                ground[i] = Math.max(ground[i], lower[i]);
            } else if (gate != null) {
                int extra = gate.extraAt(i, length);
                int maxCut = Math.max(COUNTY_MAX_CUT, COUNTY_GATE_MAX_CUT - gate.distance(i, length));
                lower[i] = land.high() - Math.min(maxCut, cutLimit + extraGrading + extra);
                upper[i] = Math.min(upper[i] + extra, land.bed() + SectGroundPiece.FOUNDATION_DEPTH - 2);
            }
        }
        if (raised) for (CountyBridgeSpans.Span span : spans) {
            if (!span.raised()) continue;
            for (int row = span.firstBank(); row <= span.lastBank(); row++) {
                int y = span.height(row);
                lower[row] = upper[row] = ground[row] = y;
                if (row > span.firstBank()) steps[row] = Math.abs(y - lower[row - 1]);
            }
        }
        for (int i = 0; i < length; i++) if (lower[i] > upper[i]) return null;
        int[] heights = SectTerrain.gradeCountyRoad(lower, upper, steps, ground, bridge, startY, endY);
        return heights.length == 0 ? null : new GradedPath(rows, heights, 0, bridge, ledges);
    }

    private static boolean canRise(int index, List<Integer> bends, int landing) {
        return bends.stream().noneMatch(bend -> Math.abs(bend - index) <= landing);
    }

    private static boolean hasWideCountyLeg(List<BlockPos> points) {
        for (int i = 1; i < points.size(); i++) {
            BlockPos from = points.get(i - 1), to = points.get(i);
            if (countyHalfWidth(to.getX() - from.getX(), to.getZ() - from.getZ()) > COUNTY_ROAD_HALF_WIDTH) return true;
        }
        return false;
    }

    private static int countyHalfWidth(int dx, int dz) {
        int rows = Math.max(Math.abs(dx), Math.abs(dz));
        if (rows == 0) return COUNTY_ROAD_HALF_WIDTH;
        // Rows align to the dominant axis, so their projected width shrinks on a diagonal.
        int nominal = 2 * COUNTY_ROAD_HALF_WIDTH + 1;
        return (int) Math.round((nominal * Math.hypot(dx, dz) / rows - 1) / 2);
    }

    private static List<BlockPos> row(BlockPos center, Direction heading, boolean bend, boolean narrow, int halfWidth) {
        ArrayList<BlockPos> result = new ArrayList<>();
        int min = narrow ? -1 : -halfWidth;
        int max = narrow ? 2 : halfWidth;
        if (bend)
            for (int dx = min; dx <= max; dx++)
                for (int dz = min; dz <= max; dz++)
                    result.add(center.offset(dx, 0, dz));
        else {
            Direction across = narrow ? (heading.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST) : heading.getClockWise();
            for (int width = min; width <= max; width++) result.add(center.relative(across, width));
        }
        return result;
    }

    private static void roundCountyTurn(List<BlockPos> floor, BlockPos center, Direction heading, int halfWidth) {
        // The transverse row already covers the center. Fill the turning radius without adding a square apron.
        double radiusSquared = (halfWidth + .5) * (halfWidth + .5);
        for (int dx = -halfWidth; dx <= halfWidth; dx++)
            for (int dz = -halfWidth; dz <= halfWidth; dz++)
                if (heading.getAxis().choose(dx, 0, dz) != 0 && dx * dx + dz * dz <= radiusSquared)
                    floor.add(center.offset(dx, 0, dz));
    }

    private static @Nullable Land sample(List<BlockPos> floor, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, boolean county) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, sum = 0, water = Integer.MIN_VALUE, bed = Integer.MAX_VALUE;
        for (BlockPos cell : floor) {
            int x = cell.getX(), z = cell.getZ();
            if (!allowed.test(cell)) return null;
            int depth = terrain.waterDepth(x, z);
            if (depth > 0 && (!county || depth > MAX_COUNTY_BRIDGE_DEPTH
                    && (depth > SectGroundPiece.FOUNDATION_DEPTH - 2 - BRIDGE_CLEARANCE || !terrain.allowsCountyBridge(x, z))))
                return null;
            int ground = terrain.at(x, z);
            if (depth > 0) water = Math.max(water, ground);
            bed = Math.min(bed, ground - depth);
            low = Math.min(low, ground);
            high = Math.max(high, ground);
            sum += ground;
        }
        return new Land(low, high, Math.floorDiv(sum, floor.size()), water, bed);
    }

    private static GradedPath smoothSwitchback(List<Row> rows, int[] lower, int[] upper, int[] rise, int startY, int endY, int sign) {
        // Each row chooses a level tread or a single step towards the destination. Charge more
        // for consecutive steps, while leaving them available where the hillside needs them.
        int length = rows.size();
        int maxCost = Integer.MAX_VALUE / 2;
        byte[][] steps = new byte[length - 1][];
        int[] nextCosts = new int[2];
        for (int i = length - 2; i >= 0; i--) {
            int[] costs = new int[2 * (upper[i] - lower[i] + 1)];
            steps[i] = new byte[costs.length];
            Land land = rows.get(i).land();
            int ideal = startY + (int) Math.round((endY - startY) * (double) i / (length - 1));
            for (int height = lower[i]; height <= upper[i]; height++) {
                int y = height * sign;
                int cut = Math.max(0, land.high() - y);
                int rowCost = 3 * cut * cut + 3 * Math.abs(land.mean() - y) + Math.abs(ideal - y);
                int index = 2 * (height - lower[i]);
                for (int previous = 0; previous <= 1; previous++) {
                    int best = maxCost;
                    for (int change = 0; change <= rise[i + 1]; change++) {
                        int next = height + change;
                        if (next < lower[i + 1] || next > upper[i + 1]) continue;
                        int cost = nextCosts[2 * (next - lower[i + 1]) + change] + 4 * previous * change;
                        if (cost < best) {
                            best = cost;
                            steps[i][index + previous] = (byte) change;
                        }
                    }
                    costs[index + previous] = best + rowCost;
                }
            }
            nextCosts = costs;
        }
        int[] heights = new int[length];
        int height = startY * sign;
        int previous = 0;
        for (int i = 0; i < steps.length; i++) {
            heights[i] = height * sign;
            previous = steps[i][2 * (height - lower[i]) + previous];
            height += previous;
        }
        heights[length - 1] = endY;
        return new GradedPath(rows, heights, nextCosts[0]);
    }

    private static boolean pin(int[] lower, int[] upper, int at, int y) {
        if (y < lower[at] || y > upper[at]) return false;
        lower[at] = upper[at] = y;
        return true;
    }

    private static Optional<Route> rasterize(List<Row> rows, int[] heights, SectTerrain.Ground terrain, boolean narrow) {
        return rasterize(rows, heights, terrain, narrow, null, null);
    }

    private static Optional<Route> rasterize(List<Row> rows, int[] heights, SectTerrain.Ground terrain, boolean narrow, boolean @Nullable [] bridges, CountyCliffWalks.Ledge @Nullable [] ledges) {
        Map<BlockPos, Tread> floor = new HashMap<>();
        List<BlockPos> line = new ArrayList<>(rows.size());
        Set<BlockPos> openings = new HashSet<>();
        openings.addAll(rows.getFirst().floor());
        openings.addAll(rows.getLast().floor());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = heights[i];
            CountyCliffWalks.Ledge ledge = ledges == null ? null : ledges[i];
            line.add(row.center().atY(y));
            Direction rise = null;
            if (i > 0 && heights[i - 1] < y)
                rise = row.heading();
            else if (i + 1 < rows.size() && heights[i + 1] < y)
                rise = row.heading().getOpposite();
            boolean stepLanding = i > 0 && heights[i - 1] == y + 2 || i + 1 < rows.size() && heights[i + 1] == y + 2;
            boolean stepStair = i > 0 && heights[i - 1] == y - 2 || i + 1 < rows.size() && heights[i + 1] == y - 2;
            for (BlockPos tile : row.floor()) {
                int dx = tile.getX() - row.center().getX();
                int dz = tile.getZ() - row.center().getZ();
                int across = row.heading().getAxis() == Direction.Axis.X ? dz : dx;
                boolean border = narrow ? across == -1 || across == 2 : Math.abs(dx) == row.halfWidth() || Math.abs(dz) == row.halfWidth();
                boolean bridge = bridges != null && bridges[i];
                int cut = 0;
                if (bridges != null) {
                    cut = row.land().high() - y;
                    if (cut > HEADROOM) cut = terrain.at(tile.getX(), tile.getZ()) - y;
                }
                boolean deepCut = cut > SectTerrain.MAX_ROAD_CUT + COUNTY_EXTRA_GRADING;
                boolean surfaceClearance = bridges != null && !bridge && cut <= HEADROOM;
                Tread tread = new Tread(tile.atY(y), border ? null : rise, -1, false, 0, bridge, false, deepCut, false, surfaceClearance,
                        ledge == null ? null : ledge.tile(row, tile), border ? 0 : stepLanding ? 1 : stepStair ? 2 : 0);
                Tread previous = floor.putIfAbsent(tile, tread);
                if (previous != null && previous.position().getY() != y) return Optional.empty();
                if (previous != null && bridge && !previous.bridge()) floor.put(tile, tread);
                else if (previous != null && ledge != null && !previous.bridge() && !previous.walkway())
                    floor.put(tile, tread);
            }
        }
        if (bridges != null) markBridgePiers(rows, bridges, floor);
        floor.replaceAll((column, tread) -> {
            // Resolve adjacent slopes before the county road is split into chunk pieces.
            if (bridges != null && tread.rise() != null && tread.roughStep() == 0) {
                Direction uphill = tread.rise();
                Tread higher = floor.get(column.relative(uphill)), lower = floor.get(column.relative(uphill.getOpposite()));
                if (slopedNeighbor(tread, higher, 1) || slopedNeighbor(tread, lower, -1))
                    tread = new Tread(tread.position(), uphill, tread.railConnections(), tread.cornerLamp(), tread.dropSides(),
                            tread.bridge(), tread.pier(), tread.deepCut(), tread.dock(), tread.surfaceClearance(), tread.ledge(), 2);
            }
            boolean opening = openings.contains(column);
            CountyCliffWalks.Tile ledge = tread.ledge();
            Direction walkwayEdge = ledge == null ? null : ledge.wall().getOpposite();
            if (opening && walkwayEdge == null) return tread;
            boolean lamp = bridges == null && tread.rise() == null && innerCorner(column, tread.position().getY(), floor);
            int dropSides = 0;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                if (opening && direction != walkwayEdge) continue;
                BlockPos outside = column.relative(direction);
                if (!floor.containsKey(outside) && (tread.bridge() || direction == walkwayEdge
                        || tread.position().getY() - terrain.at(outside.getX(), outside.getZ()) >= SectRailings.DROP_FOR_FENCE))
                    dropSides |= SectRailings.connection(direction);
            }
            if (dropSides == 0 && !lamp) return tread;
            return new Tread(tread.position(), tread.rise(), dropSides == 0 ? -1 : 0, lamp, dropSides, tread.bridge(), tread.pier(), tread.deepCut(), tread.dock(), tread.surfaceClearance(), tread.ledge(), tread.roughStep());
        });
        Map<BlockPos, Integer> corners = bridges == null ? Map.of() : railingCorners(floor, openings);
        List<Tread> surface = floor.values().stream()
                .map(tread -> finishRailing(tread, floor, corners, bridges != null))
                .sorted(Comparator.comparing(Tread::position))
                .toList();
        return Optional.of(new Route(List.copyOf(line), surface));
    }

    private static boolean slopedNeighbor(Tread tread, @Nullable Tread neighbor, int step) {
        return neighbor != null && neighbor.rise() != null && neighbor.position().getY() == tread.position().getY() + step;
    }

    private static void markBridgePiers(List<Row> rows, boolean[] bridges, Map<BlockPos, Tread> floor) {
        for (int first = 0; first < rows.size(); first++) {
            if (!bridges[first]) continue;
            int end = first;
            while (end < rows.size() && bridges[end]) end++;
            int middle = (first + end - 1) / 2, fallback = -1;
            boolean placed = false;
            for (int i = first; i < end; i++) {
                Row row = rows.get(i);
                Direction across = row.heading().getClockWise();
                BlockPos left = row.center().relative(across, row.halfWidth());
                BlockPos right = row.center().relative(across.getOpposite(), row.halfWidth());
                if (floor.containsKey(left.relative(across)) || floor.containsKey(right.relative(across.getOpposite())))
                    continue;
                if (SectGroundPiece.isPierRow(row.heading().getAxis(), row.center().getX(), row.center().getZ())) {
                    placePierPair(floor, left, right);
                    placed = true;
                } else if (fallback < 0 || Math.abs(i - middle) < Math.abs(fallback - middle)) fallback = i;
            }
            if (!placed && fallback >= 0) {
                Row row = rows.get(fallback);
                Direction across = row.heading().getClockWise();
                placePierPair(floor, row.center().relative(across, row.halfWidth()), row.center().relative(across.getOpposite(), row.halfWidth()));
            }
            first = end - 1;
        }
    }

    private static void placePierPair(Map<BlockPos, Tread> floor, BlockPos left, BlockPos right) {
        for (BlockPos edge : List.of(left, right)) {
            floor.compute(edge, (k, tread) -> new Tread(tread.position(), null, tread.railConnections(), tread.cornerLamp(), tread.dropSides(),
                    true, true, tread.deepCut(), tread.dock(), tread.surfaceClearance(), tread.ledge(), tread.roughStep()));
        }
    }

    private static Map<BlockPos, Integer> railingCorners(Map<BlockPos, Tread> floor, Set<BlockPos> openings) {
        Map<BlockPos, Integer> connections = new HashMap<>();
        for (Map.Entry<BlockPos, Tread> entry : floor.entrySet()) {
            BlockPos column = entry.getKey();
            Tread corner = entry.getValue();
            if ((!corner.bridge() && !corner.walkway()) || openings.contains(column)) continue;
            for (Direction first : Direction.Plane.HORIZONTAL) {
                Direction second = first.getClockWise();
                if (floor.containsKey(column.relative(first).relative(second))) continue;
                BlockPos a = column.relative(first), b = column.relative(second);
                if (!railingFaces(floor.get(a), corner, second) || !railingFaces(floor.get(b), corner, first)) continue;
                connections.merge(column, SectRailings.connection(first) | SectRailings.connection(second), (x, y) -> x | y);
                connections.merge(a, SectRailings.connection(first.getOpposite()), (x, y) -> x | y);
                connections.merge(b, SectRailings.connection(second.getOpposite()), (x, y) -> x | y);
            }
        }
        return connections;
    }

    private static boolean railingFaces(@Nullable Tread edge, Tread corner, Direction side) {
        return edge != null && edge.rail() && (edge.walkway() || (edge.dropSides() & SectRailings.connection(side)) != 0)
                && Math.abs(edge.position().getY() - corner.position().getY()) <= 1;
    }

    private static Tread finishRailing(Tread tread, Map<BlockPos, Tread> floor, Map<BlockPos, Integer> corners, boolean county) {
        BlockPos pos = tread.position(), column = pos.atY(0);
        int corner = corners.getOrDefault(column, 0);
        if (!tread.rail() && corner == 0) return tread;
        int connections = corner | (tread.rail() ? railConnections(pos, floor) : 0);
        boolean upper = false;
        if (county) for (Direction direction : Direction.Plane.HORIZONTAL) {
            if ((connections & SectRailings.connection(direction)) != 0 && floor.get(column.relative(direction)).position().getY() == pos.getY() + 1) {
                upper = true;
                break;
            }
        }
        return new Tread(pos, tread.rise(), connections, tread.cornerLamp(), tread.dropSides(), tread.bridge(), tread.pier(),
                tread.deepCut(), tread.dock(), tread.surfaceClearance(), tread.ledge(), tread.roughStep(), tread.dockEntryStep(), upper);
    }

    private static boolean innerCorner(BlockPos column, int height, Map<BlockPos, Tread> floor) {
        int missingDiagonals = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            Tread adjacent = floor.get(column.relative(side));
            if (adjacent == null || adjacent.position().getY() != height) return false;
            if (!floor.containsKey(column.relative(side).relative(side.getClockWise()))) missingDiagonals++;
        }
        return missingDiagonals == 1;
    }

    private static int railConnections(BlockPos position, Map<BlockPos, Tread> floor) {
        return SectRailings.connections(position.atY(0), floor::containsKey, neighbor -> {
            Tread other = floor.get(neighbor);
            return other != null && other.rail() && Math.abs(other.position().getY() - position.getY()) <= 1;
        });
    }

    static Direction direction(BlockPos from, BlockPos to) {
        if (from.getX() != to.getX()) return to.getX() > from.getX() ? Direction.EAST : Direction.WEST;
        return to.getZ() > from.getZ() ? Direction.SOUTH : Direction.NORTH;
    }

    private static BoundingBox bounds(List<Tread> surface) {
        return BoundingBox.encapsulatingPositions(surface.stream().map(Tread::position).toList()).orElseThrow().inflatedBy(0, SectGroundPiece.FOUNDATION_DEPTH + 2, 0);
    }

    record Land(int low, int high, int mean, int water, int bed) {
        private Land(int low, int high, int mean) {
            this(low, high, mean, Integer.MIN_VALUE, low);
        }

        boolean wet() {
            return this.water != Integer.MIN_VALUE;
        }
    }

    record Row(BlockPos center, Direction heading, List<BlockPos> floor, Land land, int halfWidth) {
    }

    private record GradedPath(List<Row> rows, int[] heights, int cost, boolean @Nullable [] bridges,
                              CountyCliffWalks.Ledge @Nullable [] ledges) {
        GradedPath(List<Row> rows, int[] heights, int cost) {
            this(rows, heights, cost, null, null);
        }
    }

    public record Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides,
                        boolean bridge, boolean pier, boolean deepCut, boolean dock, boolean surfaceClearance,
                        CountyCliffWalks.@Nullable Tile ledge, int roughStep, boolean dockEntryStep,
                        boolean upperRail) {
        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides, boolean bridge, boolean pier, boolean deepCut, boolean dock, boolean surfaceClearance, CountyCliffWalks.@Nullable Tile ledge, int roughStep, boolean dockEntryStep) {
            this(position, rise, railConnections, cornerLamp, dropSides, bridge, pier, deepCut, dock, surfaceClearance, ledge, roughStep, dockEntryStep, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides, boolean bridge, boolean pier, boolean deepCut, boolean dock, boolean surfaceClearance, CountyCliffWalks.@Nullable Tile ledge, int roughStep) {
            this(position, rise, railConnections, cornerLamp, dropSides, bridge, pier, deepCut, dock, surfaceClearance, ledge, roughStep, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides, boolean bridge, boolean pier, boolean deepCut, boolean dock, boolean surfaceClearance) {
            this(position, rise, railConnections, cornerLamp, dropSides, bridge, pier, deepCut, dock, surfaceClearance, null, 0);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides, boolean bridge, boolean pier, boolean deepCut, boolean dock) {
            this(position, rise, railConnections, cornerLamp, dropSides, bridge, pier, deepCut, dock, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides, boolean bridge, boolean pier, boolean deepCut) {
            this(position, rise, railConnections, cornerLamp, dropSides, bridge, pier, deepCut, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections) {
            this(position, rise, railConnections, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp) {
            this(position, rise, railConnections, cornerLamp, 0);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides) {
            this(position, rise, railConnections, cornerLamp, dropSides, false, false, false);
        }

        public boolean rail() {
            return this.railConnections >= 0;
        }

        public boolean walkway() {
            return this.ledge != null;
        }

        public boolean stepLanding() {
            return this.roughStep == 1;
        }
    }

    public record Route(List<BlockPos> line, List<Tread> surface) {
        public BoundingBox bounds() {
            return SectStairway.bounds(this.surface);
        }
    }
}
