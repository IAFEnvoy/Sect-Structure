package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BambooLeaves;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;
import java.util.function.Predicate;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.LANDSCAPE;

/**
 * Small groves around the building plots, sampled after hard occupancy is known.
 */
final class MountainCampusGroves {
    private static final int SPACING = 9, CANOPY = 2, CLEARANCE = 4;

    private MountainCampusGroves() {
    }

    static List<List<MountainWorks.Run>> plant(TerrainView view, List<MountainEarthworks.Site> sites, List<MountainWorks.Run> roads, long seed, Predicate<BlockPos> inDistrict) {
        List<MountainEarthworks.Building> homes = sites.stream().map(MountainEarthworks.Site::building).filter(Objects::nonNull).toList();
        if (homes.isEmpty()) return List.of();
        LongSet reserved = reserveOccupiedColumns(sites, roads, homes), candidates = new LongLinkedOpenHashSet();
        for (MountainEarthworks.Building home : homes) {
            BoundingBox b = home.bounds();
            int minX = Math.floorDiv(b.minX() - 20, SPACING), maxX = Math.floorDiv(b.maxX() + 20, SPACING);
            int minZ = Math.floorDiv(b.minZ() - 20, SPACING), maxZ = Math.floorDiv(b.maxZ() + 20, SPACING);
            for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) candidates.add(ChunkPos.pack(x, z));
        }
        LongList shuffled = new LongArrayList(candidates);
        Random random = new Random(seed ^ 0x75c52dcdb803b38dL);
        Collections.shuffle(shuffled, random);
        List<Species> deck = new LinkedList<>(List.of(Species.SPRUCE, Species.SPRUCE, Species.SPRUCE, Species.SPRUCE, Species.SPRUCE, Species.SPRUCE, Species.SPRUCE, Species.OAK, Species.OAK, Species.BAMBOO));
        List<List<MountainWorks.Run>> planted = new LinkedList<>();
        List<BlockPos> centers = new LinkedList<>();
        for (long key : shuffled) {
            if (planted.size() >= Math.min(120, homes.size() * 2)) break;
            ChunkPos c = ChunkPos.unpack(key);
            int x = c.x() * SPACING + 3 + random.nextInt(4), z = c.z() * SPACING + 3 + random.nextInt(4);
            if (!view.contains(x - CLEARANCE, z - CLEARANCE) || !view.contains(x + CLEARANCE, z + CLEARANCE)) continue;
            int y = view.sample(x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (!inDistrict.test(pos) || y + 10 > view.maxY() || centers.stream().anyMatch(p -> MountainPeaks.planarDistance(p, pos) < 8) || !clearing(view, pos, reserved))
                continue;
            if (planted.size() % 10 == 0) Collections.shuffle(deck, random);
            planted.add(shape(pos.above(), deck.get(planted.size() % 10), random));
            centers.add(pos);
        }
        return List.copyOf(planted);
    }

    private static LongSet reserveOccupiedColumns(List<MountainEarthworks.Site> sites, List<MountainWorks.Run> roads, List<MountainEarthworks.Building> homes) {
        LongSet reserved = new LongOpenHashSet();
        for (MountainWorks.Run run : roads) reserved.add(ChunkPos.pack(run.x(), run.z()));
        for (MountainEarthworks.Site site : sites)
            for (MountainWorks.Run run : site.runs()) reserved.add(ChunkPos.pack(run.x(), run.z()));
        for (MountainEarthworks.Building home : homes) {
            BoundingBox box = home.bounds();
            for (int z = box.minZ(); z <= box.maxZ(); z++)
                for (int x = box.minX(); x <= box.maxX(); x++) reserved.add(ChunkPos.pack(x, z));
        }
        return reserved;
    }

    private static boolean clearing(TerrainView terrain, BlockPos center, Set<Long> reserved) {
        for (int dz = -CLEARANCE; dz <= CLEARANCE; dz++)
            for (int dx = -CLEARANCE; dx <= CLEARANCE; dx++) {
                int x = center.getX() + dx, z = center.getZ() + dz;
                if (reserved.contains(ChunkPos.pack(x, z))) return false;
                if (Math.abs(dx) > CANOPY || Math.abs(dz) > CANOPY) continue;
                int y = terrain.sample(x, z);
                if (Math.abs(y - center.getY()) > 2 || terrain.fluid(x, z) > y) return false;
            }
        return true;
    }

    private static List<MountainWorks.Run> shape(BlockPos base, Species kind, Random random) {
        MountainWorks.Batch batch = new MountainWorks.Batch();
        int x = base.getX(), y = base.getY(), z = base.getZ();
        switch (kind) {
            case BAMBOO -> {
                int h = 4 + random.nextInt(4);
                BlockState cane = Blocks.BAMBOO.defaultBlockState();
                batch.set(x, z, y, y + h - 3, LANDSCAPE, cane);
                batch.set(x, z, y + h - 2, y + h - 2, LANDSCAPE, cane.setValue(BlockStateProperties.BAMBOO_LEAVES, BambooLeaves.SMALL));
                batch.set(x, z, y + h - 1, y + h - 1, LANDSCAPE, cane.setValue(BlockStateProperties.BAMBOO_LEAVES, BambooLeaves.LARGE).setValue(BlockStateProperties.STAGE, 1));
            }
            case SPRUCE -> {
                int h = 6 + random.nextInt(3);
                BlockState leaves = permanent(Blocks.SPRUCE_LEAVES.defaultBlockState());
                batch.set(x, z, y, y + h - 1, LANDSCAPE, Blocks.SPRUCE_LOG.defaultBlockState());
                for (int ly = h - 4; ly <= h + 1; ly++) {
                    int r = ly == h + 1 ? 0 : ly == h || (h - ly) % 2 == 1 ? 1 : 2;
                    crown(batch, base.above(ly), r, true, ly < h, leaves);
                }
            }
            case OAK -> {
                int h = 4 + random.nextInt(2);
                BlockState leaves = permanent(Blocks.OAK_LEAVES.defaultBlockState());
                batch.set(x, z, y, y + h - 1, LANDSCAPE, Blocks.OAK_LOG.defaultBlockState());
                for (int ly = h - 2; ly <= h + 1; ly++)
                    crown(batch, base.above(ly), ly >= h ? 1 : 2, ly != h, ly < h, leaves);
            }
        }
        return batch.runs();
    }

    private static BlockState permanent(BlockState leaves) {
        return leaves.setValue(BlockStateProperties.PERSISTENT, true);
    }

    private static void crown(MountainWorks.Batch batch, BlockPos center, int radius, boolean round, boolean trunk, BlockState leaves) {
        for (int dz = -radius; dz <= radius; dz++)
            for (int dx = -radius; dx <= radius; dx++) {
                if (trunk && dx == 0 && dz == 0 || round && radius > 0 && Math.abs(dx) == radius && Math.abs(dz) == radius)
                    continue;
                batch.set(center.getX() + dx, center.getZ() + dz, center.getY(), center.getY(), LANDSCAPE, leaves);
            }
    }

    private enum Species {SPRUCE, OAK, BAMBOO}
}
