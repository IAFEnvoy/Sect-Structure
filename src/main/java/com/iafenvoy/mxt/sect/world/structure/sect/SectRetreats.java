package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;
import java.util.Optional;

public final class SectRetreats {
    private static final Identifier GATE = Sect.id("gate"), HALL = Sect.id("hall");
    private static final List<ChunkPos> OFFSETS = List.of(new ChunkPos(0, 0), new ChunkPos(-1, 0), new ChunkPos(1, 0),
            new ChunkPos(0, -1), new ChunkPos(0, 1), new ChunkPos(-1, -1), new ChunkPos(1, -1),
            new ChunkPos(-1, 1), new ChunkPos(1, 1), new ChunkPos(-2, 0), new ChunkPos(2, 0),
            new ChunkPos(0, -2), new ChunkPos(0, 2));

    private SectRetreats() {
    }

    /**
     * Gives rejected forecast starts a chance to place the complete small layout.
     */
    public static Optional<CultivationSettlements.Choice> plan(ChunkGenerator generator, RegistryAccess registries,
                                                        ChunkGeneratorStructureState state, ChunkPos root, LevelHeightAccessor height,
                                                        StructureTemplateManager templates, SectForecast forecast) {
        RandomState random = state.randomState();
        if (forecast.at(root, CultivationRealmTerrain.plan(random.sampler())).isEmpty()) return Optional.empty();

        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        Holder.Reference<Structure> holder = structures.get(ResourceKey.create(Registries.STRUCTURE, Tier.SMALL.structure())).orElse(null);
        if (holder == null || !(holder.value() instanceof SectJigsawStructure small)) return Optional.empty();

        for (ChunkPos offset : OFFSETS) {
            ChunkPos anchor = new ChunkPos(root.x() + offset.x(), root.z() + offset.z());
            Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                    templates, state.getLevelSeed(), anchor, height, small.biomes()::contains);
            Optional<PiecesContainer> layout = small.findLayout(context)
                    .map(stub -> stub.getPiecesBuilder().build())
                    .filter(pieces -> complete(context, pieces));
            if (layout.isEmpty()) continue;
            PiecesContainer pieces = layout.get();
            BoundingBox bounds = pieces.calculateBoundingBox();
            if (!withinReferences(root, bounds)) continue;
            return Optional.of(new CultivationSettlements.Choice(small, pieces.pieces().getFirst().getLocatorPosition().immutable(), pieces));
        }
        return Optional.empty();
    }

    private static boolean withinReferences(ChunkPos root, BoundingBox box) {
        return Math.floorDiv(box.minX(), 16) >= root.x() - 8 && Math.floorDiv(box.maxX(), 16) <= root.x() + 8
                && Math.floorDiv(box.minZ(), 16) >= root.z() - 8 && Math.floorDiv(box.maxZ(), 16) <= root.z() + 8;
    }

    private static boolean complete(Structure.GenerationContext context, PiecesContainer pieces) {
        List<PoolElementStructurePiece> templates = pieces.pieces().stream()
                .filter(PoolElementStructurePiece.class::isInstance).map(PoolElementStructurePiece.class::cast).toList();
        if (templates.size() < 3) return false;
        PoolElementStructurePiece plaza = templates.getFirst();
        List<StructureTemplate.JigsawBlockInfo> sockets = plaza.getElement().getShuffledJigsawBlocks(context.structureTemplateManager(), plaza.getPosition(),
                plaza.getRotation(), RandomSource.create(0));
        boolean gate = false, hall = false;
        for (StructureTemplate.JigsawBlockInfo socket : sockets) {
            Identifier pool = socket.pool().identifier();
            if (!pool.equals(GATE) && !pool.equals(HALL)) continue;
            BlockPos entrance = socket.info().pos().relative(JigsawBlock.getFrontFacing(socket.info().state()));
            if (templates.subList(1, templates.size()).stream().noneMatch(piece -> piece.getBoundingBox().isInside(entrance)
                    && piece.getElement().getShuffledJigsawBlocks(context.structureTemplateManager(), piece.getPosition(),
                            piece.getRotation(), RandomSource.create(0)).stream()
                    .anyMatch(peer -> peer.info().pos().equals(entrance) && JigsawBlock.canAttach(socket, peer))))
                continue;
            gate |= pool.equals(GATE);
            hall |= pool.equals(HALL);
        }
        return gate && hall;
    }
}
