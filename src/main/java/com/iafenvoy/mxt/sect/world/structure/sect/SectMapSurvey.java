package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class SectMapSurvey {
    private SectMapSurvey() {
    }

    public static CompletableFuture<List<StructurePiece>> at(ServerLevel level, BlockPos pos) {
        var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var nearby = level.structureManager().startsForStructure(ChunkPos.containing(pos),
                structure -> registry.wrapAsHolder(structure).is(SectStructureTags.SECT));
        for (var start : nearby) {
            if (!start.getBoundingBox().intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())) continue;
            var here = start.getPieces();
            if (!(start.getStructure() instanceof LargeSectStructure large)) return CompletableFuture.completedFuture(here);
            ChunkPos root = start.getChunkPos();
            if (!large.isPrimary()) {
                OptionalLong owner = here.stream().map(piece -> switch (piece) {
                    case MountainLandform land -> land.campusRoot();
                    case SectGroundPiece ground -> ground.districtRoot();
                    default -> OptionalLong.empty();
                }).flatMapToLong(OptionalLong::stream).findFirst();
                if (owner.isEmpty()) return CompletableFuture.completedFuture(here);
                root = ChunkPos.unpack(owner.getAsLong());
            }
            var chunks = level.getChunkSource();
            var link = SectPlacementLinks.get(level.registryAccess(), chunks.randomState()).forStructure(large);
            if (link == null) return CompletableFuture.completedFuture(here);
            var district = registry.getOrThrow(link.core().distinctStructure()).value();
            var planned = new LinkedHashSet<>(link.district().districtStartsAt(level, chunks.getGeneratorState().getLevelSeed(), root));
            planned.add(root);
            var anchors = new LinkedHashSet<>(planned);
            if (link.mountain()) {
                // Saved sectors can outlive the plan that placed them, including after a data-pack change.
                int reach = link.reach() / 16, step = MountainSect.SECTOR_CHUNKS;
                for (int dx = -reach / step * step; dx <= reach; dx += step)
                    for (int dz = -reach / step * step; dz <= reach; dz += step)
                        anchors.add(new ChunkPos(root.x() + dx, root.z() + dz));
            }
            anchors.add(start.getChunkPos());
            var sections = new ArrayList<CompletableFuture<List<StructurePiece>>>();
            for (var anchor : anchors) {
                sections.add(anchor.equals(start.getChunkPos()) ? CompletableFuture.completedFuture(here)
                        : pieces(level, anchor, anchor.equals(root) ? link.primary() : district, root, planned.contains(anchor)));
            }
            return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenApply(ignored ->
                    sections.stream().flatMap(section -> section.join().stream()).toList());
        }
        return CompletableFuture.completedFuture(List.of());
    }

    private static CompletableFuture<List<StructurePiece>> pieces(ServerLevel level, ChunkPos anchor, Structure structure, ChunkPos root,
                                                                   boolean planned) {
        var chunks = level.getChunkSource();
        var loaded = chunks.getChunkNow(anchor.x(), anchor.z());
        if (loaded != null) return CompletableFuture.completedFuture(owned(loaded.getStartForStructure(structure), root));
        String id = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getResourceKey(structure).orElseThrow().identifier().toString();
        var fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"),
                new FieldSelector(CompoundTag.TYPE, "structures"));
        long seed = chunks.getGeneratorState().getLevelSeed();
        return chunks.chunkScanner().scanChunk(anchor, fields).thenApplyAsync(ignored -> {
            if (fields.getResult() instanceof CompoundTag chunk && SerializableChunkData.getChunkStatusFromTag(chunk).isOrAfter(ChunkStatus.STRUCTURE_STARTS)) {
                return chunk.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts").getCompound(id)
                        .map(tag -> owned(StructureStart.loadStaticStart(StructurePieceSerializationContext.fromLevel(level), tag, seed), root))
                        .orElseGet(List::of);
            }
            if (!planned) return List.of();
            var generator = chunks.getGenerator();
            var context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                    chunks.randomState(), level.getStructureManager(), seed, anchor, level, structure.biomes()::contains);
            return structure.findValidGenerationPoint(context).map(stub -> stub.getPiecesBuilder().build().pieces())
                    .filter(list -> belongsTo(list, root)).orElseGet(List::of);
        }, level.getServer());
    }

    private static List<StructurePiece> owned(StructureStart start, ChunkPos root) {
        return start != null && start.isValid() && belongsTo(start.getPieces(), root) ? start.getPieces() : List.of();
    }

    private static boolean belongsTo(List<StructurePiece> pieces, ChunkPos root) {
        for (var piece : pieces) {
            if (piece instanceof MountainLandform land && land.campusRoot().isPresent()) return land.campusRoot().getAsLong() == root.pack();
            if (piece instanceof SectGroundPiece ground && ground.districtRoot().isPresent()) return ground.districtRoot().getAsLong() == root.pack();
        }
        return true;
    }
}
