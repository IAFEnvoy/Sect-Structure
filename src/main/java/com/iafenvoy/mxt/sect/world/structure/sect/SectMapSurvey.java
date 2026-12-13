package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;

public final class SectMapSurvey {
    public record Result(SectInfo.@Nullable Id id, List<StructurePiece> pieces) {
        public Result {
            pieces = List.copyOf(pieces);
        }
    }

    private SectMapSurvey() {
    }

    public static CompletableFuture<Result> at(ServerLevel level, BlockPos pos) {
        Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        List<StructureStart> nearby = level.structureManager().startsForStructure(ChunkPos.containing(pos),
                structure -> registry.wrapAsHolder(structure).is(SectStructureTags.SECT));
        for (StructureStart start : nearby) {
            if (!start.getBoundingBox().intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())) continue;
            List<StructurePiece> here = start.getPieces();
            ChunkPos root = start.getChunkPos();
            Identifier structureId = registry.getResourceKey(start.getStructure()).orElseThrow().identifier();
            if (!(start.getStructure() instanceof LargeSectStructure large))
                return CompletableFuture.completedFuture(new Result(new SectInfo.Id(structureId, root), here));
            if (!large.isPrimary()) {
                OptionalLong owner = here.stream().map(piece -> switch (piece) {
                    case MountainLandform land -> land.campusRoot();
                    case MountainWorksPiece works -> works.campusRoot();
                    case SectGroundPiece ground -> ground.districtRoot();
                    default -> OptionalLong.empty();
                }).flatMapToLong(OptionalLong::stream).findFirst();
                if (owner.isEmpty()) return CompletableFuture.completedFuture(new Result(new SectInfo.Id(structureId, root), here));
                root = ChunkPos.unpack(owner.getAsLong());
            }
            ServerChunkCache chunks = level.getChunkSource();
            SectPlacementLinks.Link link = SectPlacementLinks.get(level.registryAccess(), chunks.randomState()).forStructure(large);
            if (link == null) return CompletableFuture.completedFuture(new Result(new SectInfo.Id(structureId, root), here));
            structureId = link.primaryKey().identifier();
            Structure district = registry.getOrThrow(link.core().distinctStructure()).value();
            LinkedHashSet<ChunkPos> planned = new LinkedHashSet<>(link.district().districtStartsAt(level, chunks.getGeneratorState().getLevelSeed(), root));
            planned.add(root);
            LinkedHashSet<ChunkPos> anchors = new LinkedHashSet<>(planned);
            anchors.add(start.getChunkPos());
            ArrayList<CompletableFuture<List<StructurePiece>>> sections = new ArrayList<>();
            for (ChunkPos anchor : anchors) {
                sections.add(anchor.equals(start.getChunkPos()) ? CompletableFuture.completedFuture(here)
                        : pieces(level, anchor, anchor.equals(root) ? link.primary() : district, root));
            }
            Identifier primaryId = structureId;
            ChunkPos campusRoot = root;
            return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenApply(ignored ->
                    new Result(new SectInfo.Id(primaryId, campusRoot), sections.stream().flatMap(section -> section.join().stream()).toList()));
        }
        return CompletableFuture.completedFuture(new Result(null, List.of()));
    }

    private static CompletableFuture<List<StructurePiece>> pieces(ServerLevel level, ChunkPos anchor, Structure structure, ChunkPos root) {
        ServerChunkCache chunks = level.getChunkSource();
        LevelChunk loaded = chunks.getChunkNow(anchor.x(), anchor.z());
        if (loaded != null)
            return CompletableFuture.completedFuture(owned(loaded.getStartForStructure(structure), root));
        String id = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getResourceKey(structure).orElseThrow().identifier().toString();
        CollectFields fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"),
                new FieldSelector(CompoundTag.TYPE, "structures"));
        long seed = chunks.getGeneratorState().getLevelSeed();
        return chunks.chunkScanner().scanChunk(anchor, fields).thenApplyAsync(ignored -> {
            if (fields.getResult() instanceof CompoundTag chunk && SerializableChunkData.getChunkStatusFromTag(chunk).isOrAfter(ChunkStatus.STRUCTURE_STARTS)) {
                return chunk.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts").getCompound(id)
                        .map(tag -> owned(StructureStart.loadStaticStart(StructurePieceSerializationContext.fromLevel(level), tag, seed), root))
                        .orElseGet(List::of);
            }
            ChunkGenerator generator = chunks.getGenerator();
            Structure.GenerationContext context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                    chunks.randomState(), level.getStructureManager(), seed, anchor, level, structure.biomes()::contains);
            return structure.findValidGenerationPoint(context).map(stub -> stub.getPiecesBuilder().build().pieces())
                    .filter(list -> belongsTo(list, root)).orElseGet(List::of);
        }, level.getServer());
    }

    private static List<StructurePiece> owned(StructureStart start, ChunkPos root) {
        return start != null && start.isValid() && belongsTo(start.getPieces(), root) ? start.getPieces() : List.of();
    }

    private static boolean belongsTo(List<StructurePiece> pieces, ChunkPos root) {
        for (StructurePiece piece : pieces) {
            if (piece instanceof MountainLandform land && land.campusRoot().isPresent())
                return land.campusRoot().getAsLong() == root.pack();
            if (piece instanceof MountainWorksPiece works && works.campusRoot().isPresent())
                return works.campusRoot().getAsLong() == root.pack();
            if (piece instanceof SectGroundPiece ground && ground.districtRoot().isPresent())
                return ground.districtRoot().getAsLong() == root.pack();
        }
        return true;
    }
}
