package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.atlas.model.SectMapChart;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.material.MapColor;

import java.nio.ByteBuffer;
import java.util.*;

public final class SectMapDrawing {
    private static final int SIDE = SectMapChart.SIDE;
    private static final byte PAPER = ink(MapColor.SAND), ROAD = ink(MapColor.STONE), TIMBER = ink(MapColor.WOOD);
    private static final byte PLAZA = ink(MapColor.CLAY), HALL = ink(MapColor.TERRACOTTA_CYAN), LANDMARK = ink(MapColor.TERRACOTTA_RED);
    private static final MapColor[] RELIEF = {MapColor.TERRACOTTA_GREEN, MapColor.TERRACOTTA_LIGHT_GREEN, MapColor.TERRACOTTA_LIGHT_GRAY,
            MapColor.TERRACOTTA_WHITE, MapColor.SNOW};
    private final byte[] colors = new byte[SIDE * SIDE];
    private byte[] elevations = new byte[0];
    private final int cx, cz, step;

    private SectMapDrawing(BoundingBox bounds) {
        cx = bounds.getCenter().getX();
        cz = bounds.getCenter().getZ();
        int spacing = 1;
        while (spacing < SectMapChart.MAX_UNITS_PER_PIXEL
                && 112 * spacing < Math.max(bounds.getXSpan(), bounds.getZSpan())) spacing *= 2;
        step = spacing;
        Arrays.fill(colors, PAPER);
    }

