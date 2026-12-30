package com.iafenvoy.mxt.sect.world.structure;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.RealmStructureState;
import com.iafenvoy.mxt.sect.world.site.SiteSnapshots;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountySiting;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.*;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.time.Duration;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Resolves settlement starts from the seed and templates, without generating chunks.
 */
public final class CultivationSettlements {
    private final CultivationRealmChunkGenerator generator;
    private final RegistryAccess registries;
    private final ChunkGeneratorStructureState state;
    private final List<Holder<StructureSet>> sets, counties;
    private final SectForecast forecast;
    private final CountySiting countySites;
    private final CultivationLocate locate;
    private final Cache<Key, Supplier<Optional<Choice>>> choices = CacheBuilder.newBuilder().maximumSize(1024).expireAfterAccess(Duration.ofMinutes(5)).build();
    private final Cache<FallbackKey, Supplier<Optional<Choice>>> fallbacks = CacheBuilder.newBuilder().maximumSize(512).expireAfterAccess(Duration.ofMinutes(5)).build();

    public CultivationSettlements(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state) {
        this.generator = generator;
        this.registries = registries;
        this.state = state;
        this.sets = RealmStructureState.generationSets(state).stream().filter(CultivationSettlements::managed).sorted(Comparator.comparingInt(CultivationSettlements::priority)).toList();
        this.counties = this.sets.stream().filter(set -> priority(set) == 2).toList();
        this.forecast = state instanceof RealmStructureState realm ? realm.forecast() : new SectForecast(state, generator.getBiomeSource());
        this.countySites = state instanceof RealmStructureState realm ? realm.counties() : new CountySiting(state, generator.getBiomeSource(), this.forecast);
        this.locate = new CultivationLocate(this, state);
    }

    public CountySiting countySites() {
        return this.countySites;
    }

    public SectForecast forecast() {
        return this.forecast;
    }

    public CultivationLocate locate() {
        return this.locate;
    }

    public static boolean managed(Holder<StructureSet> set) {
        return set.is(BuiltinStructureSets.VILLAGES) || set.value().structures().stream().anyMatch(entry -> {
            Structure structure = entry.structure().value();
            return structure instanceof CityStructure || structure instanceof SectJigsawStructure || structure instanceof LargeSectStructure;
        });
    }

    private static int priority(Holder<StructureSet> set) {
        if (set.is(BuiltinStructureSets.VILLAGES)) return 0;
        return set.value().structures().stream().anyMatch(entry -> entry.structure().value() instanceof CityStructure) ? 2 : 1;
    }

    public void generate(ChunkAccess chunk, StructureTemplateManager templates) {
        for (Holder<StructureSet> set : this.sets) {
            if (priority(set) == 2) continue;
            if (set.value().structures().stream().anyMatch(entry -> {
                StructureStart start = chunk.getStartForStructure(entry.structure().value());
                return start != null && start.isValid();
            })) continue;
            this.at(set, chunk.getPos(), chunk, templates).ifPresent(choice -> this.commit(chunk, choice));
        }
        if (chunk.getAllStarts().values().stream().noneMatch(start -> start.isValid() && this.isPrimary(start.getStructure())))
            this.fallback(chunk.getPos(), chunk, templates).ifPresent(choice -> {
                List<BoundingBox> occupied = choice.pieces().pieces().stream().filter(piece -> !(piece instanceof SectTerraceEdge)).map(StructurePiece::getBoundingBox).toList();
                if (chunk.getAllStarts().values().stream().filter(StructureStart::isValid)
                        .flatMap(start -> start.getPieces().stream()).filter(piece -> !(piece instanceof SectTerraceEdge))
                        .map(StructurePiece::getBoundingBox)
                        .noneMatch(existing -> occupied.stream().anyMatch(existing::intersects)))
                    this.commit(chunk, choice);
            });
        this.county(chunk.getPos(), chunk, templates).ifPresent(choice -> this.commit(chunk, choice));
    }

