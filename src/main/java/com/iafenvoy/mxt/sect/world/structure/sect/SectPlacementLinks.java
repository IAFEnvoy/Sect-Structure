package com.iafenvoy.mxt.sect.world.structure.sect;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class SectPlacementLinks {
    private static final Cache<RegistryAccess, SectPlacementLinks> CACHE = CacheBuilder.newBuilder().weakKeys().build();
    private static final Cache<RegistryAccess, SectPlacementLinks> CULTIVATION_CACHE = CacheBuilder.newBuilder().weakKeys().build();
    private static final Cache<ChunkGeneratorStructureState, SectPlacementLinks> GENERATOR_CACHE = CacheBuilder.newBuilder().weakKeys().build();
    private final Map<Structure, Link> structures = new IdentityHashMap<>();
    private final Map<SectPlacement, Link> placements = new IdentityHashMap<>();
    private final Map<ResourceKey<Structure>, Link> primaries = new HashMap<>();
    private final List<Link> links;
    final SectDomainSects domainSects;

    static SectPlacementLinks get(Structure.GenerationContext context) {
        return get(context.registryAccess(), context.randomState());
    }

    static SectPlacementLinks get(RegistryAccess registries, RandomState random) {
        boolean cultivation = random.sampler().continentalness() instanceof CultivationRealmTerrain;
        Cache<RegistryAccess, SectPlacementLinks> cache = cultivation ? CULTIVATION_CACHE : CACHE;
        return cache.asMap().computeIfAbsent(registries, access ->
                new SectPlacementLinks(access.lookupOrThrow(Registries.STRUCTURE_SET).listElements(), cultivation));
    }

    static SectPlacementLinks get(ChunkGeneratorStructureState state) {
        return GENERATOR_CACHE.asMap().computeIfAbsent(state, generator -> new SectPlacementLinks(generator.possibleStructureSets().stream(),
                generator.randomState().sampler().continentalness() instanceof CultivationRealmTerrain));
    }

    private SectPlacementLinks(Stream<? extends Holder<StructureSet>> sets, boolean cultivation) {
        List<Endpoint> cores = new ArrayList<>();
        Map<ResourceKey<Structure>, Endpoint> districts = new HashMap<>();
        for (StructureSet set : sets.map(Holder::value).toList()) {
            if (!(set.placement() instanceof SectPlacement placement)) continue;
            for (StructureSet.StructureSelectionEntry entry : set.structures()) {
                if (!(entry.structure().value() instanceof LargeSectStructure structure) || structure.isPrimary() == placement.isDistrict())
                    continue;
                entry.structure().unwrapKey().ifPresent(key -> {
                    Endpoint endpoint = new Endpoint(key, structure, placement);
                    if (placement.isDistrict()) districts.putIfAbsent(key, endpoint);
                    else cores.add(endpoint);
                });
            }
        }

        List<Link> resolved = new ArrayList<>();
        for (Endpoint core : cores) {
            Endpoint district = districts.get(core.placement().distinctStructure());
            if (district == null) continue;
            if (this.structures.containsKey(core.structure()) || this.structures.containsKey(district.structure()) || this.placements.containsKey(core.placement()) || this.placements.containsKey(district.placement()))
                continue;
            boolean mountain = core.structure() instanceof MountainSectStructure;
            if (mountain && !cultivation) continue;
            if (mountain != (district.structure() instanceof MountainSectStructure)) continue;
            Link link = new Link(core.key(), core.structure(), core.placement(), district.placement(),
                    cultivation ? core.placement().cultivationGrid : core.placement());
            this.structures.put(core.structure(), link);
            this.structures.put(district.structure(), link);
            this.placements.put(core.placement(), link);
            this.placements.put(district.placement(), link);
            this.primaries.put(core.key(), link);
            resolved.add(link);
        }
        this.links = List.copyOf(resolved);
        this.domainSects = new SectDomainSects(this.links);
    }

    @Nullable Link forStructure(Structure structure) {
        return this.structures.get(structure);
    }

    @Nullable Link forPlacement(SectPlacement placement) {
        return this.placements.get(placement);
    }

    Optional<Link> forPrimary(ResourceKey<Structure> key) {
        return Optional.ofNullable(this.primaries.get(key));
    }

    List<Link> all() {
        return this.links;
    }

    record Link(ResourceKey<Structure> primaryKey, LargeSectStructure primary, SectPlacement core,
                SectPlacement district, RandomSpreadStructurePlacement grid,
                int gridStride) {
        Link(ResourceKey<Structure> primaryKey, LargeSectStructure primary, SectPlacement core, SectPlacement district,
             RandomSpreadStructurePlacement grid) {
            this(primaryKey, primary, core, district, grid, gridStride(grid,
                    primary instanceof MountainSectStructure mountain ? mountain.reach() : reach(district)));
        }

        private static int reach(SectPlacement district) {
            return district.districtReachBlocks() + SectTerrain.LOCAL_RADIUS;
        }

        boolean mountain() {
            return this.primary instanceof MountainSectStructure;
        }

        int reach() {
            if (this.primary instanceof MountainSectStructure structure) return structure.campusReach();
            return reach(this.district);
        }

        private static int gridStride(RandomSpreadStructurePlacement core, int reach) {
            // Even the closest pair of jittered roots must leave room for both campuses.
            int minimumGap = 2 * (reach + 5) + 1;
            int jitter = SectionPos.sectionToBlockCoord(core.spacing() - core.separation() - 1);
            return Math.ceilDiv(minimumGap + jitter, SectionPos.sectionToBlockCoord(core.spacing()));
        }

        boolean takesPriorityOver(Link other) {
            int comparison = Integer.compare(this.core.priority(), other.core.priority());
            return comparison > 0 || comparison == 0 && this.primaryKey.identifier().compareTo(other.primaryKey.identifier()) < 0;
        }

        int activeSpacing() {
            return this.grid.spacing() * this.gridStride;
        }

        ChunkPos rootInActiveCell(long seed, int x, int z) {
            int spacing = this.activeSpacing();
            return this.grid.getPotentialStructureChunk(seed, Math.floorDiv(x, spacing) * spacing, Math.floorDiv(z, spacing) * spacing);
        }

        boolean isCandidateRoot(long seed, ChunkPos root) {
            int spacing = this.grid.spacing();
            return Math.floorDiv(root.x(), spacing) % this.gridStride == 0 && Math.floorDiv(root.z(), spacing) % this.gridStride == 0
                    && this.grid.getPotentialStructureChunk(seed, root.x(), root.z()).equals(root);
        }

        List<ChunkPos> candidateRoots(long seed, ChunkPos position, boolean district) {
            if (!district) return this.isCandidateRoot(seed, position) ? List.of(position) : List.of();
            int reach = SectionPos.blockToSectionCoord(this.mountain() ? this.reach() : this.district.districtReachBlocks());
            return this.rootsIn(seed, position.x() - reach, position.z() - reach, position.x() + reach, position.z() + reach,
                    root -> {
                        int dx = Math.abs(root.x() - position.x()), dz = Math.abs(root.z() - position.z());
                        return this.mountain() ? (dx != 0 || dz != 0) && dx <= reach && dz <= reach
                                && dx % MountainSect.SECTOR_CHUNKS == 0 && dz % MountainSect.SECTOR_CHUNKS == 0
                                : this.district.canReach(dx, dz);
                    });
        }

        List<ChunkPos> rootsNear(long seed, BoundingBox footprint) {
            return this.rootsNear(seed, footprint, this.reach());
        }

        private List<ChunkPos> rootsNear(long seed, BoundingBox footprint, int reach) {
            return this.rootsIn(seed, SectionPos.blockToSectionCoord(footprint.minX() - reach),
                    SectionPos.blockToSectionCoord(footprint.minZ() - reach), SectionPos.blockToSectionCoord(footprint.maxX() + reach),
                    SectionPos.blockToSectionCoord(footprint.maxZ() + reach), root -> {
                        int x = root.getMiddleBlockX();
                        int z = root.getMiddleBlockZ();
                        return footprint.intersects(x - reach, z - reach, x + reach, z + reach);
                    });
        }

        List<ChunkPos> rootsIn(long seed, int minX, int minZ, int maxX, int maxZ, Predicate<ChunkPos> filter) {
            int spacing = this.grid.spacing();
            int step = this.activeSpacing();
            int firstX = Math.ceilDiv(Math.floorDiv(minX, spacing), this.gridStride) * step;
            int firstZ = Math.ceilDiv(Math.floorDiv(minZ, spacing), this.gridStride) * step;
            if (firstX > maxX || firstZ > maxZ) return List.of();
            List<ChunkPos> roots = new ArrayList<>(1);
            for (int x = firstX; x <= maxX; x += step)
                for (int z = firstZ; z <= maxZ; z += step) {
                    ChunkPos root = this.grid.getPotentialStructureChunk(seed, x, z);
                    if (filter.test(root)) roots.add(root);
                }
            return roots;
        }
    }

    private record Endpoint(ResourceKey<Structure> key, LargeSectStructure structure, SectPlacement placement) {
    }
}