    public static SectMapChart draw(ServerLevel level, List<StructurePiece> pieces) {
        var bounds = BoundingBox.encapsulatingBoxes(pieces.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
        var map = new SectMapDrawing(bounds);
        var sampler = level.getChunkSource().randomState().sampler();
        var terrain = sampler.continentalness() instanceof CultivationRealmTerrain ? CultivationRealmTerrain.plan(sampler) : null;
        if (terrain != null) {
            var districts = pieces.stream().filter(MountainLandform.class::isInstance).map(MountainLandform.class::cast).toList();
            map.elevations = sampleContours(terrain, map.cx, map.cz, map.step, districts);
            if (!districts.isEmpty()) map.relief(districts, terrain);
        }
        for (var piece : pieces) {
            if (piece instanceof SectStairway road) {
                int[] treads = road.packedTreads();
                for (int i = 0; i < treads.length; i += 4) {
                    int index = map.index(treads[i], treads[i + 2]);
                    if (index >= 0 && map.colors[index] != TIMBER)
                        map.colors[index] = SectStairway.isTimber(treads[i + 3]) ? TIMBER : ROAD;
                }
            } else if (piece instanceof MountainWorksPiece works && works.road()) {
                for (var run : works.runs()) {
                    int index = map.index(run.x(), run.z());
                    if (index < 0 || map.colors[index] == TIMBER) continue;
                    switch (run.material()) {
                        case PAVING, PATH, INFILL, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST, STAIRS_EAST, LINING -> map.colors[index] = ROAD;
                        case DECK -> map.colors[index] = TIMBER;
                        default -> { }
                    }
                }
            } else if (piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof SinglePoolElement element) {
                String path = element.getTemplateLocation().getPath();
                if (path.startsWith("roads/")) map.fill(piece.getBoundingBox(), path.contains("bridge") ? TIMBER : ROAD);
                else if (path.startsWith("plazas/bases/")) map.fill(piece.getBoundingBox(), PLAZA);
            }
        }
        var markers = new LinkedHashMap<BlockPos, SectMapMarker>();
        for (var piece : pieces) {
            List<SectMapMarker> interests = switch (piece) {
                case MountainLandform land -> land.mapInterests();
                case MountainWorksPiece works -> works.mapInterests();
                default -> List.of();
            };
            for (var interest : interests)
                if (interest.kind() != Kind.LANDMARK && markers.size() < SectMapMarker.LIMIT)
                    markers.putIfAbsent(interest.position(), interest);
        }
        for (var piece : pieces) {
            String label = "";
            Kind kind = null;
            if (piece instanceof MountainHall hall) {
                kind = hall.mapKind();
                if (hall.hasPeakName()) label = hall.label(level.getServer().getResourceManager());
            } else if (piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof SinglePoolElement element) {
                String path = element.getTemplateLocation().getPath();
                if (path.startsWith("roads/") || path.startsWith("plazas/")) continue;
                if (path.startsWith("gates/")) kind = Kind.GATE;
                else if (path.startsWith("halls/hall_") || path.startsWith("halls/inner_hall_")) kind = Kind.HALL;
                else if (path.startsWith("halls/ancestral_") || path.startsWith("courtyards/centered/ancestral_")) kind = Kind.ANCESTRAL;
            } else continue;
            map.fill(piece.getBoundingBox(), kind == null ? HALL : LANDMARK);
            if (kind != null && kind != Kind.LANDMARK && markers.size() < SectMapMarker.LIMIT) {
                var box = piece.getBoundingBox();
                var position = box.getCenter().atY(box.minY() + 2);
                markers.put(position, new SectMapMarker(position, kind, label));
            }
        }
        return new SectMapChart(level.dimension().identifier(), map.cx, map.cz, map.step,
                ByteBuffer.wrap(map.colors), List.copyOf(markers.values()), ByteBuffer.wrap(map.elevations));
    }

    private static byte[] sampleContours(CultivationRealmPlan terrain, int cx, int cz, int step, List<MountainLandform> districts) {
        int size = SectMapChart.ELEVATION_SIDE;
        ByteBuffer result = ByteBuffer.allocate(SectMapChart.ELEVATION_BYTES);
        for (int row = 0; row < size; row++) {
            int z = cz + ((2 * row + 1) - SIDE / 2) * step;
            for (int col = 0; col < size; col++) {
                int x = cx + ((2 * col + 1) - SIDE / 2) * step;
                var column = terrain.sample(x, z);
                int natural = (int) Math.round(column.floor());
                int y = column.waterLevel() > 0 ? (int) Math.round(column.waterLevel()) : natural;
                if (column.waterLevel() <= 0) {
                    for (var district : districts) {
                        if (!district.getBoundingBox().intersects(x, z, x, z)) continue;
                        int built = district.mapSurface(x, z, natural);
                        if (built != Integer.MIN_VALUE) y = built;
                        break;
                    }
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
        return 64 + Math.floorDiv(coordinate - center, step);
    }

    private int index(int x, int z) {
        int u = pixel(x, cx), v = pixel(z, cz);
        return u < 0 || u >= SIDE || v < 0 || v >= SIDE ? -1 : u + v * SIDE;
    }

    private void fill(BoundingBox box, byte color) {
        int left = Math.clamp(pixel(box.minX(), cx), 0, SIDE), right = Math.clamp(pixel(box.maxX(), cx) + 1, 0, SIDE);
        for (int v = Math.max(0, pixel(box.minZ(), cz)); v <= Math.min(SIDE - 1, pixel(box.maxZ(), cz)); v++)
            Arrays.fill(colors, v * SIDE + left, v * SIDE + right, color);
    }

    private void relief(List<MountainLandform> districts, CultivationRealmPlan terrain) {
        int[] elevations = new int[colors.length];
        boolean[] water = new boolean[colors.length], courts = new boolean[colors.length];
        for (int v = 0; v < SIDE; v++) {
            for (int u = 0; u < SIDE; u++) {
                int i = u + v * SIDE;
                var column = terrain.sample(worldX(u), worldZ(v));
                water[i] = column.waterLevel() > 0;
                elevations[i] = (int) Math.round(water[i] ? column.waterLevel() : column.floor());
            }
        }
        for (var land : districts) {
            var box = land.getBoundingBox();
            for (int v = Math.max(0, pixel(box.minZ(), cz)); v <= Math.min(SIDE - 1, pixel(box.maxZ(), cz)); v++) {
                for (int u = Math.max(0, pixel(box.minX(), cx)); u <= Math.min(SIDE - 1, pixel(box.maxX(), cx)); u++) {
                    int x = worldX(u), z = worldZ(v), i = u + v * SIDE;
                    if (water[i] || !box.intersects(x, z, x, z)) continue;
                    int height = land.mapSurface(x, z, elevations[i]);
                    if (height == Integer.MIN_VALUE) courts[i] = true;
                    else elevations[i] = height;
                }
            }
        }
        int gate = districts.getFirst().mapDatum();
        for (int v = 0; v < SIDE; v++) {
            for (int u = 0; u < SIDE; u++) {
                int i = u + v * SIDE;
                if (courts[i] || water[i]) {
                    colors[i] = courts[i] ? PLAZA : ink(MapColor.WATER);
                    continue;
                }
                int y = elevations[i];
                int north = elevations[u + Math.max(0, v - 1) * SIDE];
                int west = elevations[Math.max(0, u - 1) + v * SIDE];
                int rise = y * 2 - north - west;
                var shade = rise > 2 ? MapColor.Brightness.HIGH : rise < -2 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                int band = Math.clamp(Math.floorDiv(y - gate + 12, 22), 0, RELIEF.length - 1);
                colors[i] = RELIEF[band].getPackedId(shade);
            }
        }
    }

    private int worldX(int pixel) {
        return cx + (pixel - 64) * step + step / 2;
    }

    private int worldZ(int pixel) {
        return cz + (pixel - 64) * step + step / 2;
    }

}