    private void commit(ChunkAccess chunk, Choice choice) {
        StructureStart old = chunk.getStartForStructure(choice.structure());
        if (old != null && old.isValid()) return;
        int references = old == null ? 0 : old.getReferences();
        StructureStart start = new StructureStart(choice.structure(), chunk.getPos(), references, choice.pieces());
        if (choice.structure() instanceof SectJigsawStructure || choice.structure() instanceof LargeSectStructure)
            SiteSnapshots.bind(this.state, start, this.registries.lookupOrThrow(Registries.STRUCTURE).getKey(choice.structure()), choice.original());
        chunk.setStartForStructure(choice.structure(), start);
    }

    private boolean isPrimary(Structure structure) {
        return structure instanceof SectJigsawStructure || structure instanceof LargeSectStructure large && large.isPrimary();
    }

    private Optional<Choice> fallback(ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        if (!this.forecast.mayStartAt(root)) return Optional.empty();
        return this.fallbacks.asMap().computeIfAbsent(new FallbackKey(root, height.getMinY(), height.getHeight(), templates), _ -> Suppliers.memoize(() -> {
            for (Holder<StructureSet> set : this.sets) {
                if (priority(set) == 2 || set.value().structures().stream().noneMatch(entry -> this.isPrimary(entry.structure().value())))
                    continue;
                if (this.at(set, root, height, templates).filter(choice -> this.isPrimary(choice.structure())).isPresent())
                    return Optional.empty();
            }
            return SectRetreats.plan(this.generator, this.registries, this.state, root, height, templates, this.forecast);
        })).get();
    }

    public List<PlannedSect> sectsAt(ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        ArrayList<PlannedSect> found = new ArrayList<>();
        Registry<Structure> registry = this.registries.lookupOrThrow(Registries.STRUCTURE);
        for (Holder<StructureSet> set : this.sets) {
            if (priority(set) != 1 || set.value().structures().stream().noneMatch(entry -> this.isPrimary(entry.structure().value())))
                continue;
            this.at(set, root, height, templates).filter(choice -> this.isPrimary(choice.structure())).ifPresent(choice -> {
                for (SectInfo.Tier tier : SectInfo.Tier.values())
                    if (Objects.equals(tier.structure(), registry.getKey(choice.structure()))) {
                        BlockPos position = choice.pieces().pieces().getFirst().getLocatorPosition().immutable();
                        found.add(new PlannedSect(tier, position));
                    }
            });
        }
        if (found.isEmpty())
            this.fallback(root, height, templates).ifPresent(choice -> found.add(new PlannedSect(SectInfo.Tier.SMALL, choice.position())));
        return List.copyOf(found);
    }

    public Optional<BlockPos> countyPosition(ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        return this.county(root, height, templates).map(Choice::position);
    }

    public Optional<Choice> sect(Structure structure, ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        return this.sets.stream().filter(set -> priority(set) == 1 && set.value().structures().stream().anyMatch(entry -> entry.structure().value() == structure))
                .flatMap(set -> this.at(set, root, height, templates).stream()).filter(choice -> choice.structure() == structure).findFirst()
                .or(() -> this.fallback(root, height, templates).filter(choice -> choice.structure() == structure));
    }

    public Optional<Choice> county(ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        return this.counties.stream().flatMap(set -> this.at(set, root, height, templates).stream())
                .filter(choice -> choice.structure instanceof CityStructure).findFirst();
    }

    public Optional<Choice> village(ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        return this.sets.stream().filter(set -> set.is(BuiltinStructureSets.VILLAGES))
                .findFirst().flatMap(set -> this.at(set, root, height, templates));
    }

    Optional<Choice> roadObstacle(Holder<StructureSet> set, ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        Optional<Choice> choice = this.at(set, root, height, templates);
        if (choice.isPresent() || set.is(BuiltinStructureSets.VILLAGES)) return choice;
        return this.fallback(root, height, templates).filter(fallback -> set.value().structures().stream()
                .anyMatch(entry -> entry.structure().value() == fallback.structure()));
    }

