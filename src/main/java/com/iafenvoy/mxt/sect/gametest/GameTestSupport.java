package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GameTestSupport {
    private GameTestSupport() {
    }

    public static void placeTestPieces(ServerLevel level, List<StructurePiece> pieces, BlockPos anchor) {
        BoundingBox bounds = BoundingBox.encapsulatingBoxes(pieces.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
        for (int x = Math.floorDiv(bounds.minX(), 16); x <= Math.floorDiv(bounds.maxX(), 16); x++) {
            for (int z = Math.floorDiv(bounds.minZ(), 16); z <= Math.floorDiv(bounds.maxZ(), 16); z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                level.getChunk(x, z);
                BoundingBox clip = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                        chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
                for (StructurePiece piece : pieces) {
                    if (piece.getBoundingBox().intersects(clip)) {
                        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(),
                                RandomSource.create(1), clip, chunk, anchor);
                    }
                }
            }
        }
    }

    public static PoolElementStructurePiece piece(ServerLevel level, String pool, BlockPos origin) {
        return piece(level, pool, origin, Rotation.NONE, 0);
    }

    public static PoolElementStructurePiece piece(ServerLevel level, String pool, BlockPos origin, Rotation rotation,
                                                  int variant) {
        Registry<StructureTemplatePool> registry = level.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        StructurePoolElement element = registry.getOrThrow(ResourceKey.create(Registries.TEMPLATE_POOL, Sect.id(pool)))
                .value().getTemplates().get(variant).getFirst();
        StructureTemplateManager manager = level.getStructureManager();
        return new PoolElementStructurePiece(manager, element, origin, element.getGroundLevelDelta(), rotation,
                element.getBoundingBox(manager, origin, rotation), JigsawStructure.DEFAULT_LIQUID_SETTINGS);
    }

    public static void checkReferences(GameTestHelper helper, ChunkPos origin, BoundingBox box) {
        helper.assertTrue(Math.floorDiv(box.minX(), 16) >= origin.x() - 8 && Math.floorDiv(box.maxX(), 16) <= origin.x() + 8
                        && Math.floorDiv(box.minZ(), 16) >= origin.z() - 8 && Math.floorDiv(box.maxZ(), 16) <= origin.z() + 8,
                "A covered chunk cannot resolve its structure start: " + origin + " / " + box);
    }

    public static Set<String> templates(List<StructurePiece> pieces) {
        Set<String> names = new HashSet<>();
        for (StructurePiece piece : pieces) {
            if (piece instanceof PoolElementStructurePiece jigsaw && jigsaw.getElement() instanceof SinglePoolElement element) {
                names.add(family(element.getTemplateLocation()));
            }
        }
        return names;
    }

    public static String family(Identifier template) {
        String path = template.getPath();
        return path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf('_'));
    }

    public static StructureStart generate(ServerLevel level, String id, ChunkPos chunk, long seed) {
        return generate(level, Sect.id(id), chunk, seed);
    }

    public static StructureStart generate(ServerLevel level, Identifier id, ChunkPos chunk, long seed) {
        Holder<Structure> holder = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, id));
        Structure.GenerationContext context = context(level, chunk, seed);
        return holder.value().generate(holder, level.dimension(), context.registryAccess(), context.chunkGenerator(),
                context.biomeSource(), context.randomState(), context.structureTemplateManager(), seed, chunk, 0, level,
                context.validBiome());
    }

    public static Structure.GenerationContext context(ServerLevel level, ChunkPos chunk, long seed) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        return new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                level.getChunkSource().randomState(), level.getStructureManager(), seed, chunk, level, biome -> true);
    }
}
