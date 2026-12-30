package com.iafenvoy.mxt.sect.world.dimension;

import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountySiting;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Districts are construction phases of a primary start, never independent map or locate targets.
 */
public final class RealmStructureState extends ChunkGeneratorStructureState {
    private final HolderLookup<StructureSet> registry;
    private final List<Holder<StructureSet>> generationSets;
    private final Map<CultivationSpreadPlacement, Holder<Structure>> cities = new IdentityHashMap<>();
    private final SectForecast forecast;
    private final CountySiting counties;

    static RealmStructureState create(HolderLookup<StructureSet> registry, HolderLookup<StructureSet> realmSets, RandomState random, long seed, CultivationRealmBiomeSource source) {
        Set<Holder<Biome>> possible = source.possibleBiomes();
        List<Holder<StructureSet>> sets = Stream.concat(registry.listElements(), realmSets.listElements()).<Holder<StructureSet>>map(holder -> holder)
                .filter(holder -> holder.value().structures().stream().anyMatch(entry -> entry.structure().value().biomes().stream().anyMatch(possible::contains))).toList();
        return new RealmStructureState(registry, random, seed, source, sets);
    }

    private RealmStructureState(HolderLookup<StructureSet> registry, RandomState random, long seed, CultivationRealmBiomeSource source, List<Holder<StructureSet>> sets) {
        super(random, source, seed, seed, sets.stream().filter(holder -> !(holder.value().placement() instanceof SectPlacement placement && placement.isDistrict())).toList());
        this.registry = registry;
        this.generationSets = sets;
        for (Holder<StructureSet> holder : this.possibleStructureSets()) {
            StructureSet set = holder.value();
            if (set.structures().size() == 1 && set.placement() instanceof CultivationSpreadPlacement spread) {
                Holder<Structure> structure = set.structures().getFirst().structure();
                if (structure.value() instanceof CityStructure) this.cities.put(spread, structure);
            }
        }
        this.forecast = new SectForecast(this, source);
        this.counties = new CountySiting(this, source, this.forecast);
    }

    boolean matches(HolderLookup<StructureSet> registry, RandomState random, long seed) {
        return this.registry == registry && this.randomState() == random && this.getLevelSeed() == seed;
    }

    public static List<Holder<StructureSet>> generationSets(ChunkGeneratorStructureState state) {
        return state instanceof RealmStructureState realm ? realm.generationSets : state.possibleStructureSets();
    }

    public SectForecast forecast() {
        return this.forecast;
    }

    public CountySiting counties() {
        return this.counties;
    }

    public boolean plannedCounty(CultivationSpreadPlacement placement, int x, int z) {
        Holder<Structure> city = this.cities.get(placement);
        return city == null || this.counties.plannedAt(city, new ChunkPos(x, z)).isPresent();
    }
}
