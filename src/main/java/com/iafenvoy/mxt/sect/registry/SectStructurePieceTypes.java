package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import com.iafenvoy.mxt.sect.world.road.SectShortcuts;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.sect.SectWallPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSurfaceRoad;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectStructurePieceTypes {
    public static final DeferredRegister<StructurePieceType> REGISTRY = DeferredRegister.create(Registries.STRUCTURE_PIECE, Sect.MOD_ID);

    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> GROUND = REGISTRY.register("ground", () -> SectGroundPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> MOUNTAIN_LANDFORM = REGISTRY.register("mountain_landform", () -> MountainLandform::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> MOUNTAIN_WORKS = REGISTRY.register("mountain_works", () -> MountainWorksPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> MOUNTAIN_SURFACE_ROAD = REGISTRY.register("mountain_surface_road", () -> MountainSurfaceRoad::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.StructureTemplateType> MOUNTAIN_HALL = REGISTRY.register("mountain_hall", () -> MountainHall::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> TERRACE_EDGE = REGISTRY.register("terrace_edge", () -> SectTerraceEdge::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> STAIRWAY = REGISTRY.register("stairway", () -> SectStairway::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> WALL = REGISTRY.register("wall", () -> SectWallPiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> ROAD_ENTRANCE = REGISTRY.register("road_entrance", () -> SectShortcuts.Entrance::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> ROAD_LAMP = REGISTRY.register("road_lamp", () -> SectRoadLamp::new);
}
