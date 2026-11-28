package com.iafenvoy.mxt.sect.worldgen;

import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class SectLocate {
    private static final int LOOKAHEAD = Math.clamp(2L * Runtime.getRuntime().availableProcessors(), 4, 32);
    private static final ScopedValue<SectLocate> ACTIVE = ScopedValue.newInstance();

    private final Structure structure;
    private final List<ChunkPos> candidates;
    private final Map<Integer, CompletableFuture<Optional<Structure.GenerationStub>>> checks = new HashMap<>();

    private SectLocate(Structure structure, List<ChunkPos> candidates) {
        this.structure = structure;
        this.candidates = candidates;
    }

    public static boolean supports(Structure structure) {
        return structure instanceof SectJigsawStructure || structure instanceof LargeSectStructure large && large.isPrimary();
    }

    public static <T> T scan(Structure structure, RandomSpreadStructurePlacement placement, long seed,
                             int originX, int originZ, int radius, Supplier<T> search) {
        int spacing = placement.spacing();
        List<ChunkPos> candidates = new ArrayList<>(radius == 0 ? 1 : 8 * radius);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (Math.abs(x) == radius || Math.abs(z) == radius) {
                    candidates.add(placement.getPotentialStructureChunk(seed, originX + x * spacing, originZ + z * spacing));
                }
            }
        }
        SectLocate scope = new SectLocate(structure, candidates);
        try {
            return ScopedValue.where(ACTIVE, scope).call(search::get);
        } finally {
            scope.checks.values().forEach(future -> future.cancel(false));
        }
    }

    public static Optional<Structure.GenerationStub> verify(Structure structure, Structure.GenerationContext context,
                                                            Supplier<Optional<Structure.GenerationStub>> find) {
        if (ACTIVE.isBound() && ACTIVE.get().structure == structure) {
            SectLocate scan = ACTIVE.get();
            int index = scan.candidates.indexOf(context.chunkPos());
            if (index >= 0) {
                return scan.check(context, index, find);
            }
        }
        return fitted(structure, find.get());
    }

    private Optional<Structure.GenerationStub> check(Structure.GenerationContext context, int index,
                                                     Supplier<Optional<Structure.GenerationStub>> find) {
        // Workers only sample terrain and templates. Minecraft still checks saved starts on its own thread.
        this.checks.entrySet().removeIf(entry -> {
            if (entry.getKey() >= index) {
                return false;
            }
            entry.getValue().cancel(false);
            return true;
        });
        for (int i = index + 1; i < Math.min(index + LOOKAHEAD, this.candidates.size()); i++) {
            this.checks.computeIfAbsent(i, next -> CompletableFuture.supplyAsync(() -> {
                Structure.GenerationContext candidate = new Structure.GenerationContext(context.registryAccess(), context.chunkGenerator(),
                        context.biomeSource(), context.randomState(), context.structureTemplateManager(), context.seed(),
                        this.candidates.get(next), context.heightAccessor(), context.validBiome());
                return fitted(this.structure, this.structure.findValidGenerationPoint(candidate));
            }, Util.backgroundExecutor().forName("sect_locate")));
        }
        CompletableFuture<Optional<Structure.GenerationStub>> ready = this.checks.remove(index);
        return ready == null ? fitted(this.structure, find.get()) : ready.join();
    }

    private static Optional<Structure.GenerationStub> fitted(Structure structure, Optional<Structure.GenerationStub> candidate) {
        return structure instanceof SectJigsawStructure
                ? candidate.filter(start -> !start.getPiecesBuilder().isEmpty()) : candidate;
    }
}
