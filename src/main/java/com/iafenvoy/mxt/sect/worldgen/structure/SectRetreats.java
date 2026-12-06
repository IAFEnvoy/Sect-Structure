package com.iafenvoy.mxt.sect.worldgen.structure;

import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;

public final class SectRetreats {
    private SectRetreats() {}

    /** Supplies a valid start after vanilla and Sect's regular layout have had their chance. */
    public static void generate(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                ChunkAccess chunk, StructureTemplateManager templates, SectForecast forecast) {
        RandomState random = state.randomState();
        ChunkPos root = chunk.getPos();
        List<SectForecast.Candidate> candidates = forecast.at(root, CultivationRealmTerrain.plan(random.sampler()));
        if (candidates.isEmpty()) return;
        int height = templates.getOrCreate(SectRetreatPiece.TEMPLATE).getSize().getY();
        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        for (SectForecast.Candidate candidate : candidates) {
            Structure structure = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, candidate.tier().structure())).value();
            StructureStart start = chunk.getStartForStructure(structure);
            if (start != null && start.isValid()) continue;
            Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                    templates, state.getLevelSeed(), root, chunk, structure.biomes()::contains);
            SectTerrain.Ground terrain = SectTerrain.ground(context);
            if (height <= 0 || chunk.getHeight() <= height + 1) continue;
            // Four separate pads fit inside a root when different structure grids pick the same chunk.
            int tier = candidate.tier().ordinal();
            int x = root.getMinBlockX() + ((tier & 1) == 0 ? 4 : 12);
            int z = root.getMinBlockZ() + ((tier & 2) == 0 ? 4 : 12);
            BlockPos origin = origin(chunk, terrain, x, z, height);
            SectRetreatPiece piece = new SectRetreatPiece(templates, origin);
            chunk.setStartForStructure(structure, new StructureStart(structure, root,
                    start == null ? 0 : start.getReferences(), new PiecesContainer(List.of(piece))));
        }
    }

    private static BlockPos origin(ChunkAccess chunk, SectTerrain.Ground terrain, int x, int z, int height) {
        int radius = SectRetreatPiece.RADIUS;
        int deck = terrain.at(x, z);
        for (int dz = -radius; dz <= radius; dz += 2 * radius)
            for (int dx = -radius; dx <= radius; dx += 2 * radius)
                deck = Math.max(deck, terrain.at(x + dx, z + dz) - 2);
        int minY = chunk.getMinY() + 1, maxY = chunk.getMaxY() - height + 1;
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid()) continue;
            for (StructurePiece existing : start.getPieces()) {
                BoundingBox box = existing.getBoundingBox();
                if (box.intersects(x - radius, z - radius, x + radius, z + radius) && box.maxY() + 1 <= maxY)
                    deck = Math.max(deck, box.maxY() + 1);
            }
        }
        return new BlockPos(x - radius, Math.clamp(deck, minY, maxY), z - radius);
    }
}
