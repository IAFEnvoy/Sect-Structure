package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.world.site.RuinSkin;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

/**
 * Saved construction instructions; courtyard rail candidates are handled by the structure finishing pass.
 */
public final class MountainWorksPiece extends StructurePiece {
    private static final int VERSION = 4, STRIDE = 6;
    private final long fitBudget;
    private final List<MountainWorks.Run> runs, railingCandidates;
    private final Long2ObjectMap<List<MountainWorks.Run>> runsByChunk;
    private final BlockPos locator;
    private final OptionalLong campusGate, campusRoot;
    private final List<SectMapMarker> interests;
    private final boolean road;

    public MountainWorksPiece(List<MountainWorks.Run> runs) {
        this(runs, null, OptionalLong.empty(), List.of(), false);
    }

    MountainWorksPiece(List<MountainWorks.Run> runs, BlockPos locator, OptionalLong campusRoot, List<SectMapMarker> interests, boolean road) {
        this(runs, locator, campusRoot, interests, road, -1);
    }

    MountainWorksPiece(List<MountainWorks.Run> runs, BlockPos locator, OptionalLong campusRoot, List<SectMapMarker> interests, boolean road, long fitBudget) {
        this(runs, locator, campusRoot, interests, road, fitBudget, OptionalLong.empty());
    }

    MountainWorksPiece(List<MountainWorks.Run> runs, BlockPos locator, OptionalLong campusRoot, List<SectMapMarker> interests, boolean road, long fitBudget, OptionalLong campusGate) {
        super(SectStructurePieceTypes.MOUNTAIN_WORKS.get(), 0, bounds(runs, locator, fitBudget >= 0));
        this.campusGate = campusGate;
        this.fitBudget = fitBudget;
        this.runs = List.copyOf(runs);
        this.railingCandidates = collectRailings(this.runs);
        this.runsByChunk = indexRuns(this.runs);
        this.locator = locator;
        this.campusRoot = campusRoot;
        this.interests = List.copyOf(interests);
        this.road = road;
    }

    private static BoundingBox bounds(List<MountainWorks.Run> runs, BlockPos locator, boolean sculpt) {
        if (runs.isEmpty()) return BoundingBox.fromCorners(locator, locator);
        BoundingBox box = MountainWorks.bounds(runs);
        if (sculpt) {
            int reach = SectHeightMap.NEAR;
            box = new BoundingBox(box.minX() - reach, box.minY(), box.minZ() - reach, box.maxX() + reach, box.maxY(), box.maxZ() + reach);
        }
        if (locator != null) box.encapsulate(BoundingBox.fromCorners(locator, locator));
        return box;
    }

    public MountainWorksPiece(CompoundTag tag) {
        super(SectStructurePieceTypes.MOUNTAIN_WORKS.get(), tag);
        int version = tag.getInt("works_version").orElseThrow();
        if (version != VERSION) throw new IllegalArgumentException("Unsupported mountain works version: " + version);
        this.fitBudget = tag.getLong("fit_budget").orElseThrow();
        int[] data = tag.getIntArray("columns").orElseThrow();
        if (data.length % STRIDE != 0) throw new IllegalArgumentException("Incomplete mountain works column");
        List<BlockState> palette = tag.read("palette", BlockState.CODEC.listOf()).orElseThrow();
        MountainWorks.Material[] roles = MountainWorks.Material.values();
        ArrayList<MountainWorks.Run> list = new ArrayList<>(data.length / STRIDE);
        for (int i = 0; i < data.length; i += STRIDE) {
            MountainWorks.Material role = roles[data[i + 4]];
            BlockState state = palette.get(data[i + 5]);
            // Older palettes stored both hanging and standing lanterns at the same material ordinal.
            if (role == MountainWorks.Material.LIGHT && state.is(Blocks.LANTERN) && state.getValue(BlockStateProperties.HANGING))
                state = role.state();
            MountainWorks.Run run = new MountainWorks.Run(data[i], data[i + 1], data[i + 2], data[i + 3], role, state);
            if (!this.boundingBox.isInside(new BlockPos(run.x(), run.low(), run.z())) || !this.boundingBox.isInside(new BlockPos(run.x(), run.high(), run.z())))
                throw new IllegalArgumentException("Mountain works column outside saved bounds");
            list.add(run);
        }
        this.runs = List.copyOf(list);
        this.railingCandidates = collectRailings(this.runs);
        this.runsByChunk = indexRuns(this.runs);
        this.locator = tag.getLong("locator").map(BlockPos::of).orElse(null);
        this.campusGate = tag.getLong("campus_gate").map(OptionalLong::of).orElseGet(OptionalLong::empty);
        this.campusRoot = tag.getLong("campus_root").map(OptionalLong::of).orElseGet(OptionalLong::empty);
        this.interests = tag.read("interests", SectMapMarker.LIST_CODEC).orElse(List.of());
        this.road = tag.getBooleanOr("road", false);
    }

