package com.iafenvoy.mxt.sect.world.structure.sect.mountain.api;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStackTemplate;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Data-pack definition of one mountain peak building family. */
public record SectPeak(int weight, int matchedWeight, ItemStackTemplate mapIcon, MountainTemplates.TemplateSet primaryTemplate,
                       MountainTemplates.TemplateSet auxiliaryTemplate, Pool namePool, List<NameMatch> matches) {
    public static final ResourceKey<Registry<SectPeak>> REGISTRY = ResourceKey.createRegistryKey(Sect.id("sect_peak"));
    private static final int MAX_MATCHES = 32;

    public static final Codec<SectPeak> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(1, 100_000).fieldOf("weight").forGetter(SectPeak::weight),
            Codec.intRange(1, 1_000_000).optionalFieldOf("matched_weight", 1_024).forGetter(SectPeak::matchedWeight),
            ItemStackTemplate.CODEC.fieldOf("map_icon").forGetter(SectPeak::mapIcon),
            MountainTemplates.TemplateSet.CODEC.fieldOf("primary_template").forGetter(SectPeak::primaryTemplate),
            MountainTemplates.TemplateSet.CODEC.fieldOf("auxiliary_template").forGetter(SectPeak::auxiliaryTemplate),
            Pool.CONTRIBUTION_CODEC.fieldOf("name_pool").forGetter(SectPeak::namePool),
            NameMatch.CODEC.listOf(0, MAX_MATCHES).optionalFieldOf("matches", List.of()).forGetter(SectPeak::matches)
    ).apply(i, SectPeak::new));

    public SectPeak {
        matches = List.copyOf(matches);
    }

    public Pool mergedNamePool(Pool common) {
        return common.merge(this.namePool);
    }

    public int effectiveWeight(@Nullable Name sectName) {
        return sectName != null && this.matches.stream().anyMatch(match -> match.matches(sectName))
                ? this.matchedWeight : this.weight;
    }

    public record NameMatch(List<Identifier> prefixes, List<Identifier> roots, List<Identifier> suffixes) {
        public static final Codec<NameMatch> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.listOf(0, 64).optionalFieldOf("prefixes", List.of()).forGetter(NameMatch::prefixes),
                Identifier.CODEC.listOf(0, 64).optionalFieldOf("roots", List.of()).forGetter(NameMatch::roots),
                Identifier.CODEC.listOf(0, 64).optionalFieldOf("suffixes", List.of()).forGetter(NameMatch::suffixes)
        ).apply(i, NameMatch::new));

        public NameMatch {
            prefixes = List.copyOf(prefixes);
            roots = List.copyOf(roots);
            suffixes = List.copyOf(suffixes);
        }

        private boolean matches(Name name) {
            return (!this.prefixes.isEmpty() && this.prefixes.contains(name.prefix()))
                    || (!this.roots.isEmpty() && this.roots.contains(name.root()))
                    || (!this.suffixes.isEmpty() && this.suffixes.contains(name.suffix()));
        }
    }

    public static ResourceKey<SectPeak> key(Identifier id) {
        return ResourceKey.create(REGISTRY, id);
    }
}
