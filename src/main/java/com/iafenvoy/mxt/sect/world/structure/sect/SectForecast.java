package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

/**
 * Enumerates placement cells and estimates land suitability without assembling pieces or reading chunks.
 */
public final class SectForecast {
    // The default placements fit at maximum continent size. Bound work for unusually dense data packs.
    private static final int MAX_CELLS_PER_AXIS = 400;

    private record Entry(Tier tier, Structure structure, CultivationSiting siting) {
    }

    private record Grid(RandomSpreadStructurePlacement placement, RandomSpreadStructurePlacement jitter,
                        int spacing, Entry entry) {
    }

    public record Candidate(Tier tier, ChunkPos root, BlockPos position) {
    }

    private final ChunkGeneratorStructureState state;
    private final CultivationRealmBiomeSource biomes;
    private final List<Grid> grids;
    private final SectDomainSects domainSects;

    public static Predicate<BoundingBox> districtClearance(RegistryAccess registries, ChunkGeneratorStructureState state,
                                                           CultivationRealmBiomeSource biomes, CultivationRealmPlan geography) {
        SectPlacementLinks links = SectPlacementLinks.get(registries, state.randomState());
        long seed = state.getLevelSeed();
        return reserved -> {
            for (SectPlacementLinks.Link link : links.all()) {
                for (ChunkPos root : link.rootsNear(seed, reserved)) {
                    Tier tier = SectDomainSects.tier(link.primaryKey().identifier());
                    if (tier == null) {
                        if (link.primary().siting().allows(seed, root, geography)) return false;
                    } else {
                        Candidate selected = links.domainSects.at(seed, geography, biomes, root);
                        if (selected != null && selected.tier() == tier) return false;
                    }
                }
            }
            return true;
        };
    }

    public SectForecast(RegistryAccess registries, ChunkGeneratorStructureState state, CultivationRealmBiomeSource biomes) {
        this.state = state;
        this.biomes = biomes;
        this.domainSects = SectPlacementLinks.get(registries, state.randomState()).domainSects;
        HashMap<Identifier, Tier> tiers = new HashMap<>();
        for (Tier tier : Tier.values()) tiers.put(tier.structure(), tier);
        ArrayList<Grid> grids = new ArrayList<>();
        for (Holder<StructureSet> holder : state.possibleStructureSets()) {
            StructureSet set = holder.value();
            if (set.structures().size() != 1) continue;
            if (!(set.placement() instanceof RandomSpreadStructurePlacement placement)) continue;
            RandomSpreadStructurePlacement jitter = placement;
            int spacing = placement.spacing();
            if (placement instanceof SectPlacement sect) {
                if (sect.isDistrict()) continue;
                SectPlacementLinks.Link link = SectPlacementLinks.get(state).forPlacement(sect);
                if (link == null) continue;
                jitter = link.grid();
                spacing = link.activeSpacing();
            }
            Holder<Structure> holderStructure = set.structures().getFirst().structure();
            ResourceKey<Structure> key = holderStructure.unwrapKey().orElse(null);
            if (key == null) continue;
            Tier tier = tiers.get(key.identifier());
            if (tier == null) continue;
            Structure structure = holderStructure.value();
            CultivationSiting siting = switch (structure) {
                case SectJigsawStructure jigsaw -> jigsaw.siting();
                case LargeSectStructure large when large.isPrimary() -> large.siting();
                default -> null;
            };
            if (siting != null) grids.add(new Grid(placement, jitter, spacing, new Entry(tier, structure, siting)));
        }
        this.grids = List.copyOf(grids);
    }

    /**
     * Used only for recording loaded roots. A failed estimate still gets a chance to appear when observed.
     */
    public boolean mayStartAt(ChunkPos root) {
        return this.grids.stream().anyMatch(grid -> grid.placement.isStructureChunk(this.state, root.x(), root.z()));
    }

    List<Candidate> at(ChunkPos root, CultivationRealmPlan plan) {
        ArrayList<Candidate> entries = new ArrayList<>(2);
        for (Grid grid : this.grids) {
            if (!grid.placement.isStructureChunk(this.state, root.x(), root.z())) continue;
            Tier tier = grid.entry.tier;
            Candidate candidate = tier == Tier.LARGE || tier == Tier.ENORMOUS
                    ? this.domainSects.at(this.state.getLevelSeed(), plan, this.biomes, root)
                    : this.estimate(plan, root, grid.entry);
            if (candidate != null && candidate.tier == tier && !entries.contains(candidate)) entries.add(candidate);
        }
        return entries;
    }

