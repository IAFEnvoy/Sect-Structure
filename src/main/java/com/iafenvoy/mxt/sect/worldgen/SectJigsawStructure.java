package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

public final class SectJigsawStructure extends Structure {
    public static final MapCodec<SectJigsawStructure> CODEC = JigsawStructure.CODEC.xmap(
            SectJigsawStructure::new, structure -> structure.jigsaw);

    private final JigsawStructure jigsaw;

    private SectJigsawStructure(JigsawStructure jigsaw) {
        super(jigsaw.getModifiedStructureSettings());
        this.jigsaw = jigsaw;
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(@NonNull GenerationContext context) {
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        for (int attempt = 0; attempt < 3; attempt++) {
            Optional<GenerationStub> candidate = this.jigsaw.findValidGenerationPoint(context);
            if (candidate.isEmpty()) {
                return Optional.empty();
            }
            GenerationStub stub = candidate.get();
            if (!(stub.generator().left().orElse(null) instanceof SectJigsawStart start)) {
                return fit(context, terrain, spacing, stub)
                        .map(pieces -> new GenerationStub(stub.position(), Either.right(pieces)));
            }
            PoolElementStructurePiece center = start.center();
            OptionalInt shift = SectStreetLayout.terraceShift(context, List.of(center), terrain);
            if (shift.isEmpty()) {
                continue;
            }
            BoundingBox coreBounds = center.getBoundingBox().moved(0, shift.getAsInt(), 0);
            if (spacing.clear(List.of(coreBounds)) && LargeSectStructure.clearOfCores(context, coreBounds)) {
                int remaining = 3 - attempt;
                return Optional.of(new GenerationStub(stub.position(), builder -> this.build(context, terrain, spacing, stub, remaining, builder)));
            }
        }
        return Optional.empty();
    }

    private void build(GenerationContext context, SectTerrain.Ground terrain, SectStructureSpacing spacing,
                       GenerationStub first, int attempts, StructurePiecesBuilder builder) {
        Optional<GenerationStub> candidate = Optional.of(first);
        for (int attempt = 0; attempt < attempts && candidate.isPresent(); attempt++) {
            List<StructurePiece> layout = candidate.get().getPiecesBuilder().build().pieces();
            Optional<StructurePiecesBuilder> fitted = SectStreetLayout.fit(context, layout, false, terrain);
            if (fitted.isPresent()) {
                StructurePiecesBuilder pieces = fitted.get();
                BoundingBox bounds = pieces.getBoundingBox();
                if (spacing.clear(List.of(bounds)) && LargeSectStructure.clearOfDistricts(context, bounds)) {
                    pieces.build().pieces().forEach(builder::addPiece);
                }
                return;
            }
            if (attempt + 1 < attempts) {
                candidate = this.jigsaw.findValidGenerationPoint(context);
            }
        }
    }

    private static Optional<StructurePiecesBuilder> fit(GenerationContext context, SectTerrain.Ground terrain,
                                                        SectStructureSpacing spacing, GenerationStub stub) {
        return SectStreetLayout.fit(context, stub.getPiecesBuilder().build().pieces(), false, terrain)
                .filter(pieces -> {
                    BoundingBox bounds = pieces.getBoundingBox();
                    return spacing.clear(List.of(bounds)) && LargeSectStructure.clearOfDistricts(context, bounds);
                });
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectWorldgen.JIGSAW.get();
    }
}