    private static List<MountainWorks.Run> collectRailings(List<MountainWorks.Run> runs) {
        return runs.stream().filter(run -> switch (run.material()) {
            case COURTYARD_RAIL, RAIL -> true;
            case LIGHT -> run.state().is(Blocks.LANTERN);
            default -> false;
        }).toList();
    }

    void extendShoulder(ChunkPos anchor, BlockPos center, int reach) {
        if (this.road || this.fitBudget < 0 || this.runs.isEmpty()) return;
        int extra = SectHeightMap.HALO - SectHeightMap.NEAR;
        BoundingBox box = this.boundingBox;
        // Retain the mandatory apron. Optional blending must never invalidate a district start.
        box.encapsulate(new BoundingBox(
                Math.max(box.minX() - extra, Math.max(anchor.getMinBlockX() - 128, center.getX() - reach)), box.minY(),
                Math.max(box.minZ() - extra, Math.max(anchor.getMinBlockZ() - 128, center.getZ() - reach)),
                Math.min(box.maxX() + extra, Math.min(anchor.getMaxBlockX() + 128, center.getX() + reach)), box.maxY(),
                Math.min(box.maxZ() + extra, Math.min(anchor.getMaxBlockZ() + 128, center.getZ() + reach))));
    }

    void contribute(ChunkPos chunk, SectHeightMap field) {
        if (this.fitBudget < 0) return;
        int reach = Math.ceilDiv(SectHeightMap.HALO, 16);
        for (int dz = -reach; dz <= reach; dz++)
            for (int dx = -reach; dx <= reach; dx++) {
                List<MountainWorks.Run> local = this.runsByChunk.get(ChunkPos.pack(chunk.x() + dx, chunk.z() + dz));
                if (local != null) field.include(local, this.boundingBox);
            }
    }

    public List<MountainWorks.Run> runs() {
        return this.runs;
    }

    public List<MountainWorks.Run> runsIn(ChunkPos chunk) {
        return this.runsByChunk.getOrDefault(chunk.pack(), List.of());
    }

    public boolean hasCampusGate() {
        return this.campusGate.isPresent();
    }

    List<MountainWorks.Run> railingCandidates() {
        return this.railingCandidates;
    }

    public OptionalLong campusRoot() {
        return this.campusRoot;
    }

    public List<SectMapMarker> mapInterests() {
        return this.interests;
    }

    public boolean road() {
        return this.road;
    }

    @Override
    public @NonNull BlockPos getLocatorPosition() {
        if (this.campusGate.isPresent()) return BlockPos.of(this.campusGate.getAsLong());
        return this.locator == null ? super.getLocatorPosition() : this.locator;
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        int[] data = new int[this.runs.size() * STRIDE];
        Object2IntMap<BlockState> palette = new Object2IntLinkedOpenHashMap<>();
        int i = 0;
        for (MountainWorks.Run run : this.runs) {
            data[i++] = run.x();
            data[i++] = run.z();
            data[i++] = run.low();
            data[i++] = run.high();
            data[i++] = run.material().ordinal();
            data[i++] = palette.computeIfAbsent(run.state(), ignored -> palette.size());
        }
        tag.putInt("works_version", VERSION);
        tag.putLong("fit_budget", this.fitBudget);
        tag.putIntArray("columns", data);
        tag.store("palette", BlockState.CODEC.listOf(), List.copyOf(palette.keySet()));
        if (this.locator != null) tag.putLong("locator", this.locator.asLong());
        this.campusGate.ifPresent(gate -> tag.putLong("campus_gate", gate));
        this.campusRoot.ifPresent(root -> tag.putLong("campus_root", root));
        if (!this.interests.isEmpty()) tag.store("interests", SectMapMarker.LIST_CODEC, this.interests);
        if (this.road) tag.putBoolean("road", true);
    }

