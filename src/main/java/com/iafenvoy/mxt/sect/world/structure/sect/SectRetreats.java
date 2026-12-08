package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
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
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class SectRetreats {
    public static final int PLACEMENT_VERSION = 2;
    private static final Identifier GATE = Sect.id("gate"), HALL = Sect.id("hall");
    private static final Identifier PLAZA_DETAIL = Sect.id("plaza_detail");
    private static final List<ChunkPos> OFFSETS = List.of(new ChunkPos(0, 0), new ChunkPos(-1, 0), new ChunkPos(1, 0),
            new ChunkPos(0, -1), new ChunkPos(0, 1), new ChunkPos(-1, -1), new ChunkPos(1, -1),
            new ChunkPos(-1, 1), new ChunkPos(1, 1), new ChunkPos(-2, 0), new ChunkPos(2, 0),
            new ChunkPos(0, -2), new ChunkPos(0, 2));
    private static final List<ChunkPos> RELAXED_OFFSETS = nearbyOffsets();

    private SectRetreats() {
    }

    /**
     * Gives rejected forecast starts a chance to place the complete small layout.
     */
    public static Optional<CultivationSettlements.Choice> plan(ChunkGenerator generator, RegistryAccess registries,
                                                               ChunkGeneratorStructureState state, ChunkPos root, LevelHeightAccessor height,
                                                               StructureTemplateManager templates, SectForecast forecast) {
        RandomState random = state.randomState();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        if (forecast.at(root, geography) == null) return Optional.empty();
        CultivationRealmPlan.Site mainland = geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        if (mainland == null) return Optional.empty();

        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        Holder.Reference<Structure> holder = structures.get(ResourceKey.create(Registries.STRUCTURE, Tier.SMALL.structure())).orElse(null);
        if (holder == null || !(holder.value() instanceof SectJigsawStructure small)) return Optional.empty();

        for (boolean relaxed : new boolean[]{false, true}) {
            for (ChunkPos offset : relaxed ? RELAXED_OFFSETS : OFFSETS) {
                ChunkPos anchor = new ChunkPos(root.x() + offset.x(), root.z() + offset.z());
                if (!mainland.equals(geography.mainlandAt(anchor.getMiddleBlockX(), anchor.getMiddleBlockZ())))
                    continue;
                Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                        templates, state.getLevelSeed(), anchor, height, relaxed
                        ? biome -> !biome.is(BiomeTags.IS_OCEAN) && !biome.is(BiomeTags.IS_RIVER) : small.biomes()::contains);
                Optional<PiecesContainer> layout = relaxed ? small.findRetreatLayout(context)
                        : small.findLayout(context).map(stub -> stub.getPiecesBuilder().build())
                        .filter(pieces -> !core(context, pieces.pieces()).isEmpty());
                if (layout.isEmpty()) continue;
                PiecesContainer pieces = layout.get();
                if (withinReferences(root, pieces.calculateBoundingBox()))
                    return Optional.of(new CultivationSettlements.Choice(small, pieces.pieces().getFirst().getLocatorPosition().immutable(), pieces));
            }
        }
        return Optional.empty();
    }

    private static List<ChunkPos> nearbyOffsets() {
        List<ChunkPos> offsets = new ArrayList<>(OFFSETS);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++) {
                ChunkPos offset = new ChunkPos(x, z);
                if (x * x + z * z <= 9 && !offsets.contains(offset)) offsets.add(offset);
            }
        offsets.sort(Comparator.comparingInt(offset -> offset.x() * offset.x() + offset.z() * offset.z()));
        return List.copyOf(offsets);
    }

    private static boolean withinReferences(ChunkPos root, BoundingBox box) {
        return Math.floorDiv(box.minX(), 16) >= root.x() - 8 && Math.floorDiv(box.maxX(), 16) <= root.x() + 8
                && Math.floorDiv(box.minZ(), 16) >= root.z() - 8 && Math.floorDiv(box.maxZ(), 16) <= root.z() + 8;
    }

    static List<StructurePiece> core(Structure.GenerationContext context, List<StructurePiece> layout) {
        List<PoolElementStructurePiece> templates = layout.stream()
                .filter(PoolElementStructurePiece.class::isInstance).map(PoolElementStructurePiece.class::cast).toList();
        if (templates.size() < 3) return List.of();
        PoolElementStructurePiece plaza = templates.getFirst();
        List<StructureTemplate.JigsawBlockInfo> sockets = plaza.getElement().getShuffledJigsawBlocks(context.structureTemplateManager(), plaza.getPosition(),
                plaza.getRotation(), RandomSource.create(0));
        boolean gate = false, hall = false;
        List<StructurePiece> core = new ArrayList<>();
        core.add(plaza);
        for (StructureTemplate.JigsawBlockInfo socket : sockets) {
            Identifier pool = socket.pool().identifier();
            boolean detail = socket.target().equals(PLAZA_DETAIL);
            if (!pool.equals(GATE) && !pool.equals(HALL) && !detail) continue;
            BlockPos entrance = socket.info().pos().relative(JigsawBlock.getFrontFacing(socket.info().state()));
            Optional<PoolElementStructurePiece> peer = templates.subList(1, templates.size()).stream().filter(piece -> piece.getBoundingBox().isInside(entrance)
                    && piece.getElement().getShuffledJigsawBlocks(context.structureTemplateManager(), piece.getPosition(),
                            piece.getRotation(), RandomSource.create(0)).stream()
                    .anyMatch(jigsaw -> jigsaw.info().pos().equals(entrance) && JigsawBlock.canAttach(socket, jigsaw))).findFirst();
            if (peer.isEmpty()) continue;
            if (!core.contains(peer.get())) core.add(peer.get());
            gate |= pool.equals(GATE);
            hall |= pool.equals(HALL);
        }
        return gate && hall ? List.copyOf(core) : List.of();
    }
}
