package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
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
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.OptionalLong;

/** Saved construction instructions; courtyard rail candidates are handled by the structure finishing pass. */
public final class MountainWorksPiece extends StructurePiece {
    private static final int VERSION = 4;
    private final long fitBudget;
    private static final int LEGACY_STRIDE = 5, STRIDE = 6;
    private final List<MountainWorks.Run> runs, railingCandidates;
    private final Long2ObjectOpenHashMap<List<MountainWorks.Run>> runsByChunk;
    private final BlockPos locator;
    private final OptionalLong campusGate;
    private final OptionalLong campusRoot;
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

    MountainWorksPiece(List<MountainWorks.Run> runs, BlockPos locator, OptionalLong campusRoot, List<SectMapMarker> interests,
                       boolean road, long fitBudget, OptionalLong campusGate) {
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
        var box = MountainWorks.bounds(runs);
        if (sculpt) {
            int reach = SectHeightMap.HALO;
            box = new BoundingBox(box.minX() - reach, box.minY(), box.minZ() - reach,
                    box.maxX() + reach, box.maxY(), box.maxZ() + reach);
        }
        if (locator != null) box.encapsulate(BoundingBox.fromCorners(locator, locator));
        return box;
    }

    public MountainWorksPiece(CompoundTag tag) {
        super(SectStructurePieceTypes.MOUNTAIN_WORKS.get(), tag);
        int version = tag.getIntOr("works_version", 0);
        this.fitBudget = version < 4 ? -1 : tag.getLongOr("fit_budget", 0);
        if (version < 1 || version > VERSION) throw new IllegalArgumentException("Unknown mountain works version");
        int stride = version == 1 ? LEGACY_STRIDE : STRIDE;
        int[] data = tag.getIntArray("columns").orElseThrow();
        if (data.length % stride != 0) throw new IllegalArgumentException("Incomplete mountain works column");
        List<BlockState> palette = version == 1 ? List.of() : tag.read("palette", BlockState.CODEC.listOf()).orElseThrow();
        var roles = MountainWorks.Material.values();
        var list = new ArrayList<MountainWorks.Run>(data.length / stride);
        for (int i = 0; i < data.length; i += stride) {
            var role = roles[data[i + 4]];
            var state = version == 1 ? role.state() : palette.get(data[i + 5]);
            var run = new MountainWorks.Run(data[i], data[i + 1], data[i + 2], data[i + 3], role, state);
            if (!this.boundingBox.isInside(new BlockPos(run.x(), run.low(), run.z()))
                    || !this.boundingBox.isInside(new BlockPos(run.x(), run.high(), run.z())))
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
        return runs.stream().filter(run -> run.material() == MountainWorks.Material.COURTYARD_RAIL).toList();
    }

    void contribute(ChunkPos chunk, SectHeightMap field) {
        if (fitBudget < 0) return;
        int reach = Math.ceilDiv(SectHeightMap.HALO, 16);
        for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
            var local = runsByChunk.get(ChunkPos.pack(chunk.x() + dx, chunk.z() + dz));
            if (local != null) field.include(local);
        }
    }

    public List<MountainWorks.Run> runs() { return this.runs; }
    public boolean hasCampusGate() { return this.campusGate.isPresent(); }
    List<MountainWorks.Run> railingCandidates() { return this.railingCandidates; }
    public OptionalLong campusRoot() { return this.campusRoot; }
    public List<SectMapMarker> mapInterests() { return this.interests; }
    public boolean road() { return this.road; }

