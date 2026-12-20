package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;

/**
 * Planned construction ranges are inclusive; only explicitly marked surface runs may fit to local terrain.
 */
public final class MountainWorks {
    static final int FIT_DEPTH = 8;

    static long volume(Collection<Run> runs) {
        return runs.stream().mapToLong(Run::volume).sum();
    }

    static BoundingBox bounds(Collection<Run> runs) {
        BoundingBox box = null;
        for (Run r : runs) {
            int low = r.low - r.material.foundationDepth();
            int high = r.material == Material.FIT_CUT ? r.high + FIT_DEPTH : r.high;
            BoundingBox column = new BoundingBox(r.x, low, r.z, r.x, high, r.z);
            if (box == null) box = column;
            else box.encapsulate(column);
        }
        return Objects.requireNonNull(box, "Empty mountain works");
    }

    private MountainWorks() {
    }

    public enum Material {
        AIR(Blocks.AIR), EARTH(Blocks.STONE), TERRACE(Blocks.ANDESITE), PAVING(Blocks.STONE_BRICKS),
        PATH(Blocks.COBBLESTONE), DECK(Blocks.SPRUCE_PLANKS), PIER(Blocks.STRIPPED_SPRUCE_LOG),
        RAIL(Blocks.SPRUCE_FENCE), LINING(Blocks.DEEPSLATE_BRICKS),
        // Preserve the v1 ordinals, including the old fixed stone stair states.
        STAIRS_NORTH(Direction.NORTH), STAIRS_SOUTH(Direction.SOUTH), STAIRS_WEST(Direction.WEST), STAIRS_EAST(Direction.EAST),
        INFILL(Blocks.STONE_BRICKS), LANDSCAPE(Blocks.SPRUCE_LOG), COURTYARD(Blocks.STONE_BRICKS), COURTYARD_RAIL(Blocks.SPRUCE_FENCE),
        RETAINING_JOINT(Blocks.STONE_BRICKS), RETAINING_FACING(Blocks.STONE_BRICKS), COURTYARD_CAP(Blocks.STONE_BRICKS),
        FIT_FOUNDATION(Blocks.STONE), FIT_CUT(Blocks.AIR), ROAD_FOOTING(Blocks.STONE), PLINTH(Blocks.STONE_BRICKS),
        LAMP_BASE(Blocks.STONE_BRICKS), LIGHT(Blocks.OCHRE_FROGLIGHT), WALKWAY(Blocks.SPRUCE_PLANKS), PLAZA(Blocks.POLISHED_ANDESITE);

        private final BlockState state;

        Material(Block block) {
            this.state = block.defaultBlockState();
        }

        Material(Direction direction) {
            this.state = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, direction);
        }

        public BlockState state() {
            return this.state;
        }

        int foundationDepth() {
            return this == ROAD_FOOTING ? 20 : this == FIT_FOUNDATION ? FIT_DEPTH : 0;
        }
    }

    public record Run(int x, int z, int low, int high, Material material, BlockState state) {
        public Run(int x, int z, int low, int high, Material material) {
            this(x, z, low, high, material, material.state());
        }

        public Run {
            if (low > high) throw new IllegalArgumentException("Reversed mountain construction range");
        }

        public int volume() {
            return this.high - this.low + 1;
        }

        Run embedded() {
            return new Run(this.x, this.z, this.low - 1, this.high - 1, this.material, this.state);
        }

        public boolean contains(BlockPos p) {
            return p.getX() == this.x && p.getZ() == this.z && p.getY() >= this.low && p.getY() <= this.high;
        }
    }

    static final class Batch {
        // Breakpoints hold the surface that starts there; null marks empty space.
        // Keep the envelope as spans, rather than planning individual block writes.
        private final Map<Long, NavigableMap<Integer, Surface>> columns = new LinkedHashMap<>();

        void set(int x, int z, int low, int high, Material material) {
            this.set(x, z, low, high, material, material.state());
        }

        void set(int x, int z, int low, int high, Material material, BlockState state) {
            if (low > high) return;
            NavigableMap<Integer, Surface> column = this.columns.computeIfAbsent(ChunkPos.pack(x, z), ignored -> new TreeMap<>());
            Surface surface = new Surface(material, state);
            Map.Entry<Integer, Surface> before = column.lowerEntry(low);
            Map.Entry<Integer, Surface> after = column.floorEntry(high + 1);
            Surface outside = after == null ? null : after.getValue();
            column.subMap(low, true, high + 1, true).clear();
            if (before == null || !surface.equals(before.getValue())) column.put(low, surface);
            if (!surface.equals(outside)) column.put(high + 1, outside);
        }

        List<Run> runs() {
            List<Run> result = new LinkedList<>();
            this.columns.forEach((key, column) -> {
                ChunkPos pos = ChunkPos.unpack(key);
                int low = 0;
                Surface previous = null;
                for (Map.Entry<Integer, Surface> entry : column.entrySet()) {
                    int y = entry.getKey();
                    if (previous != null)
                        result.add(new Run(pos.x(), pos.z(), low, y - 1, previous.material, previous.state));
                    previous = entry.getValue();
                    low = y;
                }
            });
            return List.copyOf(result);
        }

        private record Surface(Material material, BlockState state) {
        }
    }
}
