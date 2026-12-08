package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.structure.SectStructurePlacementTypes;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class SectPlacement extends RandomSpreadStructurePlacement {
    public static final int MAX_DISTRICT_SPACING = 10;
    public static final int MIN_DISTRICT_SPACING = 5;
    public static final int MAIN_DISTRICT_COUNT = 4;
    public static final int DISTRICT_OFFSET = 2;
    public static final int DEFAULT_EXPANSION_ITERATIONS = 1;
    public static final int MAIN_REACH = MAX_DISTRICT_SPACING * (MAIN_DISTRICT_COUNT - 1);
    private static final int MAX_EXPANSION_ITERATIONS = 128;
    static final ResourceKey<Structure> DEFAULT_PRIMARY = ResourceKey.create(Registries.STRUCTURE, Sect.id("large"));
    public static final MapCodec<SectPlacement> CODEC = RecordCodecBuilder.<SectPlacement>mapCodec(i -> i.group(
            ResourceKey.codec(Registries.STRUCTURE).fieldOf("distinct").forGetter(SectPlacement::distinctStructure),
            Codec.intRange(1, 4096).fieldOf("spacing").forGetter(SectPlacement::spacing),
            Codec.intRange(0, 4095).fieldOf("separation").forGetter(SectPlacement::separation),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("salt").forGetter(SectPlacement::salt),
            RandomSpreadType.CODEC.optionalFieldOf("spread_type", RandomSpreadType.LINEAR).forGetter(SectPlacement::spreadType),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(SectPlacement::priority),
            Codec.intRange(1, 4096).optionalFieldOf("cultivation_spacing").forGetter(p -> p.cultivationSpacing)
    ).apply(i, SectPlacement::new)).validate(placement -> placement.spacing() > placement.separation() && placement.cultivationGrid.spacing() > placement.separation() ? DataResult.success(placement) : DataResult.error(() -> "Sect placement spacing must be greater than separation"));
    public static final MapCodec<SectPlacement> DISTINCT_CODEC = Codec.intRange(0, MAX_EXPANSION_ITERATIONS)
            .optionalFieldOf("max_expansion_iterations", DEFAULT_EXPANSION_ITERATIONS)
            .xmap(SectPlacement::new, SectPlacement::maxExpansionIterations);

    private final @Nullable ResourceKey<Structure> distinct;
    private final int maxExpansionIterations;
    private final int priority;
    private final Optional<Integer> cultivationSpacing;
    final RandomSpreadStructurePlacement cultivationGrid;

    private SectPlacement(int maxExpansionIterations) {
        this(null, maxExpansionIterations, 1, 0, 0, RandomSpreadType.LINEAR, 0, Optional.empty());
    }

    private SectPlacement(@Nullable ResourceKey<Structure> distinct, int spacing, int separation, int salt, RandomSpreadType spreadType, int priority, Optional<Integer> cultivationSpacing) {
        this(distinct, 0, spacing, separation, salt, spreadType, priority, cultivationSpacing);
    }

    private SectPlacement(@Nullable ResourceKey<Structure> distinct, int maxExpansionIterations, int spacing, int separation, int salt, RandomSpreadType spreadType, int priority, Optional<Integer> cultivationSpacing) {
        super(spacing, separation, spreadType, salt);
        this.distinct = distinct;
        this.maxExpansionIterations = maxExpansionIterations;
        this.priority = priority;
        this.cultivationSpacing = cultivationSpacing;
        this.cultivationGrid = cultivationSpacing.map(integer -> new RandomSpreadStructurePlacement(integer, separation, spreadType, salt)).orElse(this);
    }

    public boolean isDistrict() {
        return this.distinct == null;
    }

    public int locateSpacing(ChunkGeneratorStructureState state) {
        SectPlacementLinks.Link link = SectPlacementLinks.get(state).forPlacement(this);
        return link == null ? this.spacing() : link.activeSpacing();
    }

    public int maxExpansionIterations() {
        return this.maxExpansionIterations;
    }

    int priority() {
        return this.priority;
    }

    public ResourceKey<Structure> distinctStructure() {
        return Objects.requireNonNull(this.distinct);
    }

    public static int districtReach(int iterations) {
        return Math.max(MAIN_REACH, (iterations + 1) * MAX_DISTRICT_SPACING + DISTRICT_OFFSET);
    }

    int districtReachBlocks() {
        return SectionPos.sectionToBlockCoord(districtReach(this.maxExpansionIterations));
    }

    public static List<ChunkPos> districtStarts(ServerLevel level, long seed, ChunkPos root) {
        return SectPlacementLinks.get(level.registryAccess(), level.getChunkSource().randomState()).forPrimary(DEFAULT_PRIMARY).map(link -> link.district().districtStartsAt(level, seed, root)).orElseGet(List::of);
    }

    public List<ChunkPos> districtStartsAt(ServerLevel level, long seed, ChunkPos root) {
        ServerChunkCache chunks = level.getChunkSource();
        ChunkGenerator generator = chunks.getGenerator();
        Structure.GenerationContext context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(), chunks.randomState(), level.getStructureManager(), seed, root, level, _ -> true);
        return LargeSectStructure.survey(context, root, this).map(plan -> plan.plazas().stream().skip(1).map(ChunkPos::containing).toList()).orElseGet(List::of);
    }

    @Override
    public @NonNull StructurePlacementType<?> type() {
        return this.isDistrict() ? SectStructurePlacementTypes.DISTINCT.get() : SectStructurePlacementTypes.SECT.get();
    }

    @Override
    protected boolean isPlacementChunk(@NonNull ChunkGeneratorStructureState state, int x, int z) {
        SectPlacementLinks.Link link = SectPlacementLinks.get(state).forPlacement(this);
        if (link == null) return false;
        ChunkPos chunk = new ChunkPos(x, z);
        return this.isDistrict() ? !link.candidateRoots(state.getLevelSeed(), chunk, true).isEmpty() : link.isCandidateRoot(state.getLevelSeed(), chunk);
    }

    boolean canReach(int dx, int dz) {
        // A square's missing corner shares each coordinate with an already selected plaza.
        int distance = Math.max(dx, dz);
        return distance >= MIN_DISTRICT_SPACING && distance <= districtReach(this.maxExpansionIterations);
    }
}