    @Override
    public BlockPos getLocatorPosition() {
        if (this.campusGate.isPresent()) return BlockPos.of(this.campusGate.getAsLong());
        return this.locator == null ? super.getLocatorPosition() : this.locator;
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        int[] data = new int[this.runs.size() * STRIDE];
        var palette = new LinkedHashMap<BlockState, Integer>();
        int i = 0;
        for (var run : this.runs) {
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

    private static Long2ObjectOpenHashMap<List<MountainWorks.Run>> indexRuns(List<MountainWorks.Run> runs) {
        var index = new Long2ObjectOpenHashMap<List<MountainWorks.Run>>();
        for (var run : runs) {
            long chunk = ChunkPos.pack(Math.floorDiv(run.x(), 16), Math.floorDiv(run.z(), 16));
            index.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(run);
        }
        return index;
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator, RandomSource random,
                            BoundingBox bounds, ChunkPos chunk, BlockPos pivot) {
        var local = bounds.minX() >= chunk.getMinBlockX() && bounds.maxX() <= chunk.getMaxBlockX()
                && bounds.minZ() >= chunk.getMinBlockZ() && bounds.maxZ() <= chunk.getMaxBlockZ()
                ? this.runsByChunk.getOrDefault(chunk.pack(), List.of()) : this.runs;
        if (local.isEmpty()) return;
        var pos = new BlockPos.MutableBlockPos();
        // Legacy plans already reserved the full depth per adaptive span. New plans
        // share a fixed allowance within this chunk, funding complete footings first.
        var here = this.runsByChunk.getOrDefault(chunk.pack(), List.of());
        long remaining = this.fitBudget < 0 ? Long.MAX_VALUE : this.fitBudget * here.size() / this.runs.size();
        for (var run : here) {
            if (run.material().foundationDepth() == 0 || run.x() < bounds.minX() || run.x() > bounds.maxX()
                    || run.z() < bounds.minZ() || run.z() > bounds.maxZ()) continue;
            remaining -= fitFoundation(level, bounds, pos, run, remaining);
        }
        boolean planting = !this.runs.isEmpty() && this.runs.getFirst().material() == MountainWorks.Material.LANDSCAPE;
        if (planting) {
            // The first run starts at the planned stem. Do not float a tree or overwrite a boulder
            // if the true surface deviates from the cached four-block survey.
            var stem = this.runs.getFirst();
            var root = new BlockPos(stem.x(), stem.low(), stem.z());
            var below = root.below();
            var support = level.getBlockState(below);
            if (!support.isFaceSturdy(level, below, Direction.UP) || (!openSoilSpace(level, root) && !level.getBlockState(root).is(stem.state().getBlock()))) return;
        }
        for (var run : local) {
            if (run.material() == MountainWorks.Material.COURTYARD_RAIL) continue;
            if (run.x() < bounds.minX() || run.x() > bounds.maxX() || run.z() < bounds.minZ() || run.z() > bounds.maxZ()) continue;
            if (run.x() >= chunk.getMinBlockX() && run.x() <= chunk.getMaxBlockX()
                    && run.z() >= chunk.getMinBlockZ() && run.z() <= chunk.getMaxBlockZ()) {
                if (run.material().foundationDepth() != 0) continue;
                if (run.material() == MountainWorks.Material.FIT_CUT) remaining -= fitCut(level, bounds, pos, run, remaining);
            }
            for (int y = Math.max(run.low(), bounds.minY()); y <= Math.min(run.high(), bounds.maxY()); y++) {
                pos.set(run.x(), y, run.z());
                if (level.isOutsideBuildHeight(pos) || planting && !openSoilSpace(level, pos)) continue;
                if (run.material() == MountainWorks.Material.LAMP_BASE) {
                    var below = pos.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                            || !openSoilSpace(level, pos) || !openSoilSpace(level, pos.above())) continue;
                }
                if (run.material() == MountainWorks.Material.LANTERN
                        && (!openSoilSpace(level, pos) || !run.state().canSurvive(level, pos))) continue;
                if (run.material() == MountainWorks.Material.RETAINING_FACING && !canFace(level.getBlockState(pos))) continue;
                level.setBlock(pos, run.state(), 2);
            }
        }
    }

    // Placement only: no neighbor columns, no chunk requests and no new route decisions.
    private static int fitCut(WorldGenLevel level, BoundingBox bounds, BlockPos.MutableBlockPos pos, MountainWorks.Run run, long remaining) {
        int used = 0;
        for (int extra = 1; extra <= MountainWorks.FIT_DEPTH && used < remaining; extra++) {
            pos.set(run.x(), run.high() + extra, run.z());
            if (!bounds.isInside(pos) || level.isOutsideBuildHeight(pos)) break;
            var state = level.getBlockState(pos);
            if (!canFace(state) && !state.is(BlockTags.ICE) && !state.is(Blocks.SNOW_BLOCK)
                    && !state.is(Blocks.POWDER_SNOW) && !state.is(Blocks.SNOW)) break;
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
            var state = level.getBlockState(pos);
            if (!state.is(Blocks.POWDER_SNOW) && state.isFaceSturdy(level, pos, Direction.UP)) {
                bottom = y + 1;
                break;
            }
            if (y < run.low() && (!bounds.isInside(pos) || !state.canBeReplaced() && !state.is(Blocks.POWDER_SNOW) || !state.getFluidState().isEmpty())) break;
        }
        // Without nearby support, never extend the reserved base into a deep cave.
        for (int y = Math.max(bottom, bounds.minY()); y <= Math.min(run.high(), bounds.maxY()); y++) {
            pos.set(run.x(), y, run.z());
            if (!level.isOutsideBuildHeight(pos)) level.setBlock(pos, run.state(), 2);
        }
        return Math.max(0, run.low() - bottom);
    }

    private static boolean canFace(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    private static boolean openSoilSpace(WorldGenLevel level, BlockPos pos) {
        var current = level.getBlockState(pos);
        return current.getFluidState().isEmpty() && current.canBeReplaced();
    }
}
