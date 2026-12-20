package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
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
import java.util.function.Predicate;

public final class SectPaving {
    private static final int PLANT_CLEARANCE = 3;

    private SectPaving() {
    }

    public static boolean contains(LevelReader level, BlockPos deck, BlockState state) {
        if (!state.is(SectBlockTags.SNOW_FREE_PAVING)) return false;
        ChunkAccess chunk = availableChunk(level, ChunkPos.containing(deck), ChunkStatus.STRUCTURE_REFERENCES);
        return chunk != null && onDeck(level, chunk, deck);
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
        return anyPaving(level, chunk, deck, piece -> hasDeck(piece, deck));
    }

    public static boolean blocksVegetation(WorldGenRegion level, BlockPos pos, boolean footing) {
        return blocksVegetation(level, pos, footing, 0);
    }

    public static boolean blocksVegetation(WorldGenRegion level, BlockPos pos, boolean footing, int growth) {
        ChunkAccess chunk = availableChunk(level, ChunkPos.containing(pos), ChunkStatus.STRUCTURE_REFERENCES);
        if (chunk == null) return false;
        return anyPaving(level, chunk, pos, piece -> switch (piece) {
            case SectStairway stairs -> stairs.blocksVegetation(pos, footing, growth);
            case SectRoadLamp lamp when lamp.onShoulder() -> vegetationAt(pos.getY(), growth,
                    lamp.getBoundingBox().minY() + 2, lamp.getBoundingBox().maxY(), footing);
            case SectGroundPiece ground ->
                    vegetationAt(pos.getY(), growth, ground.deckY(), ground.getBoundingBox().maxY(), footing);
            case MountainLandform mountain ->
                    mountain.plazaAt(pos, PLANT_CLEARANCE + (footing ? 1 : 0), growth + (footing ? 2 : 0));
            case MountainWorksPiece works when works.road() ->
                    works.runsIn(chunk.getPos()).stream().anyMatch(run -> run.x() == pos.getX() && run.z() == pos.getZ()
                            && switch (run.material()) {
                                case DECK, WALKWAY, PATH, PAVING, INFILL, PLAZA, RAIL ->
                                        vegetationAt(pos.getY(), growth, run.low(), run.high() + PLANT_CLEARANCE, footing);
                                default -> false;
                            });
            case MountainHall hall ->
                    vegetationAt(pos.getY(), growth, hall.getBoundingBox().minY(), hall.getBoundingBox().maxY(), footing);
            case PoolElementStructurePiece template when template.getElement() instanceof SectStreetElement street ->
                    street.deckAt(template.getPosition(), pos).filter(deck -> vegetationAt(pos.getY(), growth, deck.getY(), deck.getY() + PLANT_CLEARANCE, footing)).isPresent();
            default -> false;
        });
    }

    public static boolean hasProtectedPaving(WorldGenRegion level) {
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        ChunkPos center = level.getCenter();
        // Feature placement can write in the center chunk and its immediate neighbors.
        for (int x = center.x() - 1; x <= center.x() + 1; x++) {
            for (int z = center.z() - 1; z <= center.z() + 1; z++) {
                ChunkAccess chunk = availableChunk(level, new ChunkPos(x, z), ChunkStatus.STRUCTURE_REFERENCES);
                if (chunk == null) continue;
                if (chunk.getAllStarts().keySet().stream().anyMatch(CountyRoadStructure.class::isInstance)
                        || chunk.getAllReferences().keySet().stream().anyMatch(structure -> protectsPaving(structures, structure)))
                    return true;
            }
        }
        return false;
    }

    static boolean vegetationAt(int y, int growth, int deck, int top, boolean footing) {
        return y + growth >= deck - (footing ? 2 : 0) && y <= top + (footing ? 1 : 0);
    }

    private static boolean anyPaving(LevelReader level, ChunkAccess chunk, BlockPos pos, Predicate<StructurePiece> matches) {
        for (StructureStart start : chunk.getAllStarts().values())
            if (start.getStructure() instanceof CountyRoadStructure && matchesPaving(start, pos, matches))
                return true;
        if (!chunk.hasAnyStructureReferences()) return false;
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
            Structure structure = entry.getKey();
            if (!protectsPaving(structures, structure)) continue;
            for (LongIterator references = entry.getValue().iterator(); references.hasNext(); ) {
                ChunkPos origin = ChunkPos.unpack(references.nextLong());
                ChunkAccess startChunk = origin.equals(chunk.getPos()) ? chunk : availableChunk(level, origin, ChunkStatus.STRUCTURE_STARTS);
                if (startChunk == null) continue;
                if (matchesPaving(startChunk.getStartForStructure(structure), pos, matches)) return true;
            }
        }
        return false;
    }

    private static boolean protectsPaving(Registry<Structure> structures, Structure structure) {
        return structure instanceof CountyRoadStructure || structure instanceof CityStructure || structures.wrapAsHolder(structure).is(SectStructureTags.SECT);
    }

    private static boolean matchesPaving(@Nullable StructureStart start, BlockPos pos, Predicate<StructurePiece> matches) {
        int x = pos.getX(), z = pos.getZ();
        return start != null && start.isValid() && start.getBoundingBox().intersects(x, z, x, z)
                && start.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().intersects(x, z, x, z) && matches.test(piece));
    }

    private static boolean hasDeck(StructurePiece piece, BlockPos deck) {
        if (!piece.getBoundingBox().isInside(deck)) return false;
        return switch (piece) {
            case SectGroundPiece ground -> ground.deckY() == deck.getY();
            case SectStairway stairs -> stairs.covers(deck);
            case MountainLandform mountain -> mountain.plazaAt(deck, 0, 0);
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