    private Optional<Choice> at(Holder<StructureSet> set, ChunkPos root, LevelHeightAccessor height, StructureTemplateManager templates) {
        if (!set.value().placement().isStructureChunk(this.state, root.x(), root.z())) return Optional.empty();
        // Publish only the per-key supplier under the cache lock, never a running structure layout.
        return this.choices.asMap().computeIfAbsent(new Key(set.value(), root, height.getMinY(), height.getHeight(), templates), _ -> Suppliers.memoize(() -> selectChoice(set.value(), this.state.getLevelSeed(), root, structure -> {
            Registry<Structure> registry = this.registries.lookupOrThrow(Registries.STRUCTURE);
            Identifier id = registry.getKey(structure);
            boolean localSect = structure instanceof SectJigsawStructure && (Objects.equals(SectInfo.Tier.SMALL.structure(), id) || Objects.equals(SectInfo.Tier.MEDIUM.structure(), id));
            if (localSect && !this.plansSect(root, id)) return Optional.empty();
            Structure.GenerationContext context = new Structure.GenerationContext(this.registries, this.generator,
                    this.generator.getBiomeSource(), this.state.randomState(), templates, this.state.getLevelSeed(), root,
                    height, structure.biomes()::contains);
            if (!SectLocate.supports(structure) && !CultivationSiting.permitsNaturalStructure(context))
                return Optional.empty();
            Optional<Structure.GenerationStub> stub = structure instanceof CityStructure city
                    ? this.countySites.plannedAt(registry.wrapAsHolder(city), root)
                    .flatMap(site -> city.fitCounty(context, site, this.state))
                    : localSect && structure instanceof SectJigsawStructure sect ? sect.findLayout(context)
                    : structure.findValidGenerationPoint(context);
            Optional<Choice> selected = choice(structure, stub);
            if (set.is(BuiltinStructureSets.VILLAGES))
                return selected.filter(village -> LargeSectStructure.clearOfCampuses(context,
                        village.pieces().pieces().stream().map(StructurePiece::getBoundingBox).toList()));
            return selected;
        }))).get();
    }

    private boolean plansSect(ChunkPos root, Identifier id) {
        SectForecast.Candidate candidate = this.forecast.at(root, CultivationRealmTerrain.plan(this.state.randomState().sampler()));
        return candidate != null && candidate.tier().structure().equals(id);
    }

    static Optional<Choice> select(StructureSet set, long seed, ChunkPos root, Function<Structure, Structure.GenerationContext> context) {
        return selectChoice(set, seed, root, structure -> choice(structure, structure.findValidGenerationPoint(context.apply(structure))));
    }

    private static Optional<Choice> selectChoice(StructureSet set, long seed, ChunkPos root, Function<Structure, Optional<Choice>> fit) {
        if (set.structures().size() == 1) return fit.apply(set.structures().getFirst().structure().value());
        ArrayList<StructureSet.StructureSelectionEntry> candidates = new ArrayList<>(set.structures());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        random.setLargeFeatureSeed(seed, root.x(), root.z());
        int weight = candidates.stream().mapToInt(StructureSet.StructureSelectionEntry::weight).sum();
        while (!candidates.isEmpty()) {
            int roll = random.nextInt(weight), index = 0;
            while ((roll -= candidates.get(index).weight()) >= 0) index++;
            StructureSet.StructureSelectionEntry entry = candidates.remove(index);
            Optional<Choice> choice = fit.apply(entry.structure().value());
            if (choice.isPresent()) return choice;
            weight -= entry.weight();
        }
        return Optional.empty();
    }

    private static Optional<Choice> choice(Structure structure, Optional<Structure.GenerationStub> start) {
        return start.map(stub -> new Choice(structure, stub.position().immutable(), stub.getPiecesBuilder().build())).filter(choice -> !choice.pieces().isEmpty());
    }

    public record PlannedSect(SectInfo.Tier tier, BlockPos position) {
    }

    public record Choice(Structure structure, BlockPos position, PiecesContainer pieces,
                         Optional<Identifier> original) {
        public Choice(Structure structure, BlockPos position, PiecesContainer pieces) {
            this(structure, position, pieces, Optional.empty());
        }
    }

    private record Key(StructureSet set, ChunkPos root, int minY, int height, StructureTemplateManager templates) {
    }

    private record FallbackKey(ChunkPos root, int minY, int height, StructureTemplateManager templates) {
    }
}
