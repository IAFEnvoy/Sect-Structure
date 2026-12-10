package com.iafenvoy.mxt.sect.world.terrain;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

final class SectTerrainColumns implements SectTerrain.Ground {
    private static final Predicate<BlockState> SURFACE = Heightmap.Types.WORLD_SURFACE_WG.isOpaque();
    private static final Predicate<BlockState> FLOOR = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();
    private static final Cache<CellKey, Heights[]> SAMPLED_CELLS = CacheBuilder.newBuilder()
            .maximumWeight(262_144).weigher((CellKey _, Heights[] heights) -> heights.length)
            .expireAfterAccess(Duration.ofMinutes(2)).build();

    private final Structure.GenerationContext context;
    private final @Nullable CellSampler sampler;
    private final Long2ObjectOpenHashMap<Heights> columns = new Long2ObjectOpenHashMap<>();

    SectTerrainColumns(Structure.GenerationContext context) {
        this.context = context;
        ChunkGenerator generator = context.chunkGenerator();
        this.sampler = generator.getClass() == NoiseBasedChunkGenerator.class || generator instanceof CultivationRealmChunkGenerator ? new CellSampler((NoiseBasedChunkGenerator) generator) : null;
    }

    @Override
    public int at(int x, int z) {
        return this.heights(x, z).surface();
    }

    @Override
    public int solidAt(int x, int z) {
        return this.heights(x, z).floor();
    }

    @Override
    public int waterDepth(int x, int z) {
        Heights heights = this.heights(x, z);
        return Math.max(0, heights.surface() - heights.floor());
    }

    @Override
    public boolean allowsCountyBridge(int x, int z) {
        if (!(this.context.chunkGenerator() instanceof CultivationRealmChunkGenerator)) return true;
        CultivationRealmPlan.Column column = CultivationRealmTerrain.plan(this.context.randomState().sampler()).sample(x, z);
        return !column.inlandLake() && !column.ocean();
    }