    private static Long2ObjectMap<List<MountainWorks.Run>> indexRuns(List<MountainWorks.Run> runs) {
        Long2ObjectMap<List<MountainWorks.Run>> index = new Long2ObjectOpenHashMap<>();
        for (MountainWorks.Run run : runs) {
            long chunk = ChunkPos.pack(Math.floorDiv(run.x(), 16), Math.floorDiv(run.z(), 16));
            index.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(run);
        }
        return index;
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, BoundingBox bounds, ChunkPos chunk, @NonNull BlockPos pivot) {
        List<MountainWorks.Run> local = bounds.minX() >= chunk.getMinBlockX() && bounds.maxX() <= chunk.getMaxBlockX()
                && bounds.minZ() >= chunk.getMinBlockZ() && bounds.maxZ() <= chunk.getMaxBlockZ()
                ? this.runsByChunk.getOrDefault(chunk.pack(), List.of()) : this.runs;
        if (local.isEmpty()) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Unbounded plans may use the full available footing depth. Bounded plans
        // share a fixed allowance within this chunk, funding complete footings first.
        List<MountainWorks.Run> here = this.runsByChunk.getOrDefault(chunk.pack(), List.of());
        long remaining = this.fitBudget < 0 ? Long.MAX_VALUE : this.fitBudget * here.size() / this.runs.size();
        for (MountainWorks.Run run : here) {
            if (run.material().foundationDepth() == 0 || run.x() < bounds.minX() || run.x() > bounds.maxX()
                    || run.z() < bounds.minZ() || run.z() > bounds.maxZ()) continue;
            remaining -= fitFoundation(level, bounds, pos, run, remaining);
        }
        boolean planting = !this.runs.isEmpty() && this.runs.getFirst().material() == MountainWorks.Material.LANDSCAPE;
        if (planting) {
            // The first run starts at the planned stem. Do not float a tree or overwrite a boulder
            // if the true surface deviates from the cached four-block survey.
            MountainWorks.Run stem = this.runs.getFirst();
            BlockPos root = new BlockPos(stem.x(), stem.low(), stem.z());
            BlockPos below = root.below();
            BlockState support = level.getBlockState(below);
            if (!support.isFaceSturdy(level, below, Direction.UP) || (!openSoilSpace(level, root) && !level.getBlockState(root).is(stem.state().getBlock())))
                return;
        }
        // A surveyed bank may intersect the deck. Only clear natural material in its reserved envelope.
        LongSet deckColumns = new LongOpenHashSet(), blockedDecks = new LongOpenHashSet();
        if (this.road) {
            for (MountainWorks.Run run : local) {
                if (run.material() != MountainWorks.Material.DECK && run.material() != MountainWorks.Material.WALKWAY)
                    continue;
                deckColumns.add(ChunkPos.pack(run.x(), run.z()));
                if (!bounds.isInside(pos.set(run.x(), run.high(), run.z()))) continue;
                boolean bank = true;
                for (int dy = 0; dy <= MountainRoadworks.HEADROOM; dy++) {
                    pos.set(run.x(), run.high() + dy, run.z());
                    if (openRoadSpace(level, pos)) bank = false;
                    else if (!bank || !SectTerrain.isNaturalTerrain(level.getBlockState(pos))) {
                        blockedDecks.add(pos.set(run.x(), run.high(), run.z()).asLong());
                        break;
                    }
                }
            }
        }
        // Survey before writing any piers. A shallow dry bank gets a solid road bed,
        // including the strip supporting the guard rail. Never fill a lower crossing.
        LongSet approaches = new LongOpenHashSet();
        if (this.road) for (MountainWorks.Run run : here) {
            if (run.material() != MountainWorks.Material.DECK && run.material() != MountainWorks.Material.WALKWAY)
                continue;
            BlockPos top = new BlockPos(run.x(), run.high(), run.z());
            if (!bounds.isInside(top) || blockedDecks.contains(top.asLong())) continue;
            int depth = bankDepth(level, top);
            if (depth < 0 || !bounds.isInside(top.below(depth)) || remaining < depth) continue;
            approaches.add(top.asLong());
            for (int dy = 1; dy <= depth; dy++)
                level.setBlock(top.below(dy), Blocks.STONE_BRICKS.defaultBlockState(), 2);
            remaining -= depth;
        }
        // Place ceiling lights after their ceiling and the entire cut, regardless of run order.
        List<BlockPos> lamps = new ArrayList<>();
        for (MountainWorks.Run run : local) {
            if (run.material() == MountainWorks.Material.COURTYARD_RAIL) continue;
            if (run.material() == MountainWorks.Material.LIGHT && RuinSkin.omitLight(run.state())) continue;
            if (!blockedDecks.isEmpty() && switch (run.material()) {
                case DECK, WALKWAY -> blockedDecks.contains(pos.set(run.x(), run.high(), run.z()).asLong());
                case PIER -> blockedDecks.contains(pos.set(run.x(), run.high() + 1, run.z()).asLong());
                case RAIL, LIGHT -> {
                    int below = run.material() == MountainWorks.Material.LIGHT ? 2 : 1;
                    // A stepped railing may have a second fence above the lower post.
                    yield blockedDecks.contains(pos.set(run.x(), run.low() - below, run.z()).asLong())
                            || blockedDecks.contains(pos.set(run.x(), run.low() - below - 1, run.z()).asLong());
                }
                case AIR, FIT_CUT -> blockedDecks.contains(pos.set(run.x(), run.low() - 1, run.z()).asLong());
                default -> false;
            }) continue;
            if (run.x() < bounds.minX() || run.x() > bounds.maxX() || run.z() < bounds.minZ() || run.z() > bounds.maxZ())
                continue;
            boolean elevated = deckColumns.contains(ChunkPos.pack(run.x(), run.z()));
            if (run.x() >= chunk.getMinBlockX() && run.x() <= chunk.getMaxBlockX() && run.z() >= chunk.getMinBlockZ() && run.z() <= chunk.getMaxBlockZ()) {
                if (run.material().foundationDepth() != 0) continue;
                if (!elevated && run.material() == MountainWorks.Material.FIT_CUT)
                    remaining -= fitCut(level, bounds, pos, run, remaining);
            }
            for (int y = Math.max(run.low(), bounds.minY()); y <= Math.min(run.high(), bounds.maxY()); y++) {
                pos.set(run.x(), y, run.z());
                if (level.isOutsideBuildHeight(pos) || planting && !openSoilSpace(level, pos)) continue;
                if (elevated && switch (run.material()) {
                    case AIR, FIT_CUT -> !deckSpace(level, pos);
                    case PIER -> !level.getBlockState(pos).canBeReplaced();
                    default -> false;
                }) continue;
                if (run.material() == MountainWorks.Material.RAIL && !openRoadSpace(level, pos)
                        && !level.getBlockState(pos).is(run.state().getBlock())) continue;
                if (run.material() == MountainWorks.Material.LAMP_BASE) {
                    BlockPos below = pos.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP) || !openSoilSpace(level, pos) || !openSoilSpace(level, pos.above()))
                        continue;
                }
                if (run.material() == MountainWorks.Material.LIGHT && run.state().is(Blocks.OCHRE_FROGLIGHT)) {
                    lamps.add(pos.immutable());
                    continue;
                }
                if (run.material() == MountainWorks.Material.LIGHT && (!openSoilSpace(level, pos)
                        || level.getBlockState(pos.below()).isAir()
                        || run.state().is(Blocks.LANTERN) && !level.getBlockState(pos.below()).is(BlockTags.FENCES)
                        || !run.state().canSurvive(level, pos)))
                    continue;
                if (run.material() == MountainWorks.Material.RETAINING_FACING && !level.getBlockState(pos).is(SectBlockTags.RETAINING_FACING_REPLACEABLE))
                    continue;
                BlockState state = run.state();
                if ((run.material() == MountainWorks.Material.DECK || run.material() == MountainWorks.Material.WALKWAY)
                        && approaches.contains(pos.asLong())) state = stoneTread(state);
                level.setBlock(pos, state, 2);
            }
            // Both stone cuts and decks can enter a bank missed by the terrain survey.
            if (elevated && (run.material() == MountainWorks.Material.FIT_CUT
                    || run.material() == MountainWorks.Material.AIR)
                    && run.high() - run.low() + 1 == MountainRoadworks.TUNNEL_HEIGHT
                    && Math.floorMod(run.x() + 3 * run.z(), MountainRoadworks.TUNNEL_LIGHT_SPACING) == 0) {
                BlockPos lamp = new BlockPos(run.x(), run.high(), run.z());
                if (bounds.isInside(lamp) && SectTerrain.isNaturalTerrain(level.getBlockState(lamp.above())))
                    lamps.add(lamp);
            }
        }
        BlockState ceilingLight = MountainWorks.Material.LIGHT.state();
        for (BlockPos lamp : lamps) {
            if (deckSpace(level, lamp) && level.getBlockState(lamp.above()).isFaceSturdy(level, lamp.above(), Direction.DOWN))
                level.setBlock(lamp, ceilingLight, 2);
        }
    }

    private static int bankDepth(WorldGenLevel level, BlockPos top) {
        if (!level.getFluidState(top).isEmpty()) return -1;
        for (int dy = 1; dy <= MountainRoadworks.TUNNEL_HEIGHT; dy++)
            if (!openRoadSpace(level, top.above(dy))) return -1;
        for (int dy = 1; dy <= 3; dy++) {
            BlockPos below = top.below(dy);
            BlockState state = level.getBlockState(below);
            if (!state.getFluidState().isEmpty()) return -1;
            if (SectTerrain.isNaturalTerrain(state) && state.isFaceSturdy(level, below, Direction.UP)) return dy - 1;
            if (!state.canBeReplaced()) return -1;
        }
        return -1;
    }

    private static BlockState stoneTread(BlockState state) {
        if (state.hasProperty(BlockStateProperties.STAIRS_SHAPE))
            return Blocks.STONE_BRICK_STAIRS.withPropertiesOf(state);
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) return Blocks.STONE_BRICK_SLAB.withPropertiesOf(state);
        return Blocks.STONE_BRICKS.defaultBlockState();
    }

    private static boolean deckSpace(WorldGenLevel level, BlockPos pos) {
        return openRoadSpace(level, pos) || SectTerrain.isNaturalTerrain(level.getBlockState(pos));
    }

    // Placement only: no neighbor columns, no chunk requests and no new route decisions.
    private static int fitCut(WorldGenLevel level, BoundingBox bounds, BlockPos.MutableBlockPos pos, MountainWorks.Run run, long remaining) {
        int used = 0;
        for (int extra = 1; extra <= MountainWorks.FIT_DEPTH && used < remaining; extra++) {
            pos.set(run.x(), run.high() + extra, run.z());
            if (!bounds.isInside(pos) || level.isOutsideBuildHeight(pos)) break;
            BlockState state = level.getBlockState(pos);
            if (!state.is(SectBlockTags.RETAINING_FACING_REPLACEABLE) && !state.is(BlockTags.ICE) && !state.is(Blocks.SNOW_BLOCK) && !state.is(Blocks.POWDER_SNOW) && !state.is(Blocks.SNOW))
                break;
            level.setBlock(pos, run.state(), 2);
            used++;
        }
        return used;
    }

    private static int fitFoundation(WorldGenLevel level, BoundingBox bounds, BlockPos.MutableBlockPos pos, MountainWorks.Run run, long remaining) {
        // The envelope is a maximum, not an instruction to replace an existing hillside with stone.
        int bottom = run.low();
        for (int y = run.high(); y >= run.low() - Math.min(remaining, run.material().foundationDepth()) - 1; y--) {
            pos.set(run.x(), y, run.z());
            if (level.isOutsideBuildHeight(pos)) break;
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.POWDER_SNOW) && state.isFaceSturdy(level, pos, Direction.UP)) {
                bottom = y + 1;
                break;
            }
            if (y < run.low() && (!bounds.isInside(pos) || !state.canBeReplaced() && !state.is(Blocks.POWDER_SNOW) || !state.getFluidState().isEmpty()))
                break;
        }
        // Without nearby support, never extend the reserved base into a deep cave.
        for (int y = Math.max(bottom, bounds.minY()); y <= Math.min(run.high(), bounds.maxY()); y++) {
            pos.set(run.x(), y, run.z());
            if (!level.isOutsideBuildHeight(pos)) level.setBlock(pos, run.state(), 2);
        }
        return Math.max(0, run.low() - bottom);
    }

    private static boolean openRoadSpace(WorldGenLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return false;
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && (state.isAir() || state.is(Blocks.SNOW) || state.is(Blocks.BAMBOO)
                || state.is(Blocks.BAMBOO_SAPLING) || state.is(SectBlockTags.GROUND_COVER));
    }

    private static boolean openSoilSpace(WorldGenLevel level, BlockPos pos) {
        BlockState current = level.getBlockState(pos);
        return current.getFluidState().isEmpty() && current.canBeReplaced();
    }
}
