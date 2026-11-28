package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.*;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElementType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Map;

public final class SectWorldgen {
    public static final TagKey<Structure> ALL_STRUCTURES = TagKey.create(Registries.STRUCTURE, id("all"));
    public static final DeferredRegister<StructureType<?>> STRUCTURES = DeferredRegister.create(Registries.STRUCTURE_TYPE, Sect.MOD_ID);
    public static final DeferredRegister<StructurePlacementType<?>> PLACEMENTS = DeferredRegister.create(Registries.STRUCTURE_PLACEMENT, Sect.MOD_ID);
    public static final DeferredRegister<StructurePieceType> PIECES = DeferredRegister.create(Registries.STRUCTURE_PIECE, Sect.MOD_ID);
    public static final DeferredRegister<StructurePoolElementType<?>> ELEMENTS = DeferredRegister.create(Registries.STRUCTURE_POOL_ELEMENT, Sect.MOD_ID);
    public static final DeferredRegister<StructureProcessorType<?>> PROCESSORS = DeferredRegister.create(Registries.STRUCTURE_PROCESSOR, Sect.MOD_ID);
    public static final DeferredHolder<StructureType<?>, StructureType<LargeSectStructure>> LARGE =
            STRUCTURES.register("large_sect", () -> () -> LargeSectStructure.CODEC);
    public static final DeferredHolder<StructureType<?>, StructureType<SectJigsawStructure>> JIGSAW =
            STRUCTURES.register("jigsaw", () -> () -> SectJigsawStructure.CODEC);
    public static final DeferredHolder<StructurePlacementType<?>, StructurePlacementType<SectPlacement>> PLACEMENT =
            PLACEMENTS.register("sect_placement", () -> () -> SectPlacement.CODEC);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> GROUND =
            PIECES.register("ground", () -> (StructurePieceType.ContextlessType) SectGroundPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> TERRACE_EDGE =
            PIECES.register("terrace_edge", () -> (StructurePieceType.ContextlessType) SectTerraceEdge::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> STAIRWAY =
            PIECES.register("stairway", () -> (StructurePieceType.ContextlessType) SectStairway::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> WALL =
            PIECES.register("wall", () -> (StructurePieceType.ContextlessType) SectWallPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> ROAD_ENTRANCE =
            PIECES.register("road_entrance", () -> (StructurePieceType.ContextlessType) SectFrontage.Entrance::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> ROAD_LAMP =
            PIECES.register("road_lamp", () -> (StructurePieceType.ContextlessType) SectRoadLamp::new);
    public static final DeferredHolder<StructurePoolElementType<?>, StructurePoolElementType<SectStreetElement>> STREET =
            ELEMENTS.register("street", () -> () -> SectStreetElement.CODEC);
    public static final DeferredHolder<StructureProcessorType<?>, StructureProcessorType<SectWallConnectionsProcessor>> WALL_CONNECTIONS =
            PROCESSORS.register("wall_connections", () -> () -> SectWallConnectionsProcessor.CODEC);

    private SectWorldgen() {
    }

    public static void register(IEventBus bus) {
        STRUCTURES.register(bus);
        PLACEMENTS.register(bus);
        PIECES.register(bus);
        ELEMENTS.register(bus);
        PROCESSORS.register(bus);
    }

    public static boolean intersectsLake(WorldGenRegion region, BoundingBox lake) {
        Registry<Structure> registry = region.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (ChunkPos chunk : lake.intersectingChunks().toList()) {
            if (region.getCenter().getChessboardDistance(chunk) > 1) {
                continue;
            }
            Map<Structure, LongSet> references = region.getChunk(chunk.x(), chunk.z(), ChunkStatus.STRUCTURE_REFERENCES).getAllReferences();
            for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
                Structure structure = entry.getKey();
                if (!registry.wrapAsHolder(structure).is(ALL_STRUCTURES)) {
                    continue;
                }
                for (LongIterator iterator = entry.getValue().iterator(); iterator.hasNext(); ) {
                    ChunkPos origin = ChunkPos.unpack(iterator.nextLong());
                    // A neighboring chunk can reference a sect start outside this generation region.
                    if (!region.hasChunk(origin.x(), origin.z())) {
                        return true;
                    }
                    StructureStart start = region.getChunk(origin.x(), origin.z(), ChunkStatus.STRUCTURE_STARTS).getStartForStructure(structure);
                    if (start != null && start.isValid() && start.getBoundingBox().intersects(lake)
                            && start.getPieces().stream().anyMatch(piece -> !(piece instanceof SectTerraceEdge)
                            && piece.getBoundingBox().intersects(lake))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(Sect.MOD_ID, path);
    }
}
