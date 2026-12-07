package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

public final class SectStructureSpacing {
    private static final int VILLAGE_BUFFER = 48;
    public static final int COUNTY_SECT_BUFFER = 192;
    private static final List<ResourceKey<StructureSet>> LOCAL_SECTS = List.of(
            ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("small")),
            ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("medium")));
    private static final int JIGSAW_REACH = 8 * 16;
    private static final Cache<FootprintKey, List<BoundingBox>> FOOTPRINTS = CacheBuilder.newBuilder().maximumSize(2_048).expireAfterAccess(Duration.ofMinutes(5)).build();
    private final Structure.GenerationContext context;
    private final TerrainKey terrain;
    private final Registry<StructureSet> sets;
    private final Supplier<ChunkGeneratorStructureState> placementState;
    private final Map<HorizontalBounds, Boolean> clearAreas = new HashMap<>();

    public SectStructureSpacing(Structure.GenerationContext context) {
        this.context = context;
        this.terrain = new TerrainKey(context.registryAccess(), context.chunkGenerator(), context.biomeSource(),
                context.randomState(), context.structureTemplateManager(), context.seed(),
                context.heightAccessor().getMinY(), context.heightAccessor().getHeight());
        this.sets = context.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        this.placementState = Suppliers.memoize(() -> context.chunkGenerator().createState(this.sets, context.randomState(), context.seed()));
    }

    public static boolean clear(Structure.GenerationContext context, List<BoundingBox> footprint) {
        return new SectStructureSpacing(context).clear(footprint);
    }

    public static boolean clearCity(Structure.GenerationContext context, List<BoundingBox> footprint) {
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        return footprint.stream().allMatch(box -> spacing.clear(box, BuiltinStructureSets.VILLAGES, 0)
                && spacing.clear(box, BuiltinStructureSets.PILLAGER_OUTPOSTS, 0));
    }

    public static boolean clearCity(Structure.GenerationContext context, BoundingBox footprint) {
        return clearCity(context, List.of(footprint));
    }

    public static boolean clearOfLocalSects(Structure.GenerationContext context, BoundingBox footprint, int buffer) {
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        return LOCAL_SECTS.stream().allMatch(key -> spacing.clear(footprint, key, buffer));
    }

    public boolean clear(List<BoundingBox> footprint) {
        // During expansion, most boxes are shared with the last accepted plan.
        for (BoundingBox box : footprint) {
            HorizontalBounds area = new HorizontalBounds(box.minX(), box.minZ(), box.maxX(), box.maxZ());
            if (!this.clearAreas.computeIfAbsent(area, ignored -> this.clear(box, BuiltinStructureSets.VILLAGES, VILLAGE_BUFFER)
                    && this.clear(box, BuiltinStructureSets.PILLAGER_OUTPOSTS, 0))) return false;
        }
        return true;
    }

    private boolean clear(BoundingBox footprint, ResourceKey<StructureSet> key, int buffer) {
        Holder<StructureSet> set = this.sets.get(key).orElse(null);
        if (set == null || !(set.value().placement() instanceof RandomSpreadStructurePlacement placement)) return true;
        BoundingBox reserved = buffer == 0 ? footprint : footprint.inflatedBy(buffer, 0, buffer);
        BoundingBox search = reserved.inflatedBy(JIGSAW_REACH, 0, JIGSAW_REACH);
        int cellSize = placement.spacing() * 16;
        for (int x = Math.floorDiv(search.minX(), cellSize); x <= Math.floorDiv(search.maxX(), cellSize); x++)
            for (int z = Math.floorDiv(search.minZ(), cellSize); z <= Math.floorDiv(search.maxZ(), cellSize); z++) {
                ChunkPos candidate = placement.getPotentialStructureChunk(this.context.seed(), x * placement.spacing(), z * placement.spacing());
                if (withinReach(reserved, candidate) && this.cachedFootprints(set, candidate).stream()
                        .anyMatch(box -> reserved.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())))
                    return false;
            }
        return true;
    }

    private static boolean withinReach(BoundingBox reserved, ChunkPos chunk) {
        return reserved.intersects(chunk.getMinBlockX() - JIGSAW_REACH, chunk.getMinBlockZ() - JIGSAW_REACH, chunk.getMaxBlockX() + JIGSAW_REACH, chunk.getMaxBlockZ() + JIGSAW_REACH);
    }

    private List<BoundingBox> cachedFootprints(Holder<StructureSet> set, ChunkPos chunk) {
        FootprintKey key = new FootprintKey(this.terrain, set.value(), chunk);
        return FOOTPRINTS.asMap().computeIfAbsent(key, ignored -> List.copyOf(this.footprints(set, chunk)));
    }

    private List<BoundingBox> footprints(Holder<StructureSet> set, ChunkPos chunk) {
        StructurePlacement placement = set.value().placement();
        if (!placement.applyAdditionalChunkRestrictions(chunk.x(), chunk.z(), this.context.seed())
                || !CultivationSiting.permitsNaturalStructure(this.context, chunk)) return List.of();
        boolean outpost = set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS);
        if (set.is(BuiltinStructureSets.VILLAGES) && this.context.chunkGenerator() instanceof CultivationRealm) {
            if (!placement.applyInteractionsWithOtherStructures(this.placementState.get(), chunk.x(), chunk.z()))
                return List.of();
            return CultivationSettlements.select(set.value(), this.context.seed(), chunk, structure -> this.candidate(chunk, structure))
                    .map(choice -> List.of(choice.pieces().calculateBoundingBox())).orElseGet(List::of);
        }
        if (outpost) {
            ChunkGeneratorStructureState state = this.placementState.get();
            if (!state.possibleStructureSets().contains(set) || !placement.applyInteractionsWithOtherStructures(state, chunk.x(), chunk.z()))
                return List.of();
        }
        List<BoundingBox> bounds = new ArrayList<>();
        for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
            Structure structure = entry.structure().value();
            Structure.GenerationContext candidate = this.candidate(chunk, structure);
            Optional<Structure.GenerationStub> start = structure.findValidGenerationPoint(candidate);
            if (start.isPresent()) {
                StructurePiecesBuilder pieces = start.get().getPiecesBuilder();
                if (!pieces.isEmpty()) {
                    if (outpost)
                        // The tower, tents and cages can occupy separate patches of ground.
                        pieces.build().pieces().stream().map(StructurePiece::getBoundingBox).forEach(bounds::add);
                    else bounds.add(pieces.getBoundingBox());
                }
            }
        }
        return bounds;
    }

    private Structure.GenerationContext candidate(ChunkPos chunk, Structure structure) {
        return new Structure.GenerationContext(this.context.registryAccess(), this.context.chunkGenerator(),
                this.context.biomeSource(), this.context.randomState(), this.context.structureTemplateManager(), this.context.seed(),
                chunk, this.context.heightAccessor(), structure.biomes()::contains);
    }

    private record TerrainKey(RegistryAccess registries, ChunkGenerator generator, BiomeSource biomes,
                              RandomState random, StructureTemplateManager templates, long seed, int minY, int height) {
    }

    private record FootprintKey(TerrainKey terrain, StructureSet set, ChunkPos chunk) {
    }

    private record HorizontalBounds(int minX, int minZ, int maxX, int maxZ) {
    }
}
