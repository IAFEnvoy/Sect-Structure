package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.material.MapColor;

import java.nio.ByteBuffer;
import java.util.*;

public final class SectMapDrawing {
    private static final int SIDE = SectMapChart.SIDE;
    private static final byte PAPER = ink(MapColor.SAND), ROAD = ink(MapColor.STONE), TIMBER = ink(MapColor.WOOD);
    private static final byte ARENA = ink(MapColor.COLOR_ORANGE), PLAZA = ink(MapColor.CLAY), HALL = ink(MapColor.TERRACOTTA_CYAN), LANDMARK = ink(MapColor.TERRACOTTA_RED);
    private static final MapColor[] RELIEF = {MapColor.TERRACOTTA_GREEN, MapColor.TERRACOTTA_LIGHT_GREEN, MapColor.TERRACOTTA_LIGHT_GRAY,
            MapColor.TERRACOTTA_WHITE, MapColor.SNOW};
    private final byte[] colors = new byte[SIDE * SIDE];
    private byte[] elevations = new byte[0];
    private final int cx, cz, step;

    private SectMapDrawing(BoundingBox bounds) {
        this.cx = bounds.getCenter().getX();
        this.cz = bounds.getCenter().getZ();
        int spacing = 1;
        while (spacing < SectMapChart.MAX_UNITS_PER_PIXEL && 112 * spacing < Math.max(bounds.getXSpan(), bounds.getZSpan()))
            spacing *= 2;
        this.step = spacing;
        Arrays.fill(this.colors, PAPER);
    }

