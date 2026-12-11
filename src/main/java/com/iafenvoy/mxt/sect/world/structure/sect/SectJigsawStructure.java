package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.road.SectStreetLayout;
import com.iafenvoy.mxt.sect.world.structure.SectJigsawStart;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

public final class SectJigsawStructure extends Structure {
    private static final TagKey<Biome> CULTIVATION_HIGHLANDS = TagKey.create(Registries.BIOME, Sect.id("has_structure/local_sect_highlands"));
    public static final MapCodec<SectJigsawStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            JigsawStructure.CODEC.forGetter(s -> s.jigsaw), CultivationSiting.FIELD.forGetter(s -> s.siting)
    ).apply(i, SectJigsawStructure::new));

    private final JigsawStructure jigsaw;
    private final CultivationSiting siting;

    private SectJigsawStructure(JigsawStructure jigsaw, CultivationSiting siting) {
        super(jigsaw.getModifiedStructureSettings());
        this.jigsaw = jigsaw;
        this.siting = siting;
    }

    public CultivationSiting siting() {
        return this.siting;
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(@NonNull GenerationContext context) {
        if (!this.siting.allows(context, context.chunkPos())) return Optional.empty();
        return this.findLayout(context);
    }

    public Optional<GenerationStub> findLayout(GenerationContext context) {
        GenerationContext jigsawContext = context.biomeSource() instanceof CultivationRealmBiomeSource ? context
                : new GenerationContext(context.registryAccess(), context.chunkGenerator(), context.biomeSource(),
                context.randomState(), context.structureTemplateManager(), context.random(), context.seed(),
                context.chunkPos(), context.heightAccessor(),
                biome -> context.validBiome().test(biome) && !biome.is(Biomes.FOREST) && !biome.is(CULTIVATION_HIGHLANDS)
                        && CultivationSiting.permitsPrimaryBiome(context, biome));
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        for (int attempt = 0; attempt < 3; attempt++) {
            Optional<GenerationStub> candidate = SectJigsawStart.capture(jigsawContext, () -> this.jigsaw.findValidGenerationPoint(jigsawContext));
            if (candidate.isEmpty()) return Optional.empty();
            GenerationStub stub = candidate.get();
            if (!(stub.generator().left().orElse(null) instanceof SectJigsawStart start))
                return fit(context, terrain, spacing, stub).map(pieces -> new GenerationStub(stub.position(), Either.right(pieces)));
            PoolElementStructurePiece center = start.center();
            OptionalInt shift = SectStreetLayout.terraceShift(context, List.of(center), terrain);
            if (shift.isEmpty()) continue;
            BoundingBox coreBounds = center.getBoundingBox().moved(0, shift.getAsInt(), 0);
            if (spacing.clear(List.of(coreBounds)) && LargeSectStructure.clearOfCores(context, coreBounds)) {
                int remaining = 3 - attempt;
                return Optional.of(new GenerationStub(stub.position(), builder -> this.build(jigsawContext, terrain, spacing, stub, remaining, builder)));
            }
        }
        return Optional.empty();
    }

    Optional<PiecesContainer> findRetreatLayout(GenerationContext context) {
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        for (int attempt = 0; attempt < 2; attempt++) {
            Optional<GenerationStub> start = this.jigsaw.findValidGenerationPoint(context);
            if (start.isEmpty()) return Optional.empty();
            List<StructurePiece> core = SectRetreats.core(context, start.get().getPiecesBuilder().build().pieces());
            if (core.isEmpty()) continue;
            Optional<PiecesContainer> fitted = SectStreetLayout.fitRetreat(context, core, terrain).map(StructurePiecesBuilder::build)
                    .filter(pieces -> {
                        BoundingBox bounds = builtBounds(pieces);
                        return SectStructureSpacing.clearCity(context, bounds)
                                && LargeSectStructure.clearOfDistricts(context, List.of(bounds), 0);
                    });
            if (fitted.isPresent()) return fitted;
        }
        return Optional.empty();
    }

    private void build(GenerationContext context, SectTerrain.Ground terrain, SectStructureSpacing spacing, GenerationStub first, int attempts, StructurePiecesBuilder builder) {
        Optional<GenerationStub> candidate = Optional.of(first);
        for (int attempt = 0; attempt < attempts && candidate.isPresent(); attempt++) {
            Optional<StructurePiecesBuilder> fitted = fit(context, terrain, spacing, candidate.get());
            if (fitted.isPresent()) {
                fitted.get().build().pieces().forEach(builder::addPiece);
                return;
            }
            if (attempt + 1 < attempts) candidate = this.jigsaw.findValidGenerationPoint(context);
        }
    }

    private static Optional<StructurePiecesBuilder> fit(GenerationContext context, SectTerrain.Ground terrain, SectStructureSpacing spacing, GenerationStub stub) {
        return SectStreetLayout.fit(context, stub.getPiecesBuilder().build().pieces(), false, terrain).filter(pieces -> {
            BoundingBox bounds = builtBounds(pieces.build());
            return spacing.clear(List.of(bounds)) && LargeSectStructure.clearOfDistricts(context, bounds);
        });
    }

    private static BoundingBox builtBounds(PiecesContainer pieces) {
        return BoundingBox.encapsulatingBoxes(pieces.pieces().stream().filter(piece -> !(piece instanceof SectTerraceEdge))
                .map(StructurePiece::getBoundingBox).toList()).orElseThrow();
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectStructureTypes.JIGSAW.get();
    }
}
