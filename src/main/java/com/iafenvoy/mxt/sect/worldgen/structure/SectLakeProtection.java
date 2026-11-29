package com.iafenvoy.mxt.sect.worldgen.structure;

import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerraceEdge;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.Map;

public final class SectLakeProtection {
    private SectLakeProtection() {
    }

    public static boolean intersectsLake(WorldGenRegion region, BoundingBox lake) {
        Registry<Structure> registry = region.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (ChunkPos chunk : lake.intersectingChunks().toList()) {
            if (region.getCenter().getChessboardDistance(chunk) > 1) continue;
            Map<Structure, LongSet> references = region.getChunk(chunk.x(), chunk.z(), ChunkStatus.STRUCTURE_REFERENCES).getAllReferences();
            for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
                Structure structure = entry.getKey();
                if (!registry.wrapAsHolder(structure).is(SectStructureTags.ALL_STRUCTURES)) continue;
                for (LongIterator iterator = entry.getValue().iterator(); iterator.hasNext(); ) {
                    ChunkPos origin = ChunkPos.unpack(iterator.nextLong());
                    // A neighboring chunk can reference a sect start outside this generation region.
                    if (!region.hasChunk(origin.x(), origin.z())) return true;
                    StructureStart start = region.getChunk(origin.x(), origin.z(), ChunkStatus.STRUCTURE_STARTS).getStartForStructure(structure);
                    if (start != null && start.isValid() && start.getBoundingBox().intersects(lake) && start.getPieces().stream().anyMatch(piece -> !(piece instanceof SectTerraceEdge) && piece.getBoundingBox().intersects(lake)))
                        return true;
                }
            }
        }
        return false;
    }
}
