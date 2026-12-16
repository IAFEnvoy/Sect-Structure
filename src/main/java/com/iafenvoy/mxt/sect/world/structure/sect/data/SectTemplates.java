package com.iafenvoy.mxt.sect.world.structure.sect.data;

import com.iafenvoy.mxt.sect.Sect;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Data-driven references to direct-placement structure templates.
 *
 * <p>A template set deliberately stores either explicit structure identifiers
 * or a path prefix with variant numbers.  The structure manager is not used as
 * a resource directory scanner: all possible templates are known from the
 * data pack and can therefore be resolved without loading chunks.</p>
 */
public final class SectTemplates {
    public static final List<Integer> STANDARD_VARIANTS = List.of(1, 2, 3, 4);
    public static final List<Integer> MAIN_HALL_VARIANTS = List.of(1, 2, 4);
    public static final List<Integer> SINGLE_VARIANT = List.of(1);

    private static final Map<String, TemplateSet> DEFAULTS = Map.ofEntries(
            entry("alchemy", Sect.id("sect/cultivation/alchemy_"), STANDARD_VARIANTS),
            entry("herb_garden", Sect.id("sect/cultivation/herb_garden_"), STANDARD_VARIANTS),
            entry("scripture", Sect.id("sect/cultivation/scripture_"), STANDARD_VARIANTS),
            entry("pavilion", Sect.id("sect/cultivation/pavilion_"), STANDARD_VARIANTS),
            entry("sword", Sect.id("sect/training/sword_"), STANDARD_VARIANTS),
            entry("training_yard", Sect.id("sect/training/training_yard_"), STANDARD_VARIANTS),
            entry("lodging", Sect.id("sect/facilities/lodging_"), STANDARD_VARIANTS),
            entry("steward_office", Sect.id("sect/facilities/campus_steward_office_"), STANDARD_VARIANTS),
            entry("dining_hall", Sect.id("sect/facilities/campus_dining_hall_"), STANDARD_VARIANTS),
            entry("gate", Sect.id("sect/gates/campus_gate_"), STANDARD_VARIANTS),
            entry("great_hall", Sect.id("sect/main_court/great_hall_"), MAIN_HALL_VARIANTS),
            entry("side_hall", Sect.id("sect/main_court/side_hall_"), SINGLE_VARIANT),
            entry("ancestral_hall", Sect.id("sect/main_court/ancestral_hall_"), STANDARD_VARIANTS),
            entry("rear_garden", Sect.id("sect/main_court/rear_garden_"), STANDARD_VARIANTS),
            entry("tea_shelter", Sect.id("sect/roadside/tea_shelter_"), STANDARD_VARIANTS),
            entry("stone_shrine", Sect.id("sect/roadside/stone_shrine_"), STANDARD_VARIANTS),
            entry("wayside_pavilion", Sect.id("sect/roadside/wayside_pavilion_"), STANDARD_VARIANTS)
    );

    private SectTemplates() {
    }

    private static Map.Entry<String, TemplateSet> entry(String family, Identifier prefix, List<Integer> variants) {
        return Map.entry(family, TemplateSet.fromPrefix(prefix, variants));
    }

    /**
     * Returns a built-in set used by non-peak facilities.
     */
    public static TemplateSet set(String family) {
        TemplateSet result = DEFAULTS.get(family);
        if (result == null) throw new IllegalArgumentException("Unknown sect template family: " + family);
        return result;
    }

    /**
     * Converts a built-in family name or an existing template set to one API type.
     */
    public static TemplateSet asSet(Object source) {
        if (source instanceof TemplateSet set) return set;
        if (source instanceof String family) return set(family);
        throw new IllegalArgumentException("Unsupported sect template source: " + source);
    }

    /**
     * Resolves a data-pack template-pool reference at the server-side generation boundary.
     * The identifier is deliberately stored in synced sect data instead of the pool holder:
     * clients do not load Minecraft's worldgen/template_pool registry for this data sync.
     */
    public static TemplateSet resolve(Registry<StructureTemplatePool> pools, Identifier id) {
        ResourceKey<StructureTemplatePool> key = ResourceKey.create(Registries.TEMPLATE_POOL, id);
        StructureTemplatePool pool = pools.get(key)
                .orElseThrow(() -> new IllegalArgumentException("Missing sect template pool " + id))
                .value();
        return fromPool(pool);
    }

