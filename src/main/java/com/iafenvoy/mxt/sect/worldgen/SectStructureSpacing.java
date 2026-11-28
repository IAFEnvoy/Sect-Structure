package com.iafenvoy.mxt.sect.worldgen;

import com.google.common.base.Suppliers;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.*;
import java.util.function.Supplier;

public final class SectStructureSpacing {
    private static final int VILLAGE_BUFFER = 48;
    private static final int JIGSAW_REACH = 8 * 16;
    private final Structure.GenerationContext context;
    private final Registry<StructureSet> sets;
    private final Supplier<ChunkGeneratorStructureState> placementState;
    private final Map<ChunkPos, List<BoundingBox>> villages = new HashMap<>();
    private final Map<ChunkPos, List<BoundingBox>> outposts = new HashMap<>();

    SectStructureSpacing(Structure.GenerationContext context) {
        this.context = context;
        this.sets = context.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        this.placementState = Suppliers.memoize(() -> context.chunkGenerator().createState(this.sets, context.randomState(), context.seed()));
    }

    public static boolean clear(Structure.GenerationContext context, List<BoundingBox> footprint) {
        return new SectStructureSpacing(context).clear(footprint);
    }

    boolean clear(List<BoundingBox> footprint) {
        return this.clear(footprint, BuiltinStructureSets.VILLAGES, VILLAGE_BUFFER, this.villages)
                && this.clear(footprint, BuiltinStructureSets.PILLAGER_OUTPOSTS, 0, this.outposts);
    }

    private boolean clear(List<BoundingBox> footprint, ResourceKey<StructureSet> key, int buffer,
                          Map<ChunkPos, List<BoundingBox>> cache) {
        Holder<StructureSet> set = this.sets.get(key).orElse(null);
        if (set == null || !(set.value().placement() instanceof RandomSpreadStructurePlacement placement)) {
            return true;
        }
        List<BoundingBox> reserved = buffer == 0 ? footprint : footprint.stream().map(box -> box.inflatedBy(buffer, 0, buffer)).toList();
        BoundingBox search = BoundingBox.encapsulatingBoxes(reserved).orElseThrow().inflatedBy(JIGSAW_REACH, 0, JIGSAW_REACH);
        int cellSize = placement.spacing() * 16;
        for (int x = Math.floorDiv(search.minX(), cellSize); x <= Math.floorDiv(search.maxX(), cellSize); x++) {
            for (int z = Math.floorDiv(search.minZ(), cellSize); z <= Math.floorDiv(search.maxZ(), cellSize); z++) {
                ChunkPos candidate = placement.getPotentialStructureChunk(this.context.seed(), x * placement.spacing(), z * placement.spacing());
                if (withinReach(reserved, candidate)
                        && cache.computeIfAbsent(candidate, chunk -> this.footprints(set, chunk)).stream()
                        .anyMatch(box -> reserved.stream().anyMatch(boundary ->
                                boundary.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean withinReach(List<BoundingBox> reserved, ChunkPos chunk) {
        return reserved.stream().anyMatch(box -> box.intersects(chunk.getMinBlockX() - JIGSAW_REACH,
                chunk.getMinBlockZ() - JIGSAW_REACH, chunk.getMaxBlockX() + JIGSAW_REACH,
                chunk.getMaxBlockZ() + JIGSAW_REACH));
    }

    private List<BoundingBox> footprints(Holder<StructureSet> set, ChunkPos chunk) {
        StructurePlacement placement = set.value().placement();
        if (!placement.applyAdditionalChunkRestrictions(chunk.x(), chunk.z(), this.context.seed())) {
            return List.of();
        }
        boolean outpost = set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS);
        if (outpost) {
            ChunkGeneratorStructureState state = this.placementState.get();
            if (!state.possibleStructureSets().contains(set) || !placement.applyInteractionsWithOtherStructures(state, chunk.x(), chunk.z())) {
                return List.of();
            }
        }
        List<BoundingBox> bounds = new ArrayList<>();
        for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
            Structure structure = entry.structure().value();
            Structure.GenerationContext candidate = new Structure.GenerationContext(this.context.registryAccess(), this.context.chunkGenerator(),
                    this.context.biomeSource(), this.context.randomState(), this.context.structureTemplateManager(), this.context.seed(),
                    chunk, this.context.heightAccessor(), structure.biomes()::contains);
            Optional<Structure.GenerationStub> start = structure.findValidGenerationPoint(candidate);
            if (start.isPresent()) {
                StructurePiecesBuilder pieces = start.get().getPiecesBuilder();
                if (!pieces.isEmpty()) {
                    if (outpost) {
                        // The tower, tents and cages can occupy separate patches of ground.
                        pieces.build().pieces().stream().map(StructurePiece::getBoundingBox).forEach(bounds::add);
                    } else {
                        bounds.add(pieces.getBoundingBox());
                    }
                }
            }
        }
        return bounds;
    }
}
