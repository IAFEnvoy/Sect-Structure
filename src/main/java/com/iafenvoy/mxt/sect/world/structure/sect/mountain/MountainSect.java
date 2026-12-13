package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.world.structure.sect.data.SectPeak;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class MountainSect {
    //FIXME::More peaks
    public static final int SECTOR_CHUNKS = 12, MAX_PEAKS = 10;
    static final int MAX_ROAD_FILL = 3;

    private MountainSect() {
    }

    public static List<Identifier> allSchools(Registry<SectPeak> definitions) {
        return definitions.listElements().map(holder -> holder.key().identifier()).toList();
    }

    public static List<Identifier> drawSchools(int maxPeaks, List<Identifier> pool, Registry<SectPeak> definitions, @Nullable Name sectName, RandomSource random) {
        pool = List.copyOf(new LinkedHashSet<>(pool));
        if (pool.isEmpty()) pool = allSchools(definitions);
        if (pool.isEmpty()) return List.of();
        int count = Math.max(1, maxPeaks - 1 + random.nextInt(2));
        List<Identifier> result = new ArrayList<>(count), remaining = new LinkedList<>();
        while (result.size() < count) {
            if (remaining.isEmpty()) remaining.addAll(pool);
            int total = 0;
            for (Identifier peak : remaining) total += peakWeight(peak, definitions, sectName);
            int roll = random.nextInt(Math.max(1, total));
            for (int i = 0; i < remaining.size(); i++) {
                roll -= peakWeight(remaining.get(i), definitions, sectName);
                if (roll < 0) {
                    result.add(remaining.remove(i));
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    private static int peakWeight(Identifier peak, Registry<SectPeak> definitions, @Nullable Name sectName) {
        return definitions.get(SectPeak.key(peak)).map(holder -> holder.value().effectiveWeight(sectName)).orElse(1);
    }

    private record Sector(BlockPos locator, List<StructurePiece> pieces) {
        Structure.GenerationStub stub() {
            return new Structure.GenerationStub(this.locator, builder -> this.pieces.forEach(builder::addPiece));
        }
    }

    public static final class Plan {
        private final Map<ChunkPos, Sector> sectors;
        private final List<BoundingBox> reservations;

        private Plan(Map<ChunkPos, Sector> sectors, List<BoundingBox> reservations) {
            this.sectors = Collections.unmodifiableMap(sectors);
            this.reservations = List.copyOf(reservations);
        }

        public List<ChunkPos> districts(ChunkPos root) {
            return this.sectors.keySet().stream().filter(chunk -> !chunk.equals(root)).toList();
        }

        private boolean within(BlockPos origin, int reach) {
            return this.reservations.stream().allMatch(box -> box.minX() >= origin.getX() - reach && box.maxX() <= origin.getX() + reach && box.minZ() >= origin.getZ() - reach && box.maxZ() <= origin.getZ() + reach);
        }

        public List<BoundingBox> reservations() {
            return this.reservations;
        }

        public Optional<Structure.GenerationStub> start(ChunkPos chunk) {
            return Optional.ofNullable(this.sectors.get(chunk)).map(Sector::stub);
        }
    }
}