    public List<Candidate> survey(CultivationRealmPlan plan, CultivationRealmPlan.Site site) {
        int minX = SectionPos.blockToSectionCoord((int) site.centerX() - site.reach());
        int minZ = SectionPos.blockToSectionCoord((int) site.centerZ() - site.reach());
        int maxX = SectionPos.blockToSectionCoord((int) site.centerX() + site.reach());
        int maxZ = SectionPos.blockToSectionCoord((int) site.centerZ() + site.reach());
        int margin = Level.MAX_LEVEL_SIZE - 16;
        long seed = this.state.getLevelSeed();
        ArrayList<Candidate> result = new ArrayList<>(this.domainSects.select(seed, plan, this.biomes, site).values());
        EnumMap<Tier, Set<ChunkPos>> seen = new EnumMap<>(Tier.class);
        for (Grid grid : this.grids) {
            if (grid.entry.tier == Tier.LARGE || grid.entry.tier == Tier.ENORMOUS) continue;
            int step = grid.spacing;
            int startX = Math.floorDiv(minX, step) * step, startZ = Math.floorDiv(minZ, step) * step;
            int stride = step * Math.max(1, Math.ceilDiv(Math.max(maxX - startX, maxZ - startZ) / step + 1,
                    MAX_CELLS_PER_AXIS));
            for (int z = startZ; z <= maxZ; z += stride) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                for (int x = startX; x <= maxX; x += stride) {
                    ChunkPos root = grid.jitter.getPotentialStructureChunk(seed, x, z);
                    if (root.x() < minX || root.x() > maxX || root.z() < minZ || root.z() > maxZ) continue;
                    int bx = root.getMiddleBlockX(), bz = root.getMiddleBlockZ();
                    long dx = bx - site.centerX(), dz = bz - site.centerZ();
                    if (Math.abs(bx) >= margin || Math.abs(bz) >= margin
                            || dx * dx + dz * dz > (long) site.reach() * site.reach()) continue;
                    if (!grid.placement.isStructureChunk(this.state, root.x(), root.z())) continue;
                    Candidate candidate = this.estimate(plan, root, grid.entry);
                    if (candidate != null && seen.computeIfAbsent(candidate.tier, ignored -> new HashSet<>()).add(root))
                        result.add(candidate);
                }
            }
        }
        result.sort(Comparator.comparing(Candidate::tier).thenComparingInt(c -> c.root.x()).thenComparingInt(c -> c.root.z()));
        return List.copyOf(result);
    }

    private @Nullable Candidate estimate(CultivationRealmPlan plan, ChunkPos root, Entry entry) {
        int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
        CultivationRealmPlan.Column surface = plan.sample(x, z);
        if (surface.domain() < 0 || surface.floor() < CultivationRealmPlan.SEA
                || !entry.structure.biomes().contains(this.biomes.biomeForZone(surface.zone()))
                || !entry.siting.allows(this.state.getLevelSeed(), root, plan) || !plausibleTerrain(plan, x, z, surface.floor()))
            return null;
        return new Candidate(entry.tier, root, new BlockPos(x, (int) Math.ceil(surface.floor()), z));
    }

    static boolean plausibleTerrain(CultivationRealmPlan plan, int x, int z, double height) {
        double low = height, high = height;
        // A forgiving four-corner check at the footprint of a plaza. The real fitter uses density and templates.
        for (int dz = -20; dz <= 20; dz += 40)
            for (int dx = -20; dx <= 20; dx += 40) {
                CultivationRealmPlan.Column column = plan.sample(x + dx, z + dz);
                double floor = column.floor();
                if (floor < CultivationRealmPlan.SEA - 4
                        || column.inlandLake() && floor < CultivationRealmPlan.INLAND_LAKE_LEVEL - 1) return false;
                low = Math.min(low, floor);
                high = Math.max(high, floor);
            }
        return high - low <= SectTerraces.DISTRICT_MAX_CUT + SectTerraces.DISTRICT_MAX_FILL + 8;
    }
}
