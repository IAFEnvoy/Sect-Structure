package com.iafenvoy.mxt.sect.worldgen.structure;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.worldgen.terrain.SectTerrain;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class SectPlacementLinks {
    private static final Cache<RegistryAccess, SectPlacementLinks> CACHE = CacheBuilder.newBuilder().weakKeys().build();
    private static final Cache<ChunkGeneratorStructureState, SectPlacementLinks> GENERATOR_CACHE = CacheBuilder.newBuilder().weakKeys().build();

    private final Map<Structure, Link> structures = new IdentityHashMap<>();
    private final Map<SectPlacement, Link> placements = new IdentityHashMap<>();
    private final Map<ResourceKey<Structure>, Link> primaries = new HashMap<>();
    private final List<Link> links;

    static SectPlacementLinks get(RegistryAccess registries) {
        return CACHE.asMap().computeIfAbsent(registries,
                access -> new SectPlacementLinks(access.lookupOrThrow(Registries.STRUCTURE_SET).listElements()));
    }

    static SectPlacementLinks get(ChunkGeneratorStructureState state) {
        return GENERATOR_CACHE.asMap().computeIfAbsent(state, generator -> new SectPlacementLinks(generator.possibleStructureSets().stream()));
    }

    private SectPlacementLinks(Stream<? extends Holder<StructureSet>> sets) {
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
            if (this.structures.containsKey(core.structure()) || this.structures.containsKey(district.structure())
                    || this.placements.containsKey(core.placement()) || this.placements.containsKey(district.placement()))
                continue;
            Link link = new Link(core.key(), core.structure(), core.placement(), district.placement());
            this.structures.put(core.structure(), link);
            this.structures.put(district.structure(), link);
            this.placements.put(core.placement(), link);
            this.placements.put(district.placement(), link);
            this.primaries.put(core.key(), link);
            resolved.add(link);
        }
        this.links = List.copyOf(resolved);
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
                SectPlacement district, int gridStride) {
        Link(ResourceKey<Structure> primaryKey, LargeSectStructure primary, SectPlacement core, SectPlacement district) {
            this(primaryKey, primary, core, district, gridStride(core, district));
        }

        private static int gridStride(SectPlacement core, SectPlacement district) {
            // Even the closest pair of jittered roots must leave room for both campuses.
            int minimumGap = 2 * (district.districtReachBlocks() + SectTerrain.LOCAL_RADIUS + 5) + 1;
            int jitter = SectionPos.sectionToBlockCoord(core.spacing() - core.separation() - 1);
            return Math.ceilDiv(minimumGap + jitter, SectionPos.sectionToBlockCoord(core.spacing()));
        }

        boolean takesPriorityOver(Link other) {
            int comparison = Integer.compare(this.core.priority(), other.core.priority());
            return comparison > 0 || comparison == 0 && this.primaryKey.identifier().compareTo(other.primaryKey.identifier()) < 0;
        }

        int activeSpacing() {
            return this.core.spacing() * this.gridStride;
        }

        ChunkPos rootInActiveCell(long seed, int x, int z) {
            int spacing = this.activeSpacing();
            return this.core.getPotentialStructureChunk(seed, Math.floorDiv(x, spacing) * spacing, Math.floorDiv(z, spacing) * spacing);
        }

        boolean isCandidateRoot(long seed, ChunkPos root) {
            int spacing = this.core.spacing();
            return Math.floorDiv(root.x(), spacing) % this.gridStride == 0 && Math.floorDiv(root.z(), spacing) % this.gridStride == 0
                    && this.core.getPotentialStructureChunk(seed, root.x(), root.z()).equals(root);
        }

        List<ChunkPos> candidateRoots(long seed, ChunkPos position, boolean district) {
            if (!district) return this.isCandidateRoot(seed, position) ? List.of(position) : List.of();
            int reach = SectionPos.blockToSectionCoord(this.district.districtReachBlocks());
            return this.rootsIn(seed, position.x() - reach, position.z() - reach, position.x() + reach, position.z() + reach,
                    root -> this.district.canReach(Math.abs(root.x() - position.x()), Math.abs(root.z() - position.z())));
        }

        List<ChunkPos> rootsNear(long seed, BoundingBox footprint) {
            int reach = this.district.districtReachBlocks() + SectTerrain.LOCAL_RADIUS;
            return this.rootsIn(seed, SectionPos.blockToSectionCoord(footprint.minX() - reach),
                    SectionPos.blockToSectionCoord(footprint.minZ() - reach), SectionPos.blockToSectionCoord(footprint.maxX() + reach),
                    SectionPos.blockToSectionCoord(footprint.maxZ() + reach), root -> {
                        int x = root.getMiddleBlockX();
                        int z = root.getMiddleBlockZ();
                        return footprint.intersects(x - reach, z - reach, x + reach, z + reach);
                    });
        }

        private List<ChunkPos> rootsIn(long seed, int minX, int minZ, int maxX, int maxZ, Predicate<ChunkPos> filter) {
            int spacing = this.core.spacing();
            int step = this.activeSpacing();
            int firstX = Math.ceilDiv(Math.floorDiv(minX, spacing), this.gridStride) * step;
            int firstZ = Math.ceilDiv(Math.floorDiv(minZ, spacing), this.gridStride) * step;
            if (firstX > maxX || firstZ > maxZ) return List.of();
            List<ChunkPos> roots = new ArrayList<>(1);
            for (int x = firstX; x <= maxX; x += step)
                for (int z = firstZ; z <= maxZ; z += step) {
                    ChunkPos root = this.core.getPotentialStructureChunk(seed, x, z);
                    if (filter.test(root)) roots.add(root);
                }
            return roots;
        }
    }

    private record Endpoint(ResourceKey<Structure> key, LargeSectStructure structure, SectPlacement placement) {
    }
}