    private Heights heights(int x, int z) {
        if (this.sampler != null) return this.sampler.heights(x, z);
        return this.columns.computeIfAbsent(ChunkPos.pack(x, z), ignored -> {
            ChunkGenerator generator = this.context.chunkGenerator();
            return new Heights(generator.getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, this.context.heightAccessor(), this.context.randomState()), generator.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, this.context.heightAccessor(), this.context.randomState()));
        });
    }

    private record TerrainKey(RandomState random, NoiseGeneratorSettings settings, int minY, int height) {
    }

    private record CellKey(TerrainKey terrain, long cell) {
    }

    private record Heights(int surface, int floor) {
    }

    private final class CellSampler {
        private static final int NOISE_CHUNK_CACHE_SIZE = 12;
        private final NoiseGeneratorSettings settings;
        private final NoiseSettings noiseSettings;
        private final TerrainKey terrain;
        private final Aquifer.FluidPicker fluids;
        private final NoiseBasedChunkGenerator generator;
        private final int width, height;
        private final int minCellY, cellCountY, emptyY;
        private final int interpolationWidth;
        private final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet visited = new LongOpenHashSet();
        private final LinkedHashMap<Long, Interpolation> interpolation = new LinkedHashMap<>(16, 0.75F, true);
        private @Nullable Interpolation lastInterpolation;
        private long lastCell;

        private CellSampler(NoiseBasedChunkGenerator generator) {
            this.generator = generator;
            this.settings = generator.generatorSettings().value();
            Structure.GenerationContext context = SectTerrainColumns.this.context;
            this.noiseSettings = this.settings.noiseSettings().clampToHeightAccessor(context.heightAccessor());
            this.terrain = new TerrainKey(context.randomState(), this.settings, context.heightAccessor().getMinY(), context.heightAccessor().getHeight());
            this.fluids = generator.globalFluidPicker.get();
            this.width = this.noiseSettings.getCellWidth();
            this.height = this.noiseSettings.getCellHeight();
            this.minCellY = Math.floorDiv(this.noiseSettings.minY(), this.height);
            this.cellCountY = Math.floorDiv(this.noiseSettings.height(), this.height);
            this.emptyY = SectTerrainColumns.this.context.heightAccessor().getMinY() - 1;
            this.interpolationWidth = 16 % this.width == 0 ? 16 : this.width;
        }

        private Heights heights(int x, int z) {
            int cellX = Math.floorDiv(x, this.width);
            int cellZ = Math.floorDiv(z, this.width);
            int offsetX = Math.floorMod(x, this.width);
            int offsetZ = Math.floorMod(z, this.width);
            int index = offsetZ * this.width + offsetX;
            long packed = ChunkPos.pack(cellX, cellZ);
            Cell cell = this.cells.get(packed);
            if (cell == null) {
                CellKey key = new CellKey(this.terrain, packed);
                Heights[] cached = SAMPLED_CELLS.getIfPresent(key);
                if (cached != null) {
                    this.cells.put(packed, new Cell(cached));
                    return cached[index];
                }

                // Sparse platform surveys often read just one column in a noise cell.
                Heights height = this.sample(packed, cellX * this.width, cellZ * this.width, offsetX, offsetZ, 1)[0];
                this.cells.put(packed, new Cell(index, height));
                return height;
            }
            if (cell.all != null) return cell.all[index];
            if (cell.firstIndex == index && cell.first != null) return cell.first;

            CellKey key = new CellKey(this.terrain, packed);
            Heights[] cached = SAMPLED_CELLS.getIfPresent(key);
            if (cached == null) {
                // Dense readers such as street grading share a fully sampled cell.
                Heights[] sampled = this.sample(packed, cellX * this.width, cellZ * this.width, 0, 0, this.width);
                Heights[] concurrent = SAMPLED_CELLS.asMap().putIfAbsent(key, sampled);
                cached = concurrent == null ? sampled : concurrent;
            }
            cell.all = cached;
            return cached[index];
        }

        private Heights[] sample(long packed, int firstX, int firstZ, int offsetX, int offsetZ, int sampleWidth) {
            int size = sampleWidth * sampleWidth;
            Heights[] result = new Heights[size];
            int[] surfaces = new int[size];
            Arrays.fill(surfaces, this.emptyY);
            if (this.cellCountY > 0) {
                if (this.lastInterpolation == null || this.lastCell != packed) {
                    this.lastInterpolation = this.interpolation(firstX, firstZ);
                    this.lastCell = packed;
                }
                Interpolation region = this.lastInterpolation;
                NoiseChunk noise = region.noise;
                region.selectX(Math.floorDiv(firstX - region.x, this.width));
                int localZ = Math.floorDiv(firstZ - region.z, this.width);
                int remaining = size;
                for (int cellY = this.cellCountY - 1; cellY >= 0 && remaining > 0; cellY--) {
                    noise.selectCellYZ(cellY, localZ);
                    for (int dy = this.height - 1; dy >= 0 && remaining > 0; dy--) {
                        int y = (this.minCellY + cellY) * this.height + dy;
                        noise.updateForY(y, (double) dy / this.height);
                        for (int dx = 0; dx < sampleWidth; dx++) {
                            int x = offsetX + dx;
                            noise.updateForX(firstX + x, (double) x / this.width);
                            for (int dz = 0; dz < sampleWidth; dz++) {
                                int index = dz * sampleWidth + dx;
                                if (result[index] != null) continue;
                                int z = offsetZ + dz;
                                noise.updateForZ(firstZ + z, (double) z / this.width);
                                BlockState state = noise.getInterpolatedState();
                                if (state == null) state = this.settings.defaultBlock();
                                if (surfaces[index] == this.emptyY && SURFACE.test(state)) surfaces[index] = y;
                                if (FLOOR.test(state)) {
                                    result[index] = new Heights(surfaces[index], y);
                                    remaining--;
                                }
                            }
                        }
                    }
                }
            }
            for (int i = 0; i < size; i++)
                if (result[i] == null)
                    result[i] = new Heights(surfaces[i], this.emptyY);
            return result;
        }

        private static final class Cell {
            private final int firstIndex;
            private final @Nullable Heights first;
            private Heights @Nullable [] all;

            private Cell(int firstIndex, @Nullable Heights first) {
                this.firstIndex = firstIndex;
                this.first = first;
            }

            private Cell(Heights @Nullable [] all) {
                this.firstIndex = -1;
                this.first = null;
                this.all = all;
            }
        }

        private Interpolation interpolation(int x, int z) {
            int regionX = Math.floorDiv(x, this.interpolationWidth);
            int regionZ = Math.floorDiv(z, this.interpolationWidth);
            long key = ChunkPos.pack(regionX, regionZ);
            Interpolation existing = this.interpolation.get(key);
            if (existing != null) return existing;
            if (this.interpolationWidth == this.width || this.visited.add(key)) return new Interpolation(x, z, 1);
            // Reuse the aquifer and neighboring noise slices where the survey samples multiple cells.
            Interpolation region = new Interpolation(regionX * this.interpolationWidth, regionZ * this.interpolationWidth, this.interpolationWidth / this.width);
            this.interpolation.put(key, region);
            if (this.interpolation.size() > NOISE_CHUNK_CACHE_SIZE) this.interpolation.pollFirstEntry();
            return region;
        }

        private final class Interpolation {
            private final int x;
            private final int z;
            private final NoiseChunk noise;
            private int cellX = -1;

            private Interpolation(int x, int z, int cellsAcross) {
                this.x = x;
                this.z = z;
                Structure.GenerationContext context = SectTerrainColumns.this.context;
                this.noise = CellSampler.this.generator instanceof CultivationRealmChunkGenerator realm
                        ? realm.terrainSampler(cellsAcross, context.randomState(), x, z, CellSampler.this.noiseSettings, Beardifier.EMPTY, Blender.empty())
                        : new NoiseChunk(cellsAcross, context.randomState(), x, z, CellSampler.this.noiseSettings, Beardifier.EMPTY,
                        CellSampler.this.settings, CellSampler.this.fluids, Blender.empty());
            }

            private void selectX(int nextX) {
                if (this.cellX == -1 || nextX < this.cellX) {
                    if (this.cellX != -1) this.noise.stopInterpolation();
                    this.noise.initializeForFirstCellX();
                    this.noise.advanceCellX(0);
                    this.cellX = 0;
                }
                while (this.cellX < nextX) {
                    this.noise.swapSlices();
                    this.noise.advanceCellX(++this.cellX);
                }
            }
        }
    }
}