    public static SectMapChart draw(ServerLevel level, List<StructurePiece> pieces) {
        BoundingBox bounds = BoundingBox.encapsulatingBoxes(pieces.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
        SectMapDrawing map = new SectMapDrawing(bounds);
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        CultivationRealmPlan terrain = sampler.continentalness() instanceof CultivationRealmTerrain ? CultivationRealmTerrain.plan(sampler) : null;
        if (terrain != null) {
            List<MountainLandform> districts = pieces.stream().filter(MountainLandform.class::isInstance).map(MountainLandform.class::cast).toList();
            map.elevations = sampleContours(terrain, map.cx, map.cz, map.step, districts);
            if (!districts.isEmpty()) map.relief(districts, terrain);
        }
        for (StructurePiece piece : pieces) {
            if (piece instanceof SectStairway road) {
                int[] treads = road.packedTreads();
                for (int i = 0; i < treads.length; i += 4) {
                    int index = map.index(treads[i], treads[i + 2]);
                    if (index >= 0 && map.colors[index] != TIMBER && map.colors[index] != ARENA)
                        map.colors[index] = SectStairway.isTimber(treads[i + 3]) ? TIMBER : ROAD;
                }
            } else if (piece instanceof MountainSurfaceRoad surface) {
                for (MountainSurfaceRoad.Guide guide : surface.guides())
                    for (BlockPos point : guide.points()) {
                        int index = map.index(point.getX(), point.getZ());
                        if (index >= 0 && map.colors[index] != TIMBER && map.colors[index] != ARENA && map.colors[index] != PLAZA)
                            map.colors[index] = ROAD;
                    }
            } else if (piece instanceof MountainWorksPiece works && works.road()) {
                for (MountainWorks.Run run : works.runs()) {
                    int index = map.index(run.x(), run.z());
                    if (index < 0 || map.colors[index] == TIMBER || map.colors[index] == ARENA) continue;
                    switch (run.material()) {
                        case PAVING, PATH, INFILL, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST, STAIRS_EAST, LINING ->
                                map.colors[index] = map.colors[index] == PLAZA ? PLAZA : ROAD;
                        case PLAZA -> map.colors[index] = PLAZA;
                        case DECK, WALKWAY -> map.colors[index] = TIMBER;
                        default -> {
                        }
                    }
                }
            } else if (piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof SinglePoolElement element) {
                String path = element.getTemplateLocation().getPath();
                if (path.startsWith("roads/"))
                    map.fill(piece.getBoundingBox(), path.contains("bridge") ? TIMBER : ROAD);
                else if (path.startsWith("sect/plazas/bases/")) map.fill(piece.getBoundingBox(), PLAZA);
            }
        }
        Map<BlockPos, SectMapMarker> markers = new LinkedHashMap<>();
        for (StructurePiece piece : pieces) {
            List<SectMapMarker> interests = switch (piece) {
                case MountainLandform land -> land.mapInterests();
                case MountainWorksPiece works -> works.mapInterests();
                default -> List.of();
            };
            for (SectMapMarker interest : interests)
                if (interest.kind() != Kind.LANDMARK && markers.size() < SectMapMarker.LIMIT)
                    markers.putIfAbsent(interest.position(), interest);
        }
        for (StructurePiece piece : pieces) {
            String label = "";
            Kind kind = null;
            Optional<ResourceKey<SectPeak>> peak = Optional.empty();
            if (piece instanceof MountainHall hall) {
                kind = hall.mapKind();
                peak = Optional.ofNullable(hall.peakSchool()).map(SectPeak::key);
                if (hall.hasPeakName()) label = hall.label(level.getServer().getResourceManager()).getString();
            } else if (piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof SinglePoolElement element) {
                String path = element.getTemplateLocation().getPath();
                if (path.startsWith("roads/") || path.startsWith("sect/plazas/")) continue;
                if (path.startsWith("sect/gates/")) kind = Kind.GATE;
                else if (path.startsWith("sect/training/training_yard_")) kind = Kind.ARENA;
                else if (path.startsWith("sect/halls/hall_") || path.startsWith("sect/halls/inner_hall_"))
                    kind = Kind.HALL;
                else if (path.startsWith("sect/halls/ancestral_") || path.startsWith("sect/courtyards/centered/ancestral_"))
                    kind = Kind.ANCESTRAL;
            } else continue;
            map.fill(piece.getBoundingBox(), kind == Kind.ARENA ? ARENA : kind == null ? HALL : LANDMARK);
            if (kind != null && kind != Kind.LANDMARK && markers.size() < SectMapMarker.LIMIT) {
                BoundingBox box = piece.getBoundingBox();
                BlockPos position = box.getCenter().atY(box.minY() + 2);
                markers.put(position, new SectMapMarker(position, kind, label, peak));
            }
        }
        return new SectMapChart(level.dimension().identifier(), map.cx, map.cz, map.step, map.colors, List.copyOf(markers.values()), map.elevations);
    }

    private static byte[] sampleContours(CultivationRealmPlan terrain, int cx, int cz, int step, List<MountainLandform> districts) {
        int size = SectMapChart.ELEVATION_SIDE;
        ByteBuffer result = ByteBuffer.allocate(SectMapChart.ELEVATION_BYTES);
        for (int row = 0; row < size; row++) {
            int z = cz + ((2 * row + 1) - SIDE / 2) * step;
            for (int col = 0; col < size; col++) {
                int x = cx + ((2 * col + 1) - SIDE / 2) * step;
                CultivationRealmPlan.Column column = terrain.sample(x, z);
                int natural = (int) Math.round(column.floor());
                //noinspection MathRoundingWithIntArgument
                int y = column.waterLevel() > 0 ? Math.round(column.waterLevel()) : natural;
                if (column.waterLevel() <= 0)
                    for (MountainLandform district : districts) {
                        if (!district.getBoundingBox().intersects(x, z, x, z)) continue;
                        int built = district.mapSurface(x, z, natural);
                        if (built != Integer.MIN_VALUE) y = built;
                        break;
                    }
                result.putShort((short) y);
            }
        }
        return result.array();
    }

    private static byte ink(MapColor color) {
        return color.getPackedId(MapColor.Brightness.NORMAL);
    }

    private int pixel(int coordinate, int center) {
        return 64 + Math.floorDiv(coordinate - center, this.step);
    }

    private int index(int x, int z) {
        int u = this.pixel(x, this.cx), v = this.pixel(z, this.cz);
        return u < 0 || u >= SIDE || v < 0 || v >= SIDE ? -1 : u + v * SIDE;
    }

    private void fill(BoundingBox box, byte color) {
        int left = Math.clamp(this.pixel(box.minX(), this.cx), 0, SIDE), right = Math.clamp(this.pixel(box.maxX(), this.cx) + 1, 0, SIDE);
        for (int v = Math.max(0, this.pixel(box.minZ(), this.cz)); v <= Math.min(SIDE - 1, this.pixel(box.maxZ(), this.cz)); v++)
            Arrays.fill(this.colors, v * SIDE + left, v * SIDE + right, color);
    }

    private void relief(List<MountainLandform> districts, CultivationRealmPlan terrain) {
        int[] elevations = new int[this.colors.length];
        boolean[] water = new boolean[this.colors.length];
        byte[] courts = new byte[this.colors.length];
        for (int v = 0; v < SIDE; v++) {
            for (int u = 0; u < SIDE; u++) {
                int i = u + v * SIDE;
                CultivationRealmPlan.Column column = terrain.sample(this.worldX(u), this.worldZ(v));
                water[i] = column.waterLevel() > 0;
                elevations[i] = (int) Math.round(water[i] ? column.waterLevel() : column.floor());
            }
        }
        for (MountainLandform land : districts) {
            BoundingBox box = land.getBoundingBox();
            for (int v = Math.max(0, this.pixel(box.minZ(), this.cz)); v <= Math.min(SIDE - 1, this.pixel(box.maxZ(), this.cz)); v++) {
                for (int u = Math.max(0, this.pixel(box.minX(), this.cx)); u <= Math.min(SIDE - 1, this.pixel(box.maxX(), this.cx)); u++) {
                    int x = this.worldX(u), z = this.worldZ(v), i = u + v * SIDE;
                    if (water[i] || !box.intersects(x, z, x, z)) continue;
                    Optional<Kind> plaza = land.mapPlaza(x, z);
                    if (plaza.isPresent()) courts[i] = plaza.get() == Kind.ARENA ? ARENA : PLAZA;
                    else elevations[i] = land.mapSurface(x, z, elevations[i]);
                }
            }
        }
        int gate = districts.getFirst().mapDatum();
        for (int v = 0; v < SIDE; v++) {
            for (int u = 0; u < SIDE; u++) {
                int i = u + v * SIDE;
                if (courts[i] != 0 || water[i]) {
                    this.colors[i] = courts[i] != 0 ? courts[i] : ink(MapColor.WATER);
                    continue;
                }
                int y = elevations[i];
                int north = elevations[u + Math.max(0, v - 1) * SIDE];
                int west = elevations[Math.max(0, u - 1) + v * SIDE];
                int rise = y * 2 - north - west;
                MapColor.Brightness shade = rise > 2 ? MapColor.Brightness.HIGH : rise < -2 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                int band = Math.clamp(Math.floorDiv(y - gate + 12, 22), 0, RELIEF.length - 1);
                this.colors[i] = RELIEF[band].getPackedId(shade);
            }
        }
    }

    private int worldX(int pixel) {
        return this.cx + (pixel - 64) * this.step + this.step / 2;
    }

    private int worldZ(int pixel) {
        return this.cz + (pixel - 64) * this.step + this.step / 2;
    }
}