    /**
     * Flattens a template pool into direct-placement candidates while preserving pool weights.
     */
    private static TemplateSet fromPool(StructureTemplatePool pool) {
        ArrayList<Identifier> templates = new ArrayList<>();
        for (Pair<StructurePoolElement, Integer> entry : pool.getTemplates()) {
            if (!(entry.getFirst() instanceof SinglePoolElement single))
                throw new IllegalArgumentException("Peak template pools may contain only single-template elements: " + entry.getFirst());
            templates.addAll(Collections.nCopies(entry.getSecond(), single.getTemplateLocation()));
        }
        return TemplateSet.explicit(templates);
    }

    public static List<Integer> variants(String family) {
        return set(family).variants();
    }

    public static List<Identifier> templates(String family) {
        return set(family).resolved();
    }

    public static String prefix(String family) {
        TemplateSet set = set(family);
        if (set.prefix() == null) return set.templates().getFirst().toString();
        return set.prefix().toString();
    }

    public static Identifier id(String family, int variant) {
        TemplateSet set = set(family);
        if (set.prefix() == null) throw new IllegalArgumentException("Family has no prefix: " + family);
        return Identifier.fromNamespaceAndPath(set.prefix().getNamespace(), set.prefix().getPath() + variant);
    }

    public static Identifier random(RandomSource random, String family) {
        return set(family).random(random);
    }

    public static Identifier random(RandomSource random, TemplateSet templates) {
        return templates.random(random);
    }

    public static String family(String template) {
        String name = template.substring(template.lastIndexOf('/') + 1);
        int variant = name.lastIndexOf('_');
        String family = variant < 0 ? name : name.substring(0, variant);
        return family.startsWith("campus_") ? family.substring("campus_".length()) : family;
    }

    public static String family(TemplateSet templates) {
        return templates.family();
    }

    /**
     * A direct-placement template set.
     *
     * <p>JSON form 1:</p>
     * <pre>{"templates":["sect:sect/cultivation/alchemy_1", "sect:sect/cultivation/alchemy_2"]}</pre>
     *
     * <p>JSON form 2:</p>
     * <pre>{"prefix":"sect:sect/cultivation/alchemy_", "variants":[1,2,3,4]}</pre>
     */
    public record TemplateSet(List<Identifier> templates, @Nullable Identifier prefix, List<Integer> variants) {
        public static final Codec<TemplateSet> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.listOf(0, 128).optionalFieldOf("templates", List.of()).forGetter(TemplateSet::templates),
                Identifier.CODEC.optionalFieldOf("prefix").forGetter(set -> Optional.ofNullable(set.prefix())),
                Codec.intRange(1, 256).listOf(1, 128).optionalFieldOf("variants", STANDARD_VARIANTS).forGetter(TemplateSet::variants)
        ).apply(i, (templates, prefix, variants) -> new TemplateSet(templates, prefix.orElse(null), variants)));

        public TemplateSet {
            templates = List.copyOf(templates);
            variants = List.copyOf(variants);
            if (templates.isEmpty() == (prefix == null))
                throw new IllegalArgumentException("A template set must contain either templates or a prefix");
            if (prefix != null && variants.isEmpty())
                throw new IllegalArgumentException("A prefix template set must contain at least one variant");
            if (prefix == null) variants = List.of();
        }

        public static TemplateSet explicit(List<Identifier> templates) {
            return new TemplateSet(templates, null, List.of());
        }

        public static TemplateSet fromPrefix(Identifier prefix, List<Integer> variants) {
            return new TemplateSet(List.of(), prefix, variants);
        }

        /**
         * Returns all deterministic candidates without touching the world.
         */
        public List<Identifier> resolved() {
            if (!this.templates.isEmpty() || this.prefix == null) return this.templates;
            return this.variants.stream().map(number -> Identifier.fromNamespaceAndPath(this.prefix.getNamespace(), this.prefix.getPath() + number)).toList();
        }

        public Identifier random(RandomSource random) {
            List<Identifier> candidates = this.resolved();
            return candidates.get(random.nextInt(candidates.size()));
        }

        public boolean contains(Identifier template) {
            return this.resolved().contains(template);
        }

        public String family() {
            return SectTemplates.family(this.resolved().getFirst().toString());
        }
    }
}
