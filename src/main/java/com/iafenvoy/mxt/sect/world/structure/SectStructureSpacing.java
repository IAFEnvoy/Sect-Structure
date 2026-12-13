package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

public final class SectStructureSpacing {
    private static final int VILLAGE_BUFFER = 48;
    public static final int COUNTY_SECT_BUFFER = 192;
    private static final List<ResourceKey<StructureSet>> LOCAL_SECTS = List.of(
            ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("small")),
            ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("medium")));
    private static final int JIGSAW_REACH = 8 * 16;
    private static final int ROAD_STRUCTURE_BUFFER = 4;
    private static final Cache<FootprintKey, List<BoundingBox>> FOOTPRINTS = CacheBuilder.newBuilder().maximumSize(2_048).expireAfterAccess(Duration.ofMinutes(5)).build();
    private static final Cache<FootprintKey, List<BoundingBox>> ROAD_FOOTPRINTS = CacheBuilder.newBuilder()
            .maximumSize(16_384).expireAfterAccess(Duration.ofMinutes(5)).build();
    private final Structure.GenerationContext context;
    private final TerrainKey terrain;
    private final Registry<StructureSet> sets;
    private final Supplier<ChunkGeneratorStructureState> placementState;
    private final Map<HorizontalBounds, Boolean> clearAreas = new HashMap<>();
    private final Map<HorizontalBounds, Boolean> clearOutpostAreas = new HashMap<>();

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

    public static List<BoundingBox> cityObstacles(Structure.GenerationContext context, BoundingBox area) {
        return obstacles(context, area, List.of(BuiltinStructureSets.VILLAGES, BuiltinStructureSets.PILLAGER_OUTPOSTS));
    }

    public static List<BoundingBox> roadObstacles(Structure.GenerationContext context, ChunkGeneratorStructureState state,
                                                  BoundingBox area, @Nullable ChunkPos ignoredVillage) {
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        List<BoundingBox> occupied = new ArrayList<>();
        BoundingBox search = area.inflatedBy(ROAD_STRUCTURE_BUFFER, 0, ROAD_STRUCTURE_BUFFER);
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            boolean village = set.is(BuiltinStructureSets.VILLAGES);
            if (set.value().structures().stream().allMatch(entry -> entry.structure().value() instanceof CityStructure
                    || entry.structure().value() instanceof LargeSectStructure)) continue;
            for (ChunkPos root : roots(search, set.value().placement(), state)) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                if (village && root.equals(ignoredVillage)) continue;
                FootprintKey key = new FootprintKey(spacing.terrain, set.value(), root);
                List<BoundingBox> boxes = ROAD_FOOTPRINTS.asMap().computeIfAbsent(key, _ -> spacing.roadFootprints(set, state, root));
                for (BoundingBox box : boxes)
                    if (search.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))
                        occupied.add(village ? box : box.inflatedBy(ROAD_STRUCTURE_BUFFER, 0, ROAD_STRUCTURE_BUFFER));
            }
        }
        return occupied;
    }

    private static List<ChunkPos> roots(BoundingBox area, StructurePlacement placement, ChunkGeneratorStructureState state) {
        if (placement instanceof ConcentricRingsStructurePlacement rings) {
            List<ChunkPos> positions = state.getRingPositionsFor(rings);
            return positions == null ? List.of() : positions.stream().filter(root -> withinReach(area, root)).toList();
        }
        BoundingBox search = area.inflatedBy(JIGSAW_REACH, 0, JIGSAW_REACH);
        List<ChunkPos> roots = new ArrayList<>();
        if (placement instanceof RandomSpreadStructurePlacement grid) {
            int cellSize = grid.spacing() * 16;
            for (int x = Math.floorDiv(search.minX(), cellSize); x <= Math.floorDiv(search.maxX(), cellSize); x++)
                for (int z = Math.floorDiv(search.minZ(), cellSize); z <= Math.floorDiv(search.maxZ(), cellSize); z++) {
                    ChunkPos root = grid.getPotentialStructureChunk(state.getLevelSeed(), x * grid.spacing(), z * grid.spacing());
                    if (withinReach(area, root)) roots.add(root);
                }
        } else {
            for (int x = search.minX() >> 4; x <= search.maxX() >> 4; x++)
                for (int z = search.minZ() >> 4; z <= search.maxZ() >> 4; z++) {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                    if (placement.isStructureChunk(state, x, z)) roots.add(new ChunkPos(x, z));
                }
        }
        return roots;
    }

    private List<BoundingBox> roadFootprints(Holder<StructureSet> set, ChunkGeneratorStructureState state, ChunkPos root) {
        if (!set.value().placement().isStructureChunk(state, root.x(), root.z())
                || !CultivationSiting.permitsNaturalStructure(this.context, root)) return List.of();
        Optional<CultivationSettlements.Choice> choice = this.context.chunkGenerator() instanceof CultivationRealmChunkGenerator realm
                && CultivationSettlements.managed(set)
                ? realm.settlements(this.context.registryAccess(), state).roadObstacle(set, root,
                this.context.heightAccessor(), this.context.structureTemplateManager())
                : CultivationSettlements.select(set.value(), this.context.seed(), root, structure -> this.candidate(root, structure));
        return choice.map(selected -> {
            if (selected.structure() instanceof CityStructure || selected.structure() instanceof LargeSectStructure)
                return List.<BoundingBox>of();
            if (set.is(BuiltinStructureSets.VILLAGES)) return List.of(selected.pieces().calculateBoundingBox());
            return selected.pieces().pieces().stream().filter(piece -> !(piece instanceof SectTerraceEdge))
                    .map(StructurePiece::getBoundingBox).filter(box -> this.nearSurface(selected.structure(), box)).toList();
        }).orElseGet(List::of);
    }

    private boolean nearSurface(Structure structure, BoundingBox box) {
        if (structure.step().ordinal() > GenerationStep.Decoration.UNDERGROUND_STRUCTURES.ordinal()) return true;
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(this.context.randomState().sampler());
        double minSurface = Double.POSITIVE_INFINITY;
        for (int x : new int[]{box.minX(), box.getCenter().getX(), box.maxX()})
            for (int z : new int[]{box.minZ(), box.getCenter().getZ(), box.maxZ()})
                minSurface = Math.min(minSurface, geography.sample(x, z).floor());
        return box.maxY() >= minSurface - 12;
    }

    private static List<BoundingBox> obstacles(Structure.GenerationContext context, BoundingBox area,
                                               List<ResourceKey<StructureSet>> keys) {
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        List<BoundingBox> occupied = new ArrayList<>();
        for (ResourceKey<StructureSet> key : keys)
            spacing.forEachNear(area, key, null, (set, chunk) -> {
                spacing.cachedFootprints(set, chunk).stream()
                        .filter(box -> area.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))
                        .forEach(occupied::add);
                return false;
            });
        return List.copyOf(occupied);
    }

    public static boolean clearVillagePath(Structure.GenerationContext context, List<BoundingBox> footprint) {
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        return footprint.stream().allMatch(box -> spacing.clear(box, BuiltinStructureSets.VILLAGES, 0, context.chunkPos())
                && spacing.clear(box, BuiltinStructureSets.PILLAGER_OUTPOSTS, 0)
                && (context.chunkGenerator() instanceof CultivationRealmChunkGenerator || LOCAL_SECTS.stream().allMatch(key -> spacing.clear(box, key, 0))));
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
                    && this.clearOutposts(box))) return false;
        }
        return true;
    }

    public boolean clearOutposts(List<BoundingBox> footprint) {
        return footprint.stream().allMatch(this::clearOutposts);
    }

    private boolean clearOutposts(BoundingBox box) {
        HorizontalBounds area = new HorizontalBounds(box.minX(), box.minZ(), box.maxX(), box.maxZ());
        return this.clearOutpostAreas.computeIfAbsent(area, ignored -> this.clear(box, BuiltinStructureSets.PILLAGER_OUTPOSTS, 0));
    }

    private boolean clear(BoundingBox footprint, ResourceKey<StructureSet> key, int buffer) {
        return this.clear(footprint, key, buffer, null);
    }

    private boolean clear(BoundingBox footprint, ResourceKey<StructureSet> key, int buffer, ChunkPos ignored) {
        BoundingBox reserved = buffer == 0 ? footprint : footprint.inflatedBy(buffer, 0, buffer);
        return !this.forEachNear(reserved, key, ignored, (set, chunk) -> this.cachedFootprints(set, chunk).stream()
                .anyMatch(box -> reserved.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())));
    }

    private boolean forEachNear(BoundingBox area, ResourceKey<StructureSet> key, ChunkPos ignored,
                                BiPredicate<Holder<StructureSet>, ChunkPos> matches) {
        Holder<StructureSet> set = this.sets.get(key).orElse(null);
        if (set == null || !(set.value().placement() instanceof RandomSpreadStructurePlacement placement)) return false;
        BoundingBox search = area.inflatedBy(JIGSAW_REACH, 0, JIGSAW_REACH);
        int cellSize = placement.spacing() * 16;
        for (int x = Math.floorDiv(search.minX(), cellSize); x <= Math.floorDiv(search.maxX(), cellSize); x++)
            for (int z = Math.floorDiv(search.minZ(), cellSize); z <= Math.floorDiv(search.maxZ(), cellSize); z++) {
                ChunkPos candidate = placement.getPotentialStructureChunk(this.context.seed(), x * placement.spacing(), z * placement.spacing());
                if (!candidate.equals(ignored) && withinReach(area, candidate) && matches.test(set, candidate))
                    return true;
            }
        return false;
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
        if (set.is(BuiltinStructureSets.VILLAGES) && this.context.chunkGenerator() instanceof CultivationRealmChunkGenerator) {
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
