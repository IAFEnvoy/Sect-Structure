package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.worldgen.road.SectRoadLamp;
import com.iafenvoy.mxt.sect.worldgen.road.SectStairway;
import com.iafenvoy.mxt.sect.worldgen.road.SectWallPiece;
import com.iafenvoy.mxt.sect.worldgen.structure.SectFrontage;
import com.iafenvoy.mxt.sect.worldgen.structure.SectRetreatPiece;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerraceEdge;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructurePieceTypes {
    public static final DeferredRegister<StructurePieceType> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_PIECE, Sect.MOD_ID);

    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> GROUND = REGISTRY.register("ground", () -> SectGroundPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> TERRACE_EDGE = REGISTRY.register("terrace_edge", () -> SectTerraceEdge::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> STAIRWAY = REGISTRY.register("stairway", () -> SectStairway::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> WALL = REGISTRY.register("wall", () -> SectWallPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> ROAD_ENTRANCE = REGISTRY.register("road_entrance", () -> SectFrontage.Entrance::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> ROAD_LAMP = REGISTRY.register("road_lamp", () -> SectRoadLamp::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.StructureTemplateType> RETREAT = REGISTRY.register("retreat", () -> SectRetreatPiece::new);
}
