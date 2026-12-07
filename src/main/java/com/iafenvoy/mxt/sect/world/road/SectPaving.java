package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.jspecify.annotations.Nullable;

import java.util.Map;

public final class SectPaving {
    private static final int PLANT_CLEARANCE = 3;

    private SectPaving() {
    }

    public static boolean contains(LevelReader level, BlockPos deck) {
        return contains(level, deck, level.getBlockState(deck));
    }

    public static boolean contains(LevelReader level, BlockPos deck, BlockState state) {
        if (!state.is(SectBlockTags.SNOW_FREE_PAVING)) return false;
        ChunkAccess chunk = availableChunk(level, ChunkPos.containing(deck), ChunkStatus.STRUCTURE_REFERENCES);
        return chunk != null && onDeck(level, chunk, deck);
    }

    public static boolean inClearance(WorldGenRegion level, BlockPos pos) {
        return inClearance(level, pos, PLANT_CLEARANCE);
    }

    public static boolean inClearance(WorldGenRegion level, BlockPos pos, int clearance) {
        ChunkAccess chunk = availableChunk(level, ChunkPos.containing(pos), ChunkStatus.STRUCTURE_REFERENCES);
        if (chunk == null || !chunk.hasAnyStructureReferences()) return false;
        BlockPos.MutableBlockPos deck = pos.mutable();
        for (int distance = 0; distance <= clearance; distance++, deck.move(Direction.DOWN))
            if (level.getBlockState(deck).is(SectBlockTags.SNOW_FREE_PAVING) && onDeck(level, chunk, deck))
                return true;
        return false;
    }

    private static boolean onDeck(LevelReader level, ChunkAccess chunk, BlockPos deck) {
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
            Structure structure = entry.getKey();
            if (!(structure instanceof CountyRoadStructure || structure instanceof CityStructure)
                    && !structures.wrapAsHolder(structure).is(SectStructureTags.ALL_STRUCTURES))
                continue;
            for (LongIterator references = entry.getValue().iterator(); references.hasNext(); ) {
                ChunkPos origin = ChunkPos.unpack(references.nextLong());
                ChunkAccess startChunk = origin.equals(chunk.getPos()) ? chunk : availableChunk(level, origin, ChunkStatus.STRUCTURE_STARTS);
                if (startChunk == null) continue;
                StructureStart start = startChunk.getStartForStructure(structure);
                if (start != null && start.isValid() && start.getBoundingBox().isInside(deck) && start.getPieces().stream().anyMatch(piece -> hasDeck(piece, deck)))
                    return true;
            }
        }
        return false;
    }

    private static boolean hasDeck(StructurePiece piece, BlockPos deck) {
        if (!piece.getBoundingBox().isInside(deck)) return false;
        return switch (piece) {
            case SectGroundPiece ground -> ground.deckY() == deck.getY();
            case SectStairway stairs -> stairs.covers(deck);
            case PoolElementStructurePiece template when template.getElement() instanceof SectStreetElement street ->
                    street.deckAt(template.getPosition(), deck).filter(deck::equals).isPresent();
            default -> false;
        };
    }

    private static @Nullable ChunkAccess availableChunk(LevelReader level, ChunkPos pos, ChunkStatus status) {
        // Precipitation can tick far from a structure's start. Consult only chunks already available.
        if (level instanceof ServerLevel server) {
            ChunkHolder holder = server.getChunkSource().chunkMap.getVisibleChunkIfPresent(pos.pack());
            return holder == null ? null : holder.getChunkIfPresent(status);
        }
        if (level instanceof WorldGenRegion region && region.hasChunk(pos.x(), pos.z()))
            // At features, the region already carries neighboring structure starts.
            return region.getChunk(pos.x(), pos.z(), ChunkStatus.EMPTY, false);
        return null;
    }
}
