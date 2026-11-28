package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.mixin.NoiseBasedChunkGeneratorAccessor;
import com.iafenvoy.mxt.sect.mixin.NoiseChunkAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

final class SectTerrainColumns implements SectTerrain.Ground {
    private static final Predicate<BlockState> SURFACE = Heightmap.Types.WORLD_SURFACE_WG.isOpaque();
    private static final Predicate<BlockState> FLOOR = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();
    private final Structure.GenerationContext context;
    private final @Nullable CellSampler sampler;
    private final Long2ObjectOpenHashMap<Heights> columns = new Long2ObjectOpenHashMap<>();

    SectTerrainColumns(Structure.GenerationContext context) {
        this.context = context;
        ChunkGenerator generator = context.chunkGenerator();
        this.sampler = generator.getClass() == NoiseBasedChunkGenerator.class
                ? new CellSampler((NoiseBasedChunkGenerator) generator) : null;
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

    private Heights heights(int x, int z) {
        if (this.sampler != null) {
            return this.sampler.heights(x, z);
        }
        return this.columns.computeIfAbsent(ChunkPos.pack(x, z), ignored -> {
            ChunkGenerator generator = this.context.chunkGenerator();
            return new Heights(generator.getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
                    this.context.heightAccessor(), this.context.randomState()),
                    generator.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                            this.context.heightAccessor(), this.context.randomState()));
        });
    }

    private record Heights(int surface, int floor) {
    }

    private final class CellSampler {
        private static final int NOISE_CHUNK_CACHE_SIZE = 12;
        private final NoiseGeneratorSettings settings;
        private final NoiseSettings noiseSettings;
        private final Aquifer.FluidPicker fluids;
        private final int width;
        private final int height;
        private final int minCellY;
        private final int cellCountY;
        private final int emptyY;
        private final int interpolationWidth;
        private final Long2ObjectOpenHashMap<Heights[]> cells = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet visited = new LongOpenHashSet();
        private final LinkedHashMap<Long, Interpolation> interpolation = new LinkedHashMap<>(16, 0.75F, true);

        private CellSampler(NoiseBasedChunkGenerator generator) {
            this.settings = generator.generatorSettings().value();
            this.noiseSettings = this.settings.noiseSettings().clampToHeightAccessor(SectTerrainColumns.this.context.heightAccessor());
            this.fluids = ((NoiseBasedChunkGeneratorAccessor) generator).sect$globalFluidPicker().get();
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
            Heights[] cell = this.cells.computeIfAbsent(ChunkPos.pack(cellX, cellZ), ignored -> this.sample(cellX * this.width, cellZ * this.width));
            return cell[Math.floorMod(z, this.width) * this.width + Math.floorMod(x, this.width)];
        }

        private Heights[] sample(int firstX, int firstZ) {
            int size = this.width * this.width;
            Heights[] result = new Heights[size];
            int[] surfaces = new int[size];
            Arrays.fill(surfaces, this.emptyY);
            if (this.cellCountY > 0) {
                Interpolation region = this.interpolation(firstX, firstZ);
                NoiseChunk noise = region.noise;
                NoiseChunkAccessor sampler = (NoiseChunkAccessor) noise;
                region.selectX(Math.floorDiv(firstX - region.x, this.width));
                int localZ = Math.floorDiv(firstZ - region.z, this.width);
                int remaining = size;
                for (int cellY = this.cellCountY - 1; cellY >= 0 && remaining > 0; cellY--) {
                    noise.selectCellYZ(cellY, localZ);
                    for (int dy = this.height - 1; dy >= 0 && remaining > 0; dy--) {
                        int y = (this.minCellY + cellY) * this.height + dy;
                        noise.updateForY(y, (double) dy / this.height);
                        for (int dx = 0; dx < this.width; dx++) {
                            noise.updateForX(firstX + dx, (double) dx / this.width);
                            for (int dz = 0; dz < this.width; dz++) {
                                int index = dz * this.width + dx;
                                if (result[index] != null) {
                                    continue;
                                }
                                noise.updateForZ(firstZ + dz, (double) dz / this.width);
                                BlockState state = sampler.sect$getInterpolatedState();
                                if (state == null) {
                                    state = this.settings.defaultBlock();
                                }
                                if (surfaces[index] == this.emptyY && SURFACE.test(state)) {
                                    surfaces[index] = y;
                                }
                                if (FLOOR.test(state)) {
                                    result[index] = new Heights(surfaces[index], y);
                                    remaining--;
                                }
                            }
                        }
                    }
                }
            }
            for (int i = 0; i < size; i++) {
                if (result[i] == null) {
                    result[i] = new Heights(surfaces[i], this.emptyY);
                }
            }
            return result;
        }

        private Interpolation interpolation(int x, int z) {
            int regionX = Math.floorDiv(x, this.interpolationWidth);
            int regionZ = Math.floorDiv(z, this.interpolationWidth);
            long key = ChunkPos.pack(regionX, regionZ);
            Interpolation existing = this.interpolation.get(key);
            if (existing != null) {
                return existing;
            }
            if (this.interpolationWidth == this.width || this.visited.add(key)) {
                return new Interpolation(x, z, 1);
            }
            // Reuse the aquifer and neighboring noise slices where the survey samples multiple cells.
            Interpolation region = new Interpolation(regionX * this.interpolationWidth, regionZ * this.interpolationWidth, this.interpolationWidth / this.width);
            this.interpolation.put(key, region);
            if (this.interpolation.size() > NOISE_CHUNK_CACHE_SIZE) {
                this.interpolation.pollFirstEntry();
            }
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
                this.noise = new NoiseChunk(cellsAcross, SectTerrainColumns.this.context.randomState(), x, z, CellSampler.this.noiseSettings,
                        Beardifier.EMPTY, CellSampler.this.settings, CellSampler.this.fluids, Blender.empty());
            }

            private void selectX(int nextX) {
                if (this.cellX == -1 || nextX < this.cellX) {
                    if (this.cellX != -1) {
                        this.noise.stopInterpolation();
                    }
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
