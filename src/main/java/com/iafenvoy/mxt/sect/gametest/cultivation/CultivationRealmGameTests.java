package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectApi;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasTranslations;
import com.iafenvoy.mxt.sect.gametest.GameTestSupport;
import com.iafenvoy.mxt.sect.network.payload.PlateMapS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.MountainSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.placement.AquaticPlacements;
import net.minecraft.data.worldgen.placement.VegetationPlacements;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jspecify.annotations.NonNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;

public final class CultivationRealmGameTests {
    public static void names(GameTestHelper helper) {
        AtlasNameRules rules = AtlasNaming.get(helper.getLevel()).rules();

        long seed = 41777;
        Identifier dimension = Sect.id("cultivation");
        Set<String> countySuffixes = new HashSet<>();
        Set<AtlasName> villageNames = new HashSet<>();
        for (int x = -16; x <= 16; x++) {
            ChunkPos root = new ChunkPos(x, 7);
            AtlasName county = rules.county(seed, dimension, root);
            countySuffixes.add(county.localized("zh_cn").substring(county.localized("zh_cn").length() - 1));
            AtlasName village = rules.village(seed, dimension, root);
            helper.assertTrue(village.localized("zh_cn").endsWith("村") && village.localized("en_us").endsWith(" Village"),
                    "Village names must use the village vocabulary");
            villageNames.add(village);
        }
        helper.assertTrue(villageNames.size() > 20, "The village vocabulary must produce a variety of names");
        helper.assertTrue(countySuffixes.equals(Set.of("县", "城")), "County vocabulary must use both county and city suffixes");
        Identifier structure = Sect.id("large");
        ContinentId origin = new ContinentId(0, 0);
        AtlasName continent = rules.continent(seed, dimension, origin);
        helper.assertTrue(!continent.localized("en_us").equals(continent.localized("zh_cn")),
                "Missing paired localization");
        helper.assertTrue(continent.localized("zh_cn").endsWith("大陆"), "A continent must end in 大陆");
        helper.assertTrue(continent.localized("pt_br").equals(continent.localized("en_us")),
                "A missing translation must fall back to English");
        AtlasTranslations.Words french = new AtlasTranslations.Words(Map.of(Sect.id("jade_qing"), "Jade", Sect.id("cloud"), "Nuage",
                Sect.id("pavilion"), "Pavillon"), Optional.of("{suffix} {root} de {prefix}"), Optional.empty());
        Map<String, AtlasTranslations.Words> languages = new HashMap<>(rules.translations().languages());
        languages.put("fr_fr", french);
        AtlasNameRules translated = new AtlasNameRules(rules.continent(), rules.domains(), rules.sects(), rules.counties(), rules.villages(),
                new AtlasTranslations(languages));
        Name selected = new Name(Sect.id("jade_qing"), Sect.id("cloud"), Sect.id("pavilion"), "");
        AtlasName frenchName = translated.present(Name.CODEC.parse(JsonOps.INSTANCE, Name.CODEC.encodeStart(JsonOps.INSTANCE, selected)
                .getOrThrow()).getOrThrow());
        helper.assertTrue(frenchName.localized("fr_fr").equals("Pavillon Nuage de Jade")
                        && frenchName.localized("zh_cn").equals("青云阁"),
                "A newly added language must translate a name already encoded as term IDs");
        ByteBuf nameBuffer = Unpooled.buffer();
        try {
            AtlasName.STREAM.encode(nameBuffer, frenchName);
            helper.assertTrue(AtlasName.STREAM.decode(nameBuffer).equals(frenchName), "Atlas name lost a translation on the wire");
        } finally {
            nameBuffer.release();
        }
        ArrayList<CultivationRealmPlan.Theme> themes = new ArrayList<>(Collections.nCopies(39, CultivationRealmPlan.Theme.TEMPERATE));
        themes.set(0, CultivationRealmPlan.Theme.FROZEN);
        themes.set(1, CultivationRealmPlan.Theme.DESERT);
        themes.add(CultivationRealmPlan.Theme.FORBIDDEN);
        List<AtlasName> domains = rules.domains(seed, dimension, origin, themes);
        List<AtlasName> ordinary = domains.subList(0, 39);
        helper.assertTrue(ordinary.stream().allMatch(n -> n.localized("zh_cn").endsWith("州") || n.localized("zh_cn").endsWith("域"))
                        && ordinary.stream().anyMatch(n -> n.localized("zh_cn").endsWith("州"))
                        && ordinary.stream().anyMatch(n -> n.localized("zh_cn").endsWith("域")),
                "Ordinary domains must use both 州 and 域");
        helper.assertTrue(domains.getLast().localized("zh_cn").endsWith("禁地"), "A forbidden domain must end in 禁地");

        ArrayList<AtlasName> names = new ArrayList<>();
        HashMap<String, Integer> titles = new HashMap<>();
        for (int i = 0; i < 4096; i++) {
            AtlasName name = rules.sect(seed, dimension, structure, i - 2048, -i);
            names.add(name);
            titles.merge(name.localized("zh_cn").substring(name.localized("zh_cn").length() - 1), 1, Integer::sum);
        }
        for (int i = names.size() - 1; i >= 0; i--)
            helper.assertTrue(names.get(i).equals(rules.sect(seed, dimension, structure, i - 2048, -i)),
                    "Sect name changed with discovery order");
        int sects = titles.getOrDefault("宗", 0);
        helper.assertTrue(titles.size() == 5 && sects > 3320 && sects < 3646,
                "Default weighted titles out of range: " + titles);
        Sect.LOGGER.info("Cultivation realm naming test sampled {} titles: {}", names.size(), titles);

        AtlasNameRules.Pool only = new AtlasNameRules.Pool(
                List.of(Sect.id("jade_qing")), List.of(Sect.id("cloud")),
                List.of(new AtlasNameRules.Title(Sect.id("realm"), 1)));
        AtlasNameRules.Pool pavilion = new AtlasNameRules.Pool(only.prefixes(), only.roots(),
                List.of(new AtlasNameRules.Title(Sect.id("pavilion"), 1)));
        AtlasNameRules limited = new AtlasNameRules(only, new AtlasNameRules.Domains(only, only, only, only), pavilion, only, only, rules.translations());
        List<AtlasName> unique = limited.domains(seed, dimension, origin, Collections.nCopies(40, CultivationRealmPlan.Theme.TEMPERATE));
        helper.assertTrue(unique.stream().map(name -> name.localized("zh_cn")).distinct().count() == 40
                        && unique.stream().map(name -> name.localized("en_us")).distinct().count() == 40
                        && unique.stream().allMatch(n -> n.localized("zh_cn").endsWith("域")),
                "Exhausted domain vocabulary produced duplicates or a misplaced suffix");
        helper.assertTrue(limited.sect(seed, dimension, structure, 0, 0).localized("zh_cn").equals("青云阁"),
                "Configured name and suffix failed to override defaults");
        helper.succeed();
    }

    public static void exclusiveNames(GameTestHelper helper) {
        long seed = 41777;
        Identifier dimension = Sect.id("cultivation");
        AtlasNameRules rules = AtlasNaming.get(helper.getLevel()).rules();
        CultivationRealmPlan plan = new CultivationRealmPlan(seed);
        ContinentId origin = new ContinentId(0, 0);
        AtlasNameRules.Title title = new AtlasNameRules.Title(Sect.id("continent"), 1);
        AtlasNameRules.Pool single = new AtlasNameRules.Pool(List.of(Sect.id("crimson")),
                List.of(Sect.id("peak")), List.of(title));
        AtlasNameRules limited = new AtlasNameRules(single, rules.domains(), single, rules.counties(), rules.villages(), rules.translations());
        List<ContinentId> sites = plan.nearbySites(0, 0).stream().map(ContinentId::of).toList();
        ArrayList<ContinentId> expected = new ArrayList<>();
        for (int z = -9; z <= 9; z++)
            for (int x = -9; x <= 9; x++)
                if (plan.site(x, z) != null) expected.add(new ContinentId(x, z));
        helper.assertTrue(expected.stream().anyMatch(id -> Math.max(Math.abs(id.x()), Math.abs(id.z())) == 9)
                        && sites.equals(expected),
                "The continent search must include the ninth ring and stop at its edges");
        for (AtlasNameRules naming : List.of(rules, limited)) {
            List<AtlasName> first = sites.stream().map(id -> naming.continent(seed, dimension, id, plan)).toList();
            CultivationRealmPlan secondPlan = new CultivationRealmPlan(seed);
            List<AtlasName> reversed = sites.reversed().stream().map(id -> naming.continent(seed, dimension, id, secondPlan)).toList();
            helper.assertTrue(first.equals(reversed.reversed()), "Continent names depend on discovery order");
            helper.assertTrue(first.stream().map(name -> name.localized("zh_cn")).distinct().count() == sites.size()
                            && first.stream().map(name -> name.localized("en_us")).distinct().count() == sites.size()
                            && first.stream().allMatch(name -> name.localized("zh_cn").endsWith("大陆")),
                    "Nearby continents collision or incorrect suffix");
            helper.assertTrue(naming.continent(seed, dimension, origin, plan).equals(naming.continent(seed, dimension, origin)),
                    "Origin should keep the original base name");
        }

        // Force an English-only collision between different Chinese names, across multiple sect tiers.
        AtlasNameRules.Pool sectWords = new AtlasNameRules.Pool(List.of(Sect.id("jade_qing"), Sect.id("jade_bi")),
                List.of(Sect.id("cloud")), List.of(new AtlasNameRules.Title(Sect.id("pavilion"), 1)));
        AtlasNameRules naming = new AtlasNameRules(single, rules.domains(), sectWords, rules.counties(), rules.villages(), rules.translations());
        ArrayList<SectInfo.Id> starts = new ArrayList<>();
        for (SectInfo.Tier tier : SectInfo.Tier.values())
            for (int i = -12; i <= 12; i++) starts.add(new SectInfo.Id(tier.structure(), new ChunkPos(i, -i)));
        Map<SectInfo.Id, Name> first = naming.newSectNames(seed, dimension, Map.of(), starts);
        helper.assertTrue(first.equals(naming.newSectNames(seed, dimension, Map.of(), starts.reversed())),
                "Sect names depend on survey iteration order");
        helper.assertTrue(first.values().stream().map(naming::present).map(name -> name.localized("zh_cn")).distinct().count() == starts.size()
                        && first.values().stream().map(naming::present).map(n -> Normalizer.normalize(n.localized("en_us"), Normalizer.Form.NFKC))
                        .distinct().count() == starts.size()
                        && first.values().stream().map(naming::present).allMatch(n -> n.localized("zh_cn").endsWith("阁")),
                "Sect names collide in one language or lost their title");
        SectInfo.Id newcomer = new SectInfo.Id(Sect.id("small"), new ChunkPos(-100, 17));
        starts.add(newcomer);
        Map<SectInfo.Id, Name> additions = naming.newSectNames(seed, dimension, first, starts);
        helper.assertTrue(additions.size() == 1 && additions.containsKey(newcomer)
                        && first.values().stream().map(naming::present).noneMatch(name -> name.localized("zh_cn").equals(naming.present(additions.get(newcomer)).localized("zh_cn"))
                        || name.localized("en_us").equals(naming.present(additions.get(newcomer)).localized("en_us"))),
                "Newly surveyed sect reused an existing name or renamed an old site");
        AtlasNameRules reloaded = new AtlasNameRules(single, rules.domains(), single, rules.counties(), rules.villages(), rules.translations());
        Map<SectInfo.Id, Name> updates = reloaded.newSectNames(seed, dimension, first, starts);
        helper.assertTrue(updates.size() == 1 && updates.containsKey(newcomer) && updates.get(newcomer).suffix().equals(title.term()),
                "Updated vocabulary must only apply to newly surveyed sects");
        helper.succeed();
    }

    public static void atlas(GameTestHelper helper) {
        for (long seed : new long[]{17, 531}) {
            CultivationRealmPlan plan = new CultivationRealmPlan(seed);
            CultivationRealmPlan.Site site = plan.site(0, 0);
            checkAtlas(helper, plan, site);
        }
        RegistryOps<JsonElement> ops = helper.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        ItemStack map = SectItems.CONTINENT_MAP.toStack();
        ContinentId id = new ContinentId(-4, 1);
        map.set(SectDataComponents.CONTINENT, id);
        JsonElement encoded = ItemStack.CODEC.encodeStart(ops, map).getOrThrow();
        ItemStack restored = ItemStack.CODEC.parse(ops, encoded).getOrThrow();
        helper.assertTrue(id.equals(restored.get(SectDataComponents.CONTINENT)), "Item lost its continent binding");
        helper.assertTrue(id.layout() == 1 && id.storageId("raster_v1").equals(Sect.id("atlas/-4_1/raster_v1")),
                "Atlas storage must use the continent coordinates and the first layout version");
        JsonObject obsoleteOrigin = ContinentId.CODEC.encodeStart(JsonOps.INSTANCE, new ContinentId(0, 0)).getOrThrow().getAsJsonObject();
        obsoleteOrigin.addProperty("layout", 2);
        helper.assertTrue(ContinentId.CODEC.parse(JsonOps.INSTANCE, obsoleteOrigin).error().isPresent(),
                "Atlas bindings from the old layout version must be rejected");
        obsoleteOrigin.remove("layout");
        helper.assertTrue(ContinentId.CODEC.parse(JsonOps.INSTANCE, obsoleteOrigin).error().isPresent(),
                "An origin chart still requires the current layout version");
        ResourceKey<Level> custom = ResourceKey.create(Registries.DIMENSION, Sect.id("custom_cultivation"));
        ContinentId other = new ContinentId(id.x(), id.z(), custom);
        helper.assertFalse(id.equals(other), "Continent identities with the same coordinates must differ by dimension");
        for (ItemStack stack : List.of(map, SectItems.CONTINENT_COMPASS.toStack())) {
            stack.set(SectDataComponents.CONTINENT, other);
            JsonElement data = ItemStack.CODEC.encodeStart(ops, stack).getOrThrow();
            helper.assertTrue(other.equals(ItemStack.CODEC.parse(ops, data).getOrThrow().get(SectDataComponents.CONTINENT)),
                    "The item must retain a custom dimension after saving");
            data.getAsJsonObject().getAsJsonObject("components").getAsJsonObject("sect:continent").remove("dimension");
            helper.assertTrue(ItemStack.CODEC.parse(ops, data).error().isPresent(),
                    "A saved continent binding must specify its dimension");
        }
        ByteBuf buffer = Unpooled.buffer();
        try {
            ContinentId.STREAM.encode(buffer, other);
            helper.assertTrue(other.equals(ContinentId.STREAM.decode(buffer)), "A remote continent lost its dimension in transit");
        } finally {
            buffer.release();
        }
        helper.succeed();
    }

    private static byte[] checkAtlas(GameTestHelper helper, CultivationRealmPlan plan, CultivationRealmPlan.Site site) {
        byte[] sheet = plan.drawAtlas(site);
        int width = ContinentCartography.WIDTH;
        helper.assertTrue(width == 1024 && sheet.length == 2 * width * width, "Expected a 1024 by 1024 continent chart");
        for (int z = 0; z < width; z += 3)
            for (int x = 0; x < width; x += 3) {
                int bx = (int) site.centerX() + ContinentCartography.offset(x, site.reach());
                int bz = (int) site.centerZ() + ContinentCartography.offset(z, site.reach());
                CultivationRealmPlan.Column column = plan.sample(bx, bz);
                int index = 2 * (z * width + x), owner = sheet[index];
                // Subpixel offshore islands have a deliberately enlarged chart symbol.
                if (owner == ContinentCartography.ISLAND && column.domain() < 0) continue;
                if (column.domain() >= 0) {
                    helper.assertTrue(owner == ContinentCartography.FIRST_DOMAIN + column.domain()
                            && (sheet[index + 1] & 3) == column.theme().ordinal(), "Chart domain mismatch at " + bx + ", " + bz);
                } else {
                    int expected = column.island() ? ContinentCartography.ISLAND
                            : column.inlandLake() || column.zone().isCoastalSea()
                            ? ContinentCartography.SHELF : ContinentCartography.OCEAN;
                    helper.assertTrue(owner == expected, "Chart water mismatch at " + bx + ", " + bz);
                    helper.assertTrue(((sheet[index + 1] & ContinentCartography.FAR_SEA) != 0)
                                    == (column.zone() == CultivationRealmPlan.Zone.FAR_SEA),
                            "Chart far sea mismatch at " + bx + ", " + bz);
                }
            }
        return sheet;
    }

    public static void salt(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        Codec<CultivationRealmChunkGenerator> codec = CultivationRealmChunkGenerator.CODEC.codec();
        JsonObject definition = JsonParser.parseString("{\"settings\": \"sect:cultivation_realm\"}").getAsJsonObject();
        CultivationRealmChunkGenerator defaults = codec.parse(ops, definition).getOrThrow();
        definition.addProperty("salt", 0L);
        CultivationRealmChunkGenerator zero = codec.parse(ops, definition).getOrThrow();
        long worldSeed = 41777L;
        helper.assertTrue(defaults.saltedSeed(worldSeed) == worldSeed && zero.saltedSeed(worldSeed) == worldSeed,
                "Omitting salt or setting it to zero must preserve the world seed");

        definition.addProperty("salt", -309872659431L);
        CultivationRealmChunkGenerator salted = codec.parse(ops, definition).getOrThrow();
        JsonElement encoded = codec.encodeStart(ops, salted).getOrThrow();
        CultivationRealmChunkGenerator restored = codec.parse(ops, encoded).getOrThrow();
        helper.assertTrue(definition.equals(encoded) && restored.salt() == -309872659431L,
                "The generator did not preserve a 64-bit salt on save");
        definition.addProperty("salt", 309872659431L);
        CultivationRealmChunkGenerator otherSalt = codec.parse(ops, definition).getOrThrow();

        Registry<NormalNoise.NoiseParameters> noises = registries.lookupOrThrow(Registries.NOISE);
        long seed = salted.saltedSeed(worldSeed);
        NoiseGeneratorSettings noiseSettings = salted.generatorSettings().value();
        CultivationRealmPlan.Site site = CultivationRealmTerrain.plan(RandomState.create(noiseSettings, noises, seed).sampler()).site(0, 0);
        CultivationRealmPlan.Site restoredSite = CultivationRealmTerrain.plan(RandomState.create(noiseSettings, noises,
                restored.saltedSeed(worldSeed)).sampler()).site(0, 0);
        CultivationRealmPlan.Site otherSaltSite = CultivationRealmTerrain.plan(RandomState.create(noiseSettings, noises,
                otherSalt.saltedSeed(worldSeed)).sampler()).site(0, 0);
        CultivationRealmPlan.Site otherWorldSite = CultivationRealmTerrain.plan(RandomState.create(noiseSettings, noises,
                salted.saltedSeed(worldSeed + 1)).sampler()).site(0, 0);
        helper.assertTrue(site != null && site.equals(restoredSite), "Saved salt changed the continent plan");
        helper.assertTrue(!site.equals(otherSaltSite) && !site.equals(otherWorldSite),
                "Changing either the salt or the world seed must change the continent plan");
        helper.succeed();
    }

    public static void domainLimits(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        Codec<CultivationRealmChunkGenerator> codec = CultivationRealmChunkGenerator.CODEC.codec();
        Registry<NormalNoise.NoiseParameters> noises = registries.lookupOrThrow(Registries.NOISE);
        long seed = 41777L;
        JsonObject small = JsonParser.parseString("""
                {"settings": "sect:cultivation_realm", "continent_scale": 0.25, "min_domains": 1,
                 "max_domains": 1, "continent_spacing": 4096, "min_ocean_gap": 0}
                """).getAsJsonObject();
        CultivationRealmChunkGenerator dense = codec.parse(ops, small).getOrThrow();
        helper.assertTrue(small.equals(codec.encodeStart(ops, dense).getOrThrow()),
                "Continent spacing or domain limits were lost on save");
        CultivationRealmPlan densePlan = CultivationRealmTerrain.plan(RandomState.create(dense.generatorSettings().value(), noises, seed).sampler());
        CultivationRealmPlan.Site singleSite = densePlan.site(0, 0);
        helper.assertTrue(singleSite.domainCount() == 1
                        && densePlan.atlasThemes(singleSite).equals(List.of(CultivationRealmPlan.Theme.TEMPERATE)),
                "A continent with one domain must have ordinary mainland");

        small.addProperty("continent_spacing", 1048576);
        CultivationRealmChunkGenerator sparse = codec.parse(ops, small).getOrThrow();
        CultivationRealmPlan sparsePlan = CultivationRealmTerrain.plan(RandomState.create(sparse.generatorSettings().value(), noises, seed).sampler());
        CultivationRealmPlan.Site denseNeighbor = densePlan.nearestSite(0, 0, singleSite);
        CultivationRealmPlan.Site sparseNeighbor = sparsePlan.nearestSite(0, 0, singleSite);
        CultivationRealmPlan.Site sparseOrigin = sparsePlan.site(0, 0);
        helper.assertTrue(sparseOrigin.domainCount() == 1 && singleSite.centerX() == sparseOrigin.centerX()
                        && singleSite.centerZ() == sparseOrigin.centerZ() && denseNeighbor != null && sparseNeighbor != null
                        && Math.hypot(denseNeighbor.centerX(), denseNeighbor.centerZ()) < 50000
                        && Math.hypot(sparseNeighbor.centerX(), sparseNeighbor.centerZ()) > 500000
                        && !densePlan.atlasCacheSuffix().equals(sparsePlan.atlasCacheSuffix()),
                "Changing continent spacing did not move nearby continents or isolate the atlas cache");
        ContinentId remote = ContinentId.of(densePlan.nearestSite(5000000, 0, null));
        JsonElement encoded = ContinentId.CODEC.encodeStart(JsonOps.INSTANCE, remote).getOrThrow();
        helper.assertTrue(remote.x() > 458 && remote.equals(ContinentId.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow()),
                "The old continent grid limit prevented saving a bound item");

        CultivationRealmChunkGenerator large = codec.parse(ops, JsonParser.parseString("""
                {"settings": "sect:cultivation_realm", "continent_scale": 2, "min_domains": 100,
                 "max_domains": 100, "continent_spacing": 4096, "min_ocean_gap": 16384}
                """)).getOrThrow();
        CultivationRealmPlan largePlan = CultivationRealmTerrain.plan(RandomState.create(large.generatorSettings().value(), noises, seed).sampler());
        CultivationRealmPlan.Site largeSite = largePlan.site(0, 0);
        CultivationRealmPlan.Site neighbor = largePlan.nearestSite(0, 0, largeSite);
        helper.assertTrue(neighbor != null && Math.hypot(neighbor.centerX() - largeSite.centerX(),
                        neighbor.centerZ() - largeSite.centerZ()) >= neighbor.reach() + largeSite.reach() + 16384,
                "The small configured spacing overrode the minimum ocean gap");
        byte[] sheet = checkAtlas(helper, largePlan, largeSite);
        HashSet<Integer> domainIds = new HashSet<>();
        for (int i = 0; i < sheet.length; i += 2)
            if (sheet[i] >= ContinentCartography.FIRST_DOMAIN) domainIds.add((int) sheet[i]);
        List<CultivationRealmPlan.Theme> themes = largePlan.atlasThemes(largeSite);
        helper.assertTrue(largeSite.domainCount() == 100 && themes.size() == 100 && domainIds.size() == 100,
                "The 100-domain mainland or atlas lost a domain");
        HashMap<Integer, CultivationRealmPlan.Zone> forbidden = new HashMap<>();
        int width = ContinentCartography.WIDTH;
        for (int i = 0; i < sheet.length / 2; i++) {
            int domain = sheet[i * 2] - ContinentCartography.FIRST_DOMAIN;
            if (domain < 0 || themes.get(domain) != CultivationRealmPlan.Theme.FORBIDDEN) continue;
            int x = (int) largeSite.centerX() + ContinentCartography.offset(i % width, largeSite.reach());
            int z = (int) largeSite.centerZ() + ContinentCartography.offset(i / width, largeSite.reach());
            CultivationRealmPlan.Column column = largePlan.sample(x, z);
            if (!column.zone().isForbidden()) continue;
            CultivationRealmPlan.Zone previous = forbidden.putIfAbsent(column.domain(), column.zone());
            helper.assertTrue(previous == null || previous == column.zone(), "A forbidden domain changed biomes internally");
        }
        helper.assertTrue(forbidden.size() == themes.stream().filter(t -> t == CultivationRealmPlan.Theme.FORBIDDEN).count()
                        && new HashSet<>(forbidden.values()).size() == 5,
                "Forbidden lands did not use all five vanilla Nether biomes");
        AtlasNameRules rules = AtlasNaming.get(helper.getLevel()).rules();
        List<AtlasName> names = rules.domains(seed, Sect.id("cultivation"), ContinentId.of(largeSite), themes);
        helper.assertTrue(names.stream().map(name -> name.localized("zh_cn")).distinct().count() == 100
                        && names.stream().map(name -> name.localized("en_us")).distinct().count() == 100,
                "The 100-domain continent lost unique atlas names");
        helper.succeed();
    }

    public static void settings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        JsonObject definition = JsonParser.parseString("""
                {"settings": "sect:cultivation_realm", "continent_scale": 0.45, "county_road_max_distance": 1875,
                 "min_domains": 6, "max_domains": 8, "shallow_sea_width": 1200, "county_bridge_max_length": 72,
                 "island_shallow_sea_width": 164, "min_ocean_gap": 6500,
                 "domain_scale": 1.15, "plate_continent_influence": 0.2, "plate_domain_influence": 0.4,
                 "biomes": {"temperate_lowlands": "minecraft:meadow",
                  "shallow_sea": "minecraft:lukewarm_ocean", "endless_sea": "minecraft:lukewarm_ocean",
                  "forbidden_land": "minecraft:nether_wastes", "forbidden_warped_forest": "minecraft:warped_forest"}}
                """).getAsJsonObject();
        Codec<CultivationRealmChunkGenerator> codec = CultivationRealmChunkGenerator.CODEC.codec();
        CultivationRealmChunkGenerator generator = codec.parse(ops, definition).getOrThrow();
        generator.validate();
        JsonObject incompatible = definition.deepCopy();
        incompatible.addProperty("settings", "minecraft:overworld");
        helper.assertTrue(codec.parse(ops, incompatible).error().orElseThrow().message().contains("noise_router.continents"),
                "An incompatible noise router must fail before chunk generation");
        helper.assertTrue(generator.countyRoadMaxDistance() == 1875, "The configured county road range was lost");
        helper.assertTrue(generator.countyBridgeMaxLength() == 72, "The configured river bridge span was lost");
        helper.assertTrue(generator.getBiomeSource().biomeForZone(CultivationRealmPlan.Zone.FORBIDDEN_CRIMSON_FOREST).is(Biomes.NETHER_WASTES)
                        && generator.getBiomeSource().biomeForZone(CultivationRealmPlan.Zone.FORBIDDEN_WARPED_FOREST).is(Biomes.WARPED_FOREST),
                "Forbidden biome override did not apply with per-biome precedence");
        helper.assertTrue(generator.getBiomeSource().biomeForZone(CultivationRealmPlan.Zone.TEMPERATE_LOWLANDS).is(Biomes.MEADOW)
                        && generator.getBiomeSource().biomeForZone(CultivationRealmPlan.Zone.BAMBOO_VALLEY).is(Biomes.BAMBOO_JUNGLE),
                "The lowland data pack override must be independent of bamboo patches");
        helper.assertTrue(definition.equals(codec.encodeStart(ops, generator).getOrThrow()),
                "Generator lost its data-pack parameters or noise-settings reference on save");
        for (String invalid : new String[]{
                "{\"min_domains\": 10, \"max_domains\": 6}", "{\"continent_scale\": 2.1}",
                "{\"min_domains\": 0}", "{\"max_domains\": 101}",
                "{\"continent_spacing\": 4095}", "{\"continent_spacing\": 1048577}",
                "{\"domain_scale\": 0.49}", "{\"domain_scale\": 2.01}",
                "{\"plate_continent_influence\": -0.01}", "{\"plate_domain_influence\": 1.01}",
                "{\"county_road_max_distance\": -1}", "{\"county_road_max_distance\": 4097}",
                "{\"shallow_sea_width\": 0}", "{\"biomes\": {\"unknown_zone\": \"minecraft:ocean\"}}",
                "{\"biomes\": {\"endless_sea\": \"sect:missing_biome\"}}"}) {
            JsonObject fields = JsonParser.parseString(invalid).getAsJsonObject();
            fields.addProperty("settings", "sect:cultivation_realm");
            helper.assertTrue(codec.parse(ops, fields).error().isPresent(), "Invalid configuration was accepted: " + invalid);
        }
        JsonObject reference = definition.deepCopy();
        reference.remove("shallow_sea_width");
        CultivationRealmChunkGenerator narrow = codec.parse(ops, reference).getOrThrow();
        CultivationRealmChunkGenerator defaults = codec.parse(ops, JsonParser.parseString("""
                {"settings": "sect:cultivation_realm"}
                """)).getOrThrow();
        long seed = 41777;
        Registry<NormalNoise.NoiseParameters> noises = registries.lookupOrThrow(Registries.NOISE);
        RandomState random = RandomState.create(generator.generatorSettings().value(), noises, seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan narrowPlan = CultivationRealmTerrain.plan(RandomState.create(narrow.generatorSettings().value(), noises, seed).sampler());
        RandomState defaultRandom = RandomState.create(defaults.generatorSettings().value(), noises, seed);
        CultivationRealmPlan defaultPlan = CultivationRealmTerrain.plan(defaultRandom.sampler());
        CultivationRealmPlan.Site site = plan.site(0, 0);
        helper.assertTrue(site.reach() < defaultPlan.site(0, 0).reach() && site.equals(narrowPlan.site(0, 0)),
                "Size or sea width changed the wrong part of the continent envelope");
        helper.assertTrue(!plan.atlasCacheSuffix().equals(narrowPlan.atlasCacheSuffix())
                && defaultPlan.atlasCacheSuffix().isEmpty(), "Different geography can reuse a cached atlas");
        checkAtlas(helper, plan, site);

        ArrayList<CultivationRealmPlan.Site> sites = new ArrayList<>();
        HashSet<Integer> counts = new HashSet<>();
        for (int gz = -9; gz <= 9; gz++)
            for (int gx = -9; gx <= 9; gx++) {
                CultivationRealmPlan.Site other = plan.site(gx, gz);
                if (other == null) continue;
                counts.add(other.domainCount());
                for (CultivationRealmPlan.Site known : sites)
                    helper.assertTrue(Math.hypot(other.centerX() - known.centerX(), other.centerZ() - known.centerZ())
                            >= other.reach() + known.reach() + 6500, "Configured ocean gap was not reserved");
                sites.add(other);
            }
        helper.assertTrue(counts.equals(Set.of(6, 7, 8)), "Expected all configured domain counts: " + counts);
        helper.assertTrue(plan.atlasThemes(site).size() == site.domainCount(), "Atlas lost a configured domain");

        int shelfX = 0, shelfZ = 0;
        boolean found = false;
        for (int z = -site.reach(); z <= site.reach() && !found; z += 64) {
            for (int x = -site.reach(); x <= site.reach(); x += 64) {
                int bx = x & ~3, bz = z & ~3;
                if (plan.sample(bx, bz).zone() != CultivationRealmPlan.Zone.SHALLOW_SEA
                        || narrowPlan.sample(bx, bz).zone() != CultivationRealmPlan.Zone.FAR_SEA) continue;
                shelfX = bx;
                shelfZ = bz;
                found = true;
                break;
            }
        }
        helper.assertTrue(found, "Wider shallow sea never reached previously deep water");
        CultivationRealmPlan.Column shelf = plan.sample(shelfX, shelfZ);
        Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(shelfX), -12, QuartPos.fromBlock(shelfZ), random.sampler());
        helper.assertTrue(biome.unwrapKey().orElseThrow().identifier().equals(Identifier.withDefaultNamespace("lukewarm_ocean")),
                "Configured biome did not reach the biome source");
        double preliminary = random.router().preliminarySurfaceLevel().compute(new DensityFunction.SinglePointContext(shelfX, 0, shelfZ));
        int floor = generator.getBaseHeight(shelfX, shelfZ, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1;
        helper.assertTrue(preliminary == shelf.floor() - 8 && Math.abs(floor - shelf.floor()) <= 1,
                "Preliminary surface or final density used a different continent plan");

        CultivationSiting siting = new CultivationSiting(1, 0, 2, 3);
        boolean foundSitingChange = false;
        for (int x = 0; x < defaultPlan.site(0, 0).reach() / 16; x += 8) {
            ChunkPos root = new ChunkPos(x, 0);
            Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                    level.getStructureManager(), seed, root, level, biomeHolder -> true);
            Structure.GenerationContext defaultContext = new Structure.GenerationContext(registries, defaults, defaults.getBiomeSource(), defaultRandom,
                    level.getStructureManager(), seed, root, level, biomeHolder -> true);
            if (plan.domainCenterAt(root.getMiddleBlockX(), root.getMiddleBlockZ()) == null
                    && siting.allows(defaultContext, root)) {
                helper.assertTrue(!siting.allows(context, root), "Sect siting consulted default geography");
                foundSitingChange = true;
                break;
            }
        }
        helper.assertTrue(foundSitingChange, "No dry reference start outside the smaller continent");

        JsonElement largeDefinition = JsonParser.parseString("""
                {"settings": "sect:cultivation_realm", "continent_scale": 2.0,
                 "min_domains": 40, "max_domains": 40, "min_ocean_gap": 16384}
                """);
        CultivationRealmChunkGenerator largest = codec.parse(ops, largeDefinition).getOrThrow();
        CultivationRealmPlan largePlan = CultivationRealmTerrain.plan(RandomState.create(largest.generatorSettings().value(), noises, seed).sampler());
        CultivationRealmPlan.Site largeSite = largePlan.site(0, 0);
        helper.assertTrue(largeSite.domainCount() == 40 && largeSite.reach() > CultivationRealmPlan.SPACING,
                "Fixed domain count or maximum scale was discarded");
        int edgeX = (int) largeSite.centerX() + largeSite.reach() - 1, edgeZ = (int) largeSite.centerZ();
        helper.assertTrue(largeSite.equals(largePlan.siteAt(edgeX, edgeZ)),
                "Enlarged continent envelope was clipped at the old cell width");
        Sect.LOGGER.info("Custom cultivation shelf at ({}, {}) with floor Y={}, {} domains, atlas reach {}",
                shelfX, shelfZ, floor, site.domainCount(), site.reach());
        helper.succeed();
    }

    public static void plateScaling(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        Registry<NormalNoise.NoiseParameters> noises = registries.lookupOrThrow(Registries.NOISE);
        JsonObject fields = JsonParser.parseString("""
                {"settings": "sect:cultivation_realm", "continent_spacing": 131072, "domain_scale": 1,
                 "min_domains": 4, "max_domains": 20, "plate_continent_influence": 0, "plate_domain_influence": 0}
                """).getAsJsonObject();
        CultivationRealmPlan baseline = configuredPlan(fields, ops, noises);
        fields.addProperty("plate_continent_influence", 1);
        CultivationRealmPlan continentSized = configuredPlan(fields, ops, noises);
        fields.addProperty("plate_continent_influence", 0);
        fields.addProperty("plate_domain_influence", 1);
        CultivationRealmPlan domainCounted = configuredPlan(fields, ops, noises);

        // Estimate Voronoi area independently by counting nearest-center samples around interior plates.
        int step = 16000;
        Map<CultivationRealmPlan.Site, Integer> samples = new HashMap<>();
        for (int z = -2000000; z <= 2000000; z += step)
            for (int x = -2000000; x <= 2000000; x += step)
                samples.merge(baseline.plateAt(x, z), 1, Integer::sum);
        boolean grew = false, shrank = false;
        double referenceArea = Math.PI * 131072 * 131072;
        for (Map.Entry<CultivationRealmPlan.Site, Integer> entry : samples.entrySet()) {
            CultivationRealmPlan.Site site = entry.getKey();
            if (Math.abs(site.centerX()) > 1500000 || Math.abs(site.centerZ()) > 1500000) continue;
            CultivationRealmPlan.Site land = continentSized.site(site.gridX(), site.gridZ());
            CultivationRealmPlan.Site count = domainCounted.site(site.gridX(), site.gridZ());
            helper.assertTrue(land.centerX() == site.centerX() && land.centerZ() == site.centerZ()
                    && count.centerX() == site.centerX() && count.centerZ() == site.centerZ()
                    && land.domainCount() == site.domainCount(), "Plate influence moved centers or changed the wrong setting");
            double area = entry.getValue() * step * (double) step;
            if (area > 1.15 * referenceArea && site.domainCount() < 20) {
                helper.assertTrue(land.landScale() > site.landScale() && count.domainCount() > site.domainCount(),
                        "A wide plate must tend to grow the mainland and add domains");
                grew = true;
            } else if (area < 0.85 * referenceArea && site.domainCount() > 4) {
                helper.assertTrue(land.landScale() < site.landScale() && count.domainCount() < site.domainCount(),
                        "A narrow plate must tend to shrink the mainland and remove domains");
                shrank = true;
            }
        }
        helper.assertTrue(grew && shrank, "Expected both wide and narrow plates, found wide=" + grew + ", narrow=" + shrank);

        fields.addProperty("plate_domain_influence", 0);
        fields.addProperty("min_domains", 8);
        fields.addProperty("max_domains", 8);
        CultivationRealmPlan ordinaryDomains = configuredPlan(fields, ops, noises);
        fields.addProperty("domain_scale", 1.5);
        CultivationRealmPlan largerDomains = configuredPlan(fields, ops, noises);
        CultivationRealmPlan.Site origin = ordinaryDomains.site(0, 0);
        int x = (int) origin.centerX(), z = (int) origin.centerZ();
        helper.assertTrue(largerDomains.site(0, 0).domainCount() == 8
                        && largerDomains.domainCenterAt(x, z).radius() > 1.4 * ordinaryDomains.domainCenterAt(x, z).radius()
                        && !largerDomains.atlasCacheSuffix().equals(ordinaryDomains.atlasCacheSuffix()),
                "Domain scale must enlarge actual domain area while honoring a fixed count and isolating its atlas");
        helper.succeed();
    }

    private static CultivationRealmPlan configuredPlan(JsonObject fields, RegistryOps<JsonElement> ops,
                                                       Registry<NormalNoise.NoiseParameters> noises) {
        CultivationRealmChunkGenerator generator = CultivationRealmChunkGenerator.CODEC.codec().parse(ops, fields).getOrThrow();
        return CultivationRealmTerrain.plan(RandomState.create(generator.generatorSettings().value(), noises, 41777).sampler());
    }

    public static void grotto(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos entry = helper.absolutePos(new BlockPos(16, 9, 14));
        for (BlockPos pos : BlockPos.betweenClosed(entry.offset(-12, -7, -12), entry.offset(12, 2, 12))) {
            int dy = pos.getY() - entry.getY();
            Block block = dy < -1 ? Blocks.STONE : dy == -1 ? Blocks.GRASS_BLOCK : Blocks.AIR;
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        ConfiguredFeature<?, ? extends Feature<?>> feature = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
                .getOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Sect.id("blessed_grotto"))).value();
        helper.assertTrue(feature.place(level, level.getChunkSource().getGenerator(), RandomSource.create(7), entry),
                "A grass-covered stone hill should admit a grotto");
        int spring = 0, blossom = 0;
        for (BlockPos pos : BlockPos.betweenClosed(entry.offset(-12, -6, -12), entry.offset(12, 0, 12))) {
            BlockState block = level.getBlockState(pos);
            if (block.is(Blocks.WATER)) spring++;
            if (block.is(Blocks.SPORE_BLOSSOM)) blossom++;
        }
        helper.assertTrue(spring == 9 && blossom == 1, "Missing grotto spring or ceiling blossom");
        helper.succeed();
    }

    static CultivationRealmChunkGenerator defaultGenerator(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        // The vanilla GameTest server drops datapack dimensions when baking its flat test preset.
        ResourceManager resources = level.getServer().getResourceManager();
        try (BufferedReader reader = resources.openAsReader(Sect.id("dimension/cultivation.json"))) {
            LevelStem stem = LevelStem.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), JsonParser.parseReader(reader)).getOrThrow();
            return (CultivationRealmChunkGenerator) stem.generator();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void relief(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        Registry<NormalNoise.NoiseParameters> noises = level.registryAccess().lookupOrThrow(Registries.NOISE);
        RandomState random = RandomState.create(generator.generatorSettings().value(), noises, 41777);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        int shaped = 0, hollow = 0, overhangs = 0, highest = 0, lowest = 320;
        for (int z = 208; z < 368; z += 8)
            for (int x = 304; x < 464; x += 8) {
                NoiseColumn profile = generator.getBaseColumn(x, z, level, random);
                int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1;
                double baseline = plan.sample(x, z).floor();
                highest = Math.max(highest, floor);
                lowest = Math.min(lowest, floor);
                if (Math.abs(floor - baseline) > 3) shaped++;
                for (int y = -40; y < Math.min(floor - 20, baseline - 25); y += 3) {
                    if (profile.getBlock(y).isAir()) {
                        hollow++;
                        break;
                    }
                }
                for (int y = floor - 18; y < floor - 2; y++) {
                    if (profile.getBlock(y).isAir() && profile.getBlock(y + 2).isAir()
                            && profile.getBlock(y + 3).blocksMotion()) {
                        overhangs++;
                        break;
                    }
                }
            }
        Sect.LOGGER.info("Cultivation relief: surface Y={}–{}, {} shaped columns, {} with caves, {} with near-surface cavities",
                lowest, highest, shaped, hollow, overhangs);
        helper.assertTrue(highest - lowest >= 30 && shaped >= 60 && overhangs > 0,
                "Expected eroded spurs and hollow rock above the planned slope");
        helper.assertTrue(hollow >= 12, "Expected dry noise caves beneath the mountain");

        // Transects across the eastern, western and northwestern secondary ranges.
        record Ridge(int x, int z, int dx, int dz) {
        }
        for (Ridge crest : List.of(new Ridge(11773, 3508, 752, 544), new Ridge(-7594, -2320, -101, 842),
                new Ridge(-7150, 9126, -206, 704))) {
            int x = crest.x, z = crest.z;
            int summit = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random);
            Set<Integer> left = new HashSet<>(), right = new HashSet<>();
            for (double scale = 1; scale <= 2.5; scale += .25) {
                int dx = (int) Math.round(crest.dx * scale), dz = (int) Math.round(crest.dz * scale);
                CultivationRealmPlan.Column west = plan.sample(x - dx, z - dz), east = plan.sample(x + dx, z + dz);
                if (west.domain() >= 0 && west.waterLevel() == 0 && summit > west.floor() + 40) left.add(west.domain());
                if (east.domain() >= 0 && east.waterLevel() == 0 && summit > east.floor() + 40) right.add(east.domain());
            }
            helper.assertTrue(left.stream().anyMatch(a -> right.stream().anyMatch(b -> !a.equals(b))),
                    "Expected a raised divide between two dry foothills at " + crest);
        }
        // A local lowland hill should descend in all four directions within 200 blocks.
        int hillX = -6110, hillZ = 5291;
        double hill = plan.sample(hillX, hillZ).floor();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            CultivationRealmPlan.Column foot = plan.sample(hillX + d.getStepX() * 195, hillZ + d.getStepZ() * 195);
            helper.assertTrue(foot.waterLevel() == 0 && hill > foot.floor() + 16 && hill < 150,
                    "Missing lowland hill slope towards " + d);
        }

        ChunkPos root = new ChunkPos(1035, 154);
        Holder<Structure> medium = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("medium")));
        StructureStart start = medium.value().generate(medium, ContinentId.DEFAULT_DIMENSION, level.registryAccess(), generator,
                generator.getBiomeSource(), random, level.getStructureManager(), 41777, root, 0, level, medium.value().biomes()::contains);
        helper.assertTrue(start.isValid() && start.getPieces().size() >= 20,
                "Expected a complete medium sect to fit the reference lowland at " + root);
        helper.succeed();
    }

    public static void lakeWater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = 41777;
        RandomState random = RandomState.create(generator.generatorSettings().value(), level.registryAccess().lookupOrThrow(Registries.NOISE), seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        int lakeLevel = CultivationRealmPlan.INLAND_LAKE_LEVEL;
        int lakeX = -195112, lakeZ = -253160;
        Structure.GenerationContext context = new Structure.GenerationContext(level.registryAccess(), generator,
                generator.getBiomeSource(), random, level.getStructureManager(), seed, ChunkPos.containing(new BlockPos(lakeX, 0, lakeZ)),
                level, _ -> true);
        SectTerrain.Ground ground = SectTerrain.ground(context);

        for (int x = lakeX - 16; x <= lakeX + 16; x++) {
            helper.assertTrue(ground.at(x, lakeZ) == lakeLevel - 1 && ground.waterDepth(x, lakeZ) >= 7,
                    "Lake water changed across a chunk boundary at " + x);
        }
        int shoreZ = -254032;
        NoiseColumn column = generator.getBaseColumn(lakeX, shoreZ, level, random);
        helper.assertTrue(ground.waterDepth(lakeX, shoreZ) > 0
                        && column.getBlock(lakeLevel - 1).is(Blocks.WATER) && column.getBlock(lakeLevel).isAir(),
                "Shallow lake water was missing");
        int bankZ = shoreZ;
        while (bankZ > shoreZ - 192 && plan.mainlandAt(lakeX, bankZ) == null) bankZ--;
        CultivationRealmPlan.WaterColumn bank = plan.lakeColumnAt(lakeX, bankZ);
        helper.assertTrue(plan.mainlandAt(lakeX, bankZ) != null && bank != null && !bank.wet()
                        && ground.solidAt(lakeX, bankZ) >= lakeLevel - 1 && ground.waterDepth(lakeX, bankZ + 1) > 0,
                "Expected the lake to meet a dry bank at the mainland shoreline");
        int seaSurface = generator.getBaseHeight(-3528, -6600, Heightmap.Types.WORLD_SURFACE_WG, level, random);
        helper.assertTrue(seaSurface == CultivationRealmPlan.SEA, "Open sea inherited the inland water level");

        for (BlockPos pond : List.of(new BlockPos(-2549, 76, 1915), new BlockPos(2625, 78, -843))) {
            for (int x = pond.getX() - 18; x <= pond.getX() + 18; x++) {
                CultivationRealmPlan.WaterColumn water = plan.lakeColumnAt(x, pond.getZ());
                helper.assertTrue(water != null && water.wet() && water.level() == pond.getY() + 1
                                && ground.at(x, pond.getZ()) == pond.getY() && ground.waterDepth(x, pond.getZ()) >= 3,
                        "Small lake changed water level or dried out at " + x + ", " + pond.getZ());
            }
        }
        int pondRimZ = -843;
        while (pondRimZ > -1080) {
            CultivationRealmPlan.WaterColumn pondColumn = plan.lakeColumnAt(2625, pondRimZ);
            if (pondColumn == null || !pondColumn.wet()) break;
            pondRimZ--;
        }
        CultivationRealmPlan.WaterColumn pondRim = plan.lakeColumnAt(2625, pondRimZ);
        helper.assertTrue(pondRim != null && !pondRim.wet() && ground.solidAt(2625, pondRimZ) >= pondRim.level() - 1
                        && ground.waterDepth(2625, pondRimZ + 1) >= 1,
                "The small lake did not reach its dry inner rim");
        helper.succeed();
    }

    public static void lakeShore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                level.registryAccess().lookupOrThrow(Registries.NOISE), 7675972465229956719L);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        int z = 122, surface = CultivationRealmPlan.INLAND_LAKE_LEVEL - 1;
        // The reported sand strip lay between the former water's edge and the actual land boundary.
        for (int x = -2860; x <= -2806; x++) {
            CultivationRealmPlan.WaterColumn water = plan.lakeColumnAt(x, z);
            NoiseColumn column = generator.getBaseColumn(x, z, level, random);
            helper.assertTrue(plan.mainlandAt(x, z) == null && water != null && water.wet()
                            && column.getBlock(surface).is(Blocks.WATER) && column.getBlock(surface + 1).isAir(),
                    "Dry lake floor inside the mainland boundary at " + x + ", " + z);
        }
        for (int x = -2805; x <= -2796; x++) {
            CultivationRealmPlan.WaterColumn bank = plan.lakeColumnAt(x, z);
            BlockState block = generator.getBaseColumn(x, z, level, random).getBlock(surface);
            helper.assertTrue(plan.mainlandAt(x, z) != null && (bank == null || !bank.wet())
                            && block.isSolid() && block.getFluidState().isEmpty(),
                    "The lake leaked over its dry shoreline at " + x + ", " + z);
        }
        helper.succeed();
    }

    @SuppressWarnings("deprecation")
    public static void waterBiomes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RegistryAccess registries = level.registryAccess();
        long seed = 41777;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmBiomeSource source = generator.getBiomeSource();
        Holder<Biome> coastal = source.biomeForZone(CultivationRealmPlan.Zone.SHALLOW_SEA);
        Holder<Biome> deep = source.biomeForZone(CultivationRealmPlan.Zone.DEEP_SHELF);
        Holder<Biome> frozen = source.biomeForZone(CultivationRealmPlan.Zone.FROZEN_SEA);
        Holder<Biome> far = source.biomeForZone(CultivationRealmPlan.Zone.FAR_SEA);
        Holder<Biome> endless = source.biomeForZone(CultivationRealmPlan.Zone.ENDLESS_SEA);
        helper.assertTrue(coastal.is(Biomes.WARM_OCEAN) && coastal.is(BiomeTags.IS_OCEAN)
                        && deep.is(Biomes.DEEP_OCEAN) && deep.is(BiomeTags.IS_DEEP_OCEAN)
                        && frozen.is(Biomes.FROZEN_OCEAN) && frozen.is(BiomeTags.IS_OCEAN)
                        && far.is(Sect.id("far_sea")) && far.is(BiomeTags.IS_DEEP_OCEAN)
                        && endless.is(Sect.id("endless_sea")) && endless.is(BiomeTags.IS_OCEAN) && !endless.is(BiomeTags.IS_DEEP_OCEAN),
                "The shelf must use three vanilla ocean biomes before the far and endless seas");
        helper.assertTrue(registries.lookupOrThrow(Registries.BIOME).get(Sect.id("shallow_sea")).isEmpty(),
                "The custom coastal biome must be gone");
        ResourceKey<ConfiguredWorldCarver<?>> oceanCarver = ResourceKey.create(Registries.CONFIGURED_CARVER, Sect.id("cultivation_realm/ocean_chamber"));
        for (Holder<Biome> biome : List.of(coastal, deep, frozen, far, endless))
            helper.assertTrue(StreamSupport.stream(generator.getBiomeGenerationSettings(biome).getCarvers().spliterator(), false)
                            .map(Holder::unwrapKey).toList().equals(List.of(Optional.of(oceanCarver))),
                    "Each sea biome must use the flooded ocean chamber carver in the cultivation generator");
        for (Holder<Biome> biome : List.of(coastal, deep, frozen))
            helper.assertTrue(!generator.getBiomeGenerationSettings(biome).getCarvers().equals(biome.value().getGenerationSettings().getCarvers())
                            && generator.getBiomeGenerationSettings(biome).features().equals(biome.value().getGenerationSettings().features()),
                    "The vanilla ocean must keep its original features and carvers outside the cultivation generator");
        Registry<PlacedFeature> features = registries.lookupOrThrow(Registries.PLACED_FEATURE);
        helper.assertTrue(generator.getBiomeGenerationSettings(deep).hasFeature(features.getOrThrow(AquaticPlacements.SEAGRASS_DEEP).value())
                        && generator.getBiomeGenerationSettings(deep).hasFeature(features.getOrThrow(AquaticPlacements.KELP_COLD).value()),
                "Deep shelf must use the vanilla deep ocean seagrass and kelp");
        for (String plant : List.of("abyssal_seagrass", "abyssal_kelp")) {
            Holder.Reference<PlacedFeature> placement = features.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Sect.id("cultivation_realm/" + plant)));
            helper.assertTrue(generator.getBiomeGenerationSettings(endless).hasFeature(placement.value()),
                    "Endless sea is missing the placed feature " + plant);
        }

        helper.assertTrue(source.biomeForZone(CultivationRealmPlan.Zone.FROZEN_RIVER).is(Biomes.FROZEN_RIVER),
                "Freshwater in frozen domains must use vanilla frozen river");
        record Freshwater(int x, int z, boolean lake, ResourceKey<Biome> biome) {
        }
        for (Freshwater water : List.of(new Freshwater(-195112, -253160, true, Biomes.RIVER),
                new Freshwater(2624, -844, true, Biomes.RIVER), new Freshwater(3064, 4380, false, Biomes.RIVER),
                new Freshwater(216428, -608144, true, Biomes.FROZEN_RIVER),
                new Freshwater(17260, 588, true, Biomes.FROZEN_RIVER))) {
            CultivationRealmPlan.Column column = plan.sample(water.x(), water.z());
            int y = QuartPos.fromBlock(column.waterLevel() - 1);
            Holder<Biome> biome = source.getNoiseBiome(QuartPos.fromBlock(water.x()), y, QuartPos.fromBlock(water.z()), random.sampler());
            helper.assertTrue(column.waterLevel() > 0 && !column.ocean() && column.inlandLake() == water.lake() && biome.is(water.biome()),
                    "Unexpected freshwater biome at " + water.x() + ", " + water.z() + ". Expected " + water.biome().identifier());
        }
        for (BlockPos shore : List.of(new BlockPos(216428, 65, -608168), new BlockPos(216584, 67, -608144),
                new BlockPos(216428, 66, -608072), new BlockPos(216420, 66, -608144))) {
            CultivationRealmPlan.Column column = plan.sample(shore.getX(), shore.getZ());
            Holder<Biome> biome = source.getNoiseBiome(QuartPos.fromBlock(shore.getX()), QuartPos.fromBlock(shore.getY()),
                    QuartPos.fromBlock(shore.getZ()), random.sampler());
            helper.assertTrue(column.theme() == CultivationRealmPlan.Theme.FROZEN && column.waterLevel() == 0
                            && biome.is(Biomes.SNOWY_BEACH),
                    "The dry shore of a frozen lake must use snowy beach at " + shore);
        }

        RandomState ice = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), 531);
        int iceX = 6492, iceZ = -4964;
        CultivationRealmPlan.Column frozenChannel = CultivationRealmTerrain.plan(ice.sampler()).sample(iceX, iceZ);
        helper.assertTrue(frozenChannel.riverLevel() > 0 && source.getNoiseBiome(QuartPos.fromBlock(iceX),
                        QuartPos.fromBlock(frozenChannel.riverLevel() - 1), QuartPos.fromBlock(iceZ), ice.sampler()).is(Biomes.FROZEN_RIVER),
                "A D8 channel in a frozen domain must use frozen river");
        helper.assertTrue(plan.sample(10401, 14091).theme() == CultivationRealmPlan.Theme.FROZEN,
                "The reference shelf must adjoin a frozen domain");
        for (int x : new int[]{10296, 10368, 10384})
            checkOceanColumn(helper, generator, random, plan, new BlockPos(x, 0, 14092), frozen);
        checkOceanColumn(helper, generator, random, plan, new BlockPos(-112, 0, 15120), deep);

        int shelfSamples = 0;
        for (int z = 14712; z <= 14776; z += 8) {
            BlockPos point = new BlockPos(-112, 0, z);
            int floor = checkOceanColumn(helper, generator, random, plan, point, coastal);
            if (floor >= 30 && floor <= 50) shelfSamples++;
            helper.assertTrue(floor >= 30 && floor <= 61, "Coastal shelf height is out of range at " + point + ": " + floor);
        }
        helper.assertTrue(shelfSamples >= 4, "The coastal transect must reach the main shelf below Y=50");
        int previous = checkOceanColumn(helper, generator, random, plan, new BlockPos(-112, 0, 14776), coastal);
        IntSummaryStatistics farFloor = new IntSummaryStatistics();
        int firstFar = 0, firstEndless = 0;
        for (int z = 14777; z <= 24000; z++) {
            CultivationRealmPlan.Column column = plan.sample(-112, z);
            if (!column.ocean()) break;
            int floor = Objects.requireNonNull(plan.waterColumnAt(-112, z)).bottom() - 1;
            helper.assertTrue(Math.abs(previous - floor) <= 3, "The coastal shelf ends abruptly at Z=" + z + ": " + previous + " to " + floor);
            previous = floor;
            if (column.zone() == CultivationRealmPlan.Zone.FAR_SEA) {
                if (firstFar == 0) firstFar = z;
                if (z % 32 == 0 && floor >= 4 && floor <= 17)
                    farFloor.accept(checkOceanColumn(helper, generator, random, plan, new BlockPos(-112, 0, z), far));
            } else if (column.zone() == CultivationRealmPlan.Zone.ENDLESS_SEA && firstEndless == 0) {
                firstEndless = z;
            }
            if (firstEndless > 0 && floor <= -28) break;
        }
        helper.assertTrue(firstFar - 14776 > 320 && firstEndless - firstFar > 512 && farFloor.getCount() >= 4
                        && Math.abs(farFloor.getAverage() - 10) <= 4 && previous <= -28,
                "Expected a wide shelf and a far sea basin before the abyss: " + firstFar + ", " + firstEndless + ", " + farFloor);

        CultivationRealmPlan.Site origin = Objects.requireNonNull(plan.site(0, 0));
        int abyssZ = ((int) origin.centerZ() - origin.reach() - 512) & ~3;
        IntSummaryStatistics abyss = new IntSummaryStatistics();
        for (int dz = -96; dz <= 96; dz += 32)
            for (int dx = -96; dx <= 96; dx += 32)
                abyss.accept(checkOceanColumn(helper, generator, random, plan, new BlockPos(-112 + dx, 0, abyssZ + dz), endless));
        helper.assertTrue(abyss.getMin() >= -38 && abyss.getMax() <= -26 && Math.abs(abyss.getAverage() + 32) <= 4,
                "The endless sea needs a gently varying seabed around Y=-32: " + abyss);
        ConfiguredWorldCarver<?> carver = registries.lookupOrThrow(Registries.CONFIGURED_CARVER).getOrThrow(oceanCarver).value();
        checkOceanChambers(helper, generator, random, plan, carver, seed,
                List.of(new BlockPos(-112, 0, 14776), new BlockPos(-112, 0, 17584), new BlockPos(-112, 0, abyssZ)));
        checkEndlessSeaStructures(helper, generator, random, plan, seed, abyssZ);
        Sect.LOGGER.info("Coastal shelf samples at Y=30–50: {}/9. Far sea starts at Z={}, floor={}. Endless sea starts at Z={}, floor={}",
                shelfSamples, firstFar, farFloor, firstEndless, abyss);
        helper.succeed();
    }

    private static void checkOceanChambers(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random,
                                           CultivationRealmPlan plan, ConfiguredWorldCarver<?> carver, long seed,
                                           List<BlockPos> samples) {
        ServerLevel level = helper.getLevel();
        PalettedContainerFactory containers = PalettedContainerFactory.create(level.registryAccess());
        StructureManager empty = emptyStructureManager(level, seed);
        for (BlockPos sample : samples) {
            ChunkPos source = ChunkPos.containing(sample);
            Set<BlockPos> carved = new HashSet<>();
            for (int dz = -1; dz <= 1; dz++)
                for (int dx = -1; dx <= 1; dx++) {
                    ChunkPos pos = new ChunkPos(source.x() + dx, source.z() + dz);
                    ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, level, containers, null);
                    generator.fillFromNoise(Blender.empty(), random, empty, chunk).join();
                    NoiseChunk noise = chunk.getOrCreateNoiseChunk(_ -> {
                        throw new IllegalStateException("Missing chunk noise");
                    });
                    CarvingContext context = new CarvingContext(generator, level.registryAccess(), chunk, noise, random,
                            generator.generatorSettings().value().surfaceRule());
                    CarvingMask mask = chunk.getOrCreateCarvingMask();
                    carver.carve(context, chunk, level::getBiome, RandomSource.create(724), noise.aquifer(), source, mask);
                    for (BlockPos block : mask.stream(pos).toList()) {
                        CultivationRealmPlan.WaterColumn water = Objects.requireNonNull(plan.waterColumnAt(block.getX(), block.getZ()));
                        helper.assertTrue(water.ocean() && block.getY() < water.bottom() - CultivationRealmPlan.OCEAN_BED_COVER
                                        && chunk.getBlockState(block).is(Blocks.WATER)
                                        && chunk.getBlockState(block.atY(water.bottom() - 1)).isSolid(),
                                "An ocean chamber must stay flooded beneath the ocean floor at " + block);
                        carved.add(block);
                    }
                }
            helper.assertTrue(carved.stream().anyMatch(block ->
                            (block.getX() & 15) == 15 && carved.contains(block.east()) || (block.getZ() & 15) == 15 && carved.contains(block.south())),
                    "The chamber must continue across a chunk seam near " + sample);
        }
    }

    private static void checkEndlessSeaStructures(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random,
                                                  CultivationRealmPlan plan, long seed, int abyssZ) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        Holder.Reference<Structure> mineshaft = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("mineshaft")));
        StructurePlacement placement = state.getPlacementsForStructure(mineshaft).getFirst();
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        for (int dz = 0; dz < 32; dz++)
            for (int x = -32; x <= 32; x++) {
                ChunkPos pos = new ChunkPos(x, (abyssZ >> 4) - dz);
                if (!placement.isStructureChunk(state, pos.x(), pos.z()) || !plan.isEndlessSea(pos.getMiddleBlockX(), pos.getMiddleBlockZ()))
                    continue;
                ProtoChunk proto = new ProtoChunk(pos, UpgradeData.EMPTY, level, containers, null);
                StructureStart otherwise = mineshaft.value().generate(mineshaft, ContinentId.DEFAULT_DIMENSION, registries, generator,
                        generator.getBiomeSource(), random, level.getStructureManager(), seed, pos, 0, level, mineshaft.value().biomes()::contains);
                if (!otherwise.isValid()) continue;
                generator.createStructures(registries, state, manager, proto, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
                helper.assertTrue(proto.getAllStarts().isEmpty() && !CultivationSiting.permitsNaturalStructure(seed, pos, plan),
                        "Endless sea must block a valid vanilla structure placement at " + pos);
                return;
            }
        helper.fail("Could not find a valid vanilla mineshaft placement to test the endless sea exclusion");
    }

    private static int checkOceanColumn(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random,
                                        CultivationRealmPlan plan, BlockPos point, Holder<Biome> expected) {
        int x = point.getX(), z = point.getZ();
        Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), -8, QuartPos.fromBlock(z), random.sampler());
        CultivationRealmPlan.WaterColumn water = Objects.requireNonNull(plan.waterColumnAt(x, z));
        NoiseColumn blocks = generator.getBaseColumn(x, z, helper.getLevel(), random);
        helper.assertTrue(biome.equals(expected) && water.level() == CultivationRealmPlan.SEA
                        && blocks.getBlock(water.bottom() - 1).isSolid() && blocks.getBlock(water.level()).isAir(),
                "Expected the correct ocean biome and a solid seabed at " + point);
        for (int y = water.bottom(); y < water.level(); y++)
            helper.assertTrue(blocks.getBlock(y).is(Blocks.WATER), "Broken ocean water column at " + point.atY(y));
        return water.bottom() - 1;
    }

    public static void estuary(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                level.registryAccess().lookupOrThrow(Registries.NOISE), 6956860920541050798L);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        int sea = CultivationRealmPlan.SEA;
        // Three separate catchments reach different stretches of coast on this continent.
        record Mouth(int x, int z, int dx, int dz) {
        }
        for (Mouth mouth : List.of(new Mouth(-1451, -4580, 0, -1), new Mouth(661, 11914, 0, 1),
                new Mouth(2671, 5418, 1, 0))) {
            int previousDepth = 0;
            for (int along = -12; along <= 176; along++) {
                int x = mouth.x + along * mouth.dx, z = mouth.z + along * mouth.dz;
                CultivationRealmPlan.WaterColumn water = plan.waterColumnAt(x, z);
                int minimumDepth = along <= 24 ? 11 : 9;
                helper.assertTrue(water != null && water.wet() && water.level() == sea && sea - water.bottom() >= minimumDepth,
                        "Shallow sill or changed water level at " + x + ", " + z);
                int depth = sea - water.bottom();
                helper.assertTrue(previousDepth == 0 || Math.abs(depth - previousDepth) <= 1,
                        "The river and shelf should meet without a ledge at " + x + ", " + z);
                previousDepth = depth;
                if (along > 64 && along % 8 != 0) continue;
                NoiseColumn blocks = generator.getBaseColumn(x, z, level, random);
                helper.assertTrue(blocks.getBlock(sea).isAir() && blocks.getBlock(water.bottom() - 1).isSolid(),
                        "The generated estuary must have an open surface and solid bed at " + x + ", " + z);
                for (int y = water.bottom(); y < sea; y++)
                    helper.assertTrue(blocks.getBlock(y).is(Blocks.WATER), "Interrupted estuary at " + x + ", " + y + ", " + z);
            }
            helper.assertTrue(plan.sample(mouth.x - 12 * mouth.dx, mouth.z - 12 * mouth.dz).riverLevel() == sea
                            && plan.sample(mouth.x + 12 * mouth.dx, mouth.z + 12 * mouth.dz).ocean(),
                    "The mapped river must reach the open sea at " + mouth);
        }
        RandomState lakeSeed = RandomState.create(generator.generatorSettings().value(),
                level.registryAccess().lookupOrThrow(Registries.NOISE), 17);
        CultivationRealmPlan lakePlan = CultivationRealmTerrain.plan(lakeSeed.sampler());
        CultivationRealmPlan.Column upstream = lakePlan.sample(5397, -2643);
        CultivationRealmPlan.Column lake = lakePlan.sample(5421, -2643);
        helper.assertTrue(upstream.riverLevel() == CultivationRealmPlan.INLAND_LAKE_LEVEL && lake.inlandLake()
                        && upstream.riverLevel() == lake.lakeLevel(),
                "The river must meet the receiving lake at its own water level");
        for (int side : new int[]{-1, 1}) {
            int z = -4644, last = plan.waterColumnAt(-1451, z).bottom();
            for (int dx = 1; dx <= 52; dx++) {
                int x = -1451 + dx * side;
                CultivationRealmPlan.WaterColumn flank = plan.waterColumnAt(x, z);
                helper.assertTrue(flank != null && flank.wet() && Math.abs(flank.bottom() - last) <= 1,
                        "The estuary must blend sideways into the shelf at " + x);
                last = flank.bottom();
            }
        }
        helper.succeed();
    }

    public static void tributaries(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(), level.registryAccess().lookupOrThrow(Registries.NOISE), 41777);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = Objects.requireNonNull(plan.site(0, 0));
        byte[] chart = plan.drawAtlas(site);
        double scale = ContinentCartography.WIDTH / (2.0 * site.reach());
        // Follow a 3,918-block tributary from its headwaters to the shared D8 confluence.
        int upstreamLevel = plan.sample(10258, -1365).lakeLevel();
        for (BlockPos point : List.of(new BlockPos(9809, 0, -1373), new BlockPos(9874, 0, -1057),
                new BlockPos(10154, 0, -679), new BlockPos(10155, 0, -186), new BlockPos(10162, 0, 267),
                new BlockPos(10618, 0, 377), new BlockPos(10989, 0, 35), new BlockPos(11006, 0, -309))) {
            int x = point.getX(), z = point.getZ();
            CultivationRealmPlan.Column column = plan.sample(x, z);
            int water = column.riverLevel();
            NoiseColumn blocks = generator.getBaseColumn(x, z, level, random);
            helper.assertTrue(column.zone() == CultivationRealmPlan.Zone.GREEN_RIVER && water >= CultivationRealmPlan.SEA
                            && water <= CultivationRealmPlan.MAX_RIVER_LEVEL && blocks.getBlock(water - 1).is(Blocks.WATER)
                            && blocks.getBlock(water).isAir(),
                    "A planned tributary failed to produce a wet channel at " + point);
            helper.assertTrue(water <= upstreamLevel, "The tributary flowed uphill at " + point);
            upstreamLevel = water;
            int pixelX = (int) Math.floor((x - site.centerX() + site.reach()) * scale);
            int pixelZ = (int) Math.floor((z - site.centerZ() + site.reach()) * scale);
            int offset = 2 * (pixelZ * ContinentCartography.WIDTH + pixelX);
            int chartX = (int) site.centerX() + ContinentCartography.offset(pixelX, site.reach());
            int chartZ = (int) site.centerZ() + ContinentCartography.offset(pixelZ, site.reach());
            helper.assertTrue(chart[offset] == ContinentCartography.FIRST_DOMAIN + plan.sample(chartX, chartZ).domain()
                            && (chart[offset + 1] & ContinentCartography.RIVER) != 0,
                    "The atlas lost the river or the owner of its pixel at " + point);
        }
        // The first crossing is on the main channel, the second on a tributary.
        record Crossing(int x, int z, int leftX, int leftZ, int rightX, int rightZ) {
        }
        for (Crossing crossing : List.of(new Crossing(3245, -3611, 3269, -3618, 3221, -3604),
                new Crossing(3335, -3463, 3357, -3454, 3313, -3472))) {
            CultivationRealmPlan.Column left = plan.sample(crossing.leftX, crossing.leftZ);
            CultivationRealmPlan.Column right = plan.sample(crossing.rightX, crossing.rightZ);
            helper.assertTrue(plan.sample(crossing.x, crossing.z).riverLevel() > 0
                            && left.waterLevel() == 0 && right.waterLevel() == 0
                            && left.domain() >= 0 && right.domain() >= 0 && left.domain() != right.domain(),
                    "The planned river must separate the two domains at " + crossing);
        }
        helper.assertTrue(hasSpring(helper, generator, random, plan, site, chart),
                "A mapped river source should contain a round pool connected to the channel");
        // The unsmoothed path hooked through the old elbow before doubling back towards the valley.
        CultivationRealmPlan.WaterColumn oldElbow = plan.waterColumnAt(12102, -1289);
        helper.assertTrue(oldElbow == null || !oldElbow.wet(), "The old river elbow must stay dry");
        for (BlockPos bend : List.of(new BlockPos(12107, 0, -1304), new BlockPos(12111, 0, -1298),
                new BlockPos(12117, 0, -1294), new BlockPos(12124, 0, -1293))) {
            CultivationRealmPlan.WaterColumn channel = plan.waterColumnAt(bend.getX(), bend.getZ());
            helper.assertTrue(channel != null && channel.wet(), "The rounded centerline must reach " + bend);
            NoiseColumn blocks = generator.getBaseColumn(bend.getX(), bend.getZ(), level, random);
            helper.assertTrue(blocks.getBlock(channel.level() - 1).is(Blocks.WATER)
                            && blocks.getBlock(channel.bottom() - 1).isSolid(),
                    "The rounded centerline must have surface water and a firm bed at " + bend);
        }
        int surface = plan.sample(1091, -1881).riverLevel() - 1;
        helper.assertTrue(surface > 120, "Expected a mountain river above the plains");
        for (int side : new int[]{-1, 1}) {
            int bankX = 1091 - 11 * side, bankZ = -1881 + 21 * side;
            int bank = generator.getBaseHeight(bankX, bankZ, Heightmap.Types.WORLD_SURFACE_WG, level, random) - 1;
            helper.assertTrue(plan.sample(bankX, bankZ).waterLevel() == 0 && bank >= surface - 1,
                    "The mountain channel stands above its dry bank at " + bankZ);
        }
        checkWaterfall(helper, generator, random, -6344, 9092,
                List.of(new BlockPos(-6345, 0, 9089), new BlockPos(-6343, 0, 9096), new BlockPos(-6347, 0, 9093)));
        RandomState mainRiver = RandomState.create(generator.generatorSettings().value(),
                level.registryAccess().lookupOrThrow(Registries.NOISE), 531);
        checkWaterfall(helper, generator, mainRiver, 4622, -2611,
                List.of(new BlockPos(4628, 0, -2617), new BlockPos(4616, 0, -2605), new BlockPos(4620, 0, -2613)));
        helper.succeed();
    }

    private static void checkWaterfall(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random,
                                       int x, int z, List<BlockPos> rock) {
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.WaterColumn water = Objects.requireNonNull(plan.waterColumnAt(x, z));
        helper.assertTrue(water.fallingFrom() > water.bottom() && water.level() - water.fallingFrom() >= 6,
                "Expected a waterfall and its receiving pool");
        ServerLevel level = helper.getLevel();
        BlockPos flow = new BlockPos(x, water.fallingFrom(), z);
        Map<ChunkPos, ProtoChunk> chunks = new HashMap<>();
        PalettedContainerFactory containers = PalettedContainerFactory.create(level.registryAccess());
        StructureManager structures = emptyStructureManager(level, 0);
        Function<ChunkPos, ProtoChunk> generate = pos -> {
            ProtoChunk proto = new ProtoChunk(pos, UpgradeData.EMPTY, level, containers, null);
            generator.fillFromNoise(Blender.empty(), random, structures, proto).join();
            return proto;
        };
        ProtoChunk chunk = chunks.computeIfAbsent(ChunkPos.containing(flow), generate);
        BlockState pool = chunk.getBlockState(flow.below());
        helper.assertTrue(pool.is(Blocks.WATER) && pool.getValue(LiquidBlock.LEVEL) == 0
                        && chunk.getBlockState(flow.atY(water.level())).isAir()
                        && chunk.getBlockState(flow.atY(water.bottom() - 1)).isSolid(),
                "A waterfall must meet a pool with a solid bed and an open surface");
        for (int y = water.fallingFrom(); y < water.level(); y++) {
            BlockState block = chunk.getBlockState(flow.atY(y));
            helper.assertTrue(block.is(Blocks.WATER) && block.getValue(LiquidBlock.LEVEL) == 8,
                    "The drop must place falling water throughout the column");
        }
        int wallY = (water.fallingFrom() + water.level()) / 2;
        for (BlockPos pos : rock) {
            ProtoChunk wallChunk = chunks.computeIfAbsent(ChunkPos.containing(pos), generate);
            helper.assertTrue(wallChunk.getBlockState(pos.atY(wallY)).isSolid(),
                    "A recessed waterfall must keep rock on both sides and behind the drop at " + pos);
        }
    }

    public static void riverSources(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = 41777;
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                level.registryAccess().lookupOrThrow(Registries.NOISE), seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        PalettedContainerFactory containers = PalettedContainerFactory.create(level.registryAccess());
        StructureManager manager = emptyStructureManager(level, seed);
        Map<ChunkPos, ProtoChunk> generated = new HashMap<>();

        for (BlockPos spring : List.of(new BlockPos(12082, 84, 12843), new BlockPos(-1166, 153, 5451))) {
            int radius = 26;
            helper.assertTrue(plan.sample(spring.getX(), spring.getZ()).lakeLevel() == spring.getY(),
                    "Expected an open source pool at " + spring);
            int steepestBed = 0, steepestBank = 0;
            Set<BlockPos> outlet = new LinkedHashSet<>();
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    BlockPos pos = spring.offset(dx, 0, dz);
                    CultivationRealmPlan.Column column = plan.sample(pos.getX(), pos.getZ());
                    for (Direction direction : List.of(Direction.EAST, Direction.SOUTH)) {
                        BlockPos next = pos.relative(direction);
                        CultivationRealmPlan.Column across = plan.sample(next.getX(), next.getZ());
                        if (column.waterLevel() == 0 && across.waterLevel() == 0) {
                            steepestBank = Math.max(steepestBank, Math.abs(Mth.floor(column.floor()) - Mth.floor(across.floor())));
                            continue;
                        }
                        if (column.waterLevel() == 0 || across.waterLevel() == 0 || !column.inlandLake() && !across.inlandLake())
                            continue;
                        CultivationRealmPlan.WaterColumn water = Objects.requireNonNull(plan.waterColumnAt(pos.getX(), pos.getZ()));
                        CultivationRealmPlan.WaterColumn other = Objects.requireNonNull(plan.waterColumnAt(next.getX(), next.getZ()));
                        steepestBed = Math.max(steepestBed, Math.abs(water.bottom() - other.bottom()));
                        if (column.inlandLake() != across.inlandLake()) {
                            outlet.add(pos);
                            outlet.add(next);
                        }
                    }
                }
            }
            helper.assertTrue(!outlet.isEmpty() && steepestBed <= 1 && steepestBank <= 2,
                    "Expected a connected spring with a graded bed and banks at " + spring
                            + ", bed step " + steepestBed + ", bank step " + steepestBank);
            Sect.LOGGER.info("River source at {}: largest bed step {}, largest dry bank step {}", spring, steepestBed, steepestBank);
            for (BlockPos pos : outlet) {
                ProtoChunk chunk = generated.computeIfAbsent(ChunkPos.containing(pos), key -> {
                    ProtoChunk proto = new ProtoChunk(key, UpgradeData.EMPTY, level, containers, null);
                    generator.fillFromNoise(Blender.empty(), random, manager, proto).join();
                    return proto;
                });
                CultivationRealmPlan.WaterColumn water = Objects.requireNonNull(plan.waterColumnAt(pos.getX(), pos.getZ()));
                helper.assertTrue(chunk.getBlockState(pos.atY(water.level() - 1)).is(Blocks.WATER)
                                && chunk.getBlockState(pos.atY(water.level())).isAir()
                                && chunk.getBlockState(pos.atY(water.bottom() - 1)).isSolid(),
                        "Generated source outlet differs from the planned water and bed at " + pos);
            }
        }
        helper.succeed();
    }

    private static StructureManager emptyStructureManager(ServerLevel level, long seed) {
        return new StructureManager(level, new WorldOptions(seed, false, false), null) {
            @Override
            public @NonNull List<StructureStart> startsForStructure(@NonNull ChunkPos pos, @NonNull Predicate<Structure> matcher) {
                return List.of(); // Standalone proto-chunks have no structure terrain adjustment.
            }
        };
    }

    private static boolean hasSpring(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random,
                                     CultivationRealmPlan plan, CultivationRealmPlan.Site site, byte[] chart) {
        int width = ContinentCartography.WIDTH;
        int radius = Math.ceilDiv(site.reach(), width) + 4;
        int flags = ContinentCartography.RIVER | ContinentCartography.LAKE;
        for (int z = 0; z < width; z++)
            for (int x = 0; x < width; x++) {
                if ((chart[2 * (z * width + x) + 1] & flags) != flags) continue;
                int centerX = (int) site.centerX() + ContinentCartography.offset(x, site.reach());
                int centerZ = (int) site.centerZ() + ContinentCartography.offset(z, site.reach());
                for (int dz = -radius; dz <= radius; dz += 4)
                    for (int dx = -radius; dx <= radius; dx += 4) {
                        int blockX = centerX + dx, blockZ = centerZ + dz;
                        int pool = plan.sample(blockX, blockZ).lakeLevel();
                        if (pool <= CultivationRealmPlan.SEA || pool > CultivationRealmPlan.MAX_RIVER_LEVEL) continue;
                        if (plan.sample(blockX - 6, blockZ).lakeLevel() != pool || plan.sample(blockX + 6, blockZ).lakeLevel() != pool
                                || plan.sample(blockX, blockZ - 6).lakeLevel() != pool || plan.sample(blockX, blockZ + 6).lakeLevel() != pool)
                            continue;
                        NoiseColumn column = generator.getBaseColumn(blockX, blockZ, helper.getLevel(), random);
                        helper.assertTrue(column.getBlock(pool - 1).is(Blocks.WATER) && column.getBlock(pool).isAir(),
                                "The mapped spring must reach its planned water line");
                        return true;
                    }
            }
        return false;
    }

    public static void sectForecast(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = 41777;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site continent = plan.site(0, 0);
        SectForecast survey = generator.sectForecast(registries, state);
        List<SectForecast.Candidate> candidates = survey.survey(plan.independentSurvey(), continent);
        helper.assertTrue(candidates.equals(new SectForecast(registries, state, generator.getBiomeSource())
                .survey(plan.independentSurvey(), continent)), "Forecast changed with fresh caches");
        List<SectClusters.Cluster> clusters = survey.clusters(plan, continent).clusters();
        helper.assertTrue(plan.sectClusterMaxSize() == 4 && clusters.stream().allMatch(cluster -> cluster.members().size() <= 4)
                        && clusters.stream().filter(cluster -> cluster.members().size() >= 2 && cluster.members().size() <= 3).count()
                        > clusters.size() / 2 && clusters.stream().mapToInt(c -> c.members().size()).sum() == candidates.size(),
                "Every primary sect must belong to one cluster, normally with two or three members and never above the cap");

        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        JsonObject definition = CultivationRealmChunkGenerator.CODEC.codec().encodeStart(ops, generator).getOrThrow().getAsJsonObject();
        definition.addProperty("sect_cluster_max_size", 2);
        CultivationRealmChunkGenerator smaller = CultivationRealmChunkGenerator.CODEC.codec().parse(ops, definition).getOrThrow();
        RandomState limitedRandom = RandomState.create(smaller.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState limitedState = smaller.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), limitedRandom, seed);
        CultivationRealmPlan limitedPlan = CultivationRealmTerrain.plan(limitedRandom.sampler());
        SectClusters limited = smaller.sectForecast(registries, limitedState).clusters(limitedPlan, continent);
        helper.assertTrue(limitedPlan.site(0, 0).equals(continent) && limitedPlan.atlasCacheSuffix().equals(plan.atlasCacheSuffix())
                        && limitedPlan.sectClusterMaxSize() == 2 && !limited.clusters().isEmpty()
                        && limited.clusters().stream().allMatch(cluster -> cluster.members().size() <= 2),
                "The configured cap must limit every cluster and preserve geography");
        EnumMap<SectInfo.Tier, Integer> tiers = new EnumMap<>(SectInfo.Tier.class);
        HashSet<SectInfo.Id> ids = new HashSet<>();
        for (SectForecast.Candidate candidate : candidates) {
            ChunkPos root = candidate.root();
            BlockPos position = candidate.position();
            helper.assertTrue(ids.add(new SectInfo.Id(candidate.structure(), root)), "Duplicate primary sect");
            helper.assertTrue(survey.mayStartAt(root) && ChunkPos.containing(position).equals(root),
                    "Forecast start cannot be reconciled at " + root);
            Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(position.getX()), 0,
                    QuartPos.fromBlock(position.getZ()), random.sampler());
            Structure structure = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                    ResourceKey.create(Registries.STRUCTURE, candidate.structure())).value();
            helper.assertTrue(structure.biomes().contains(biome) && continent.equals(plan.sample(position.getX(), position.getZ()).continent()),
                    "Forecast escaped the configured biomes or continent");
            if (candidate.mountain())
                helper.assertTrue(candidate.equals(survey.at(root, plan)), "A planned mountain campus must resolve at its grid root");
            tiers.merge(candidate.tier(), 1, Integer::sum);
        }
        int small = tiers.getOrDefault(SectInfo.Tier.SMALL, 0);
        int medium = tiers.getOrDefault(SectInfo.Tier.MEDIUM, 0);
        helper.assertTrue(0 < small && small < 40 && 0 < medium && medium < 55,
                "The origin continent exceeded its small and medium sect density budget: " + tiers);
        CultivationRealmPlan.Site neighbor = plan.nearestSite((int) continent.centerX(), (int) continent.centerZ(), continent);
        List<SectForecast.Candidate> neighboring = survey.survey(plan.independentSurvey(), neighbor);
        List<SectForecast.Candidate> western = survey.survey(plan.independentSurvey(), plan.site(-2, 1));
        for (var forecast : List.of(candidates, neighboring, western)) checkSectQuotas(helper, forecast, plan, registries);
        helper.assertTrue(candidates.stream().anyMatch(c -> c.mountain() && c.tier() == SectInfo.Tier.LARGE)
                        && candidates.stream().anyMatch(c -> c.mountain() && c.tier() == SectInfo.Tier.ENORMOUS)
                        && candidates.stream().anyMatch(c -> !c.mountain() && c.tier() == SectInfo.Tier.LARGE),
                "The continent forecast must include both mountain tiers and preserve conventional candidates");
        helper.assertTrue(tiers.getOrDefault(SectInfo.Tier.LARGE, 0) > 0
                        && western.stream().anyMatch(candidate -> candidate.tier() == SectInfo.Tier.ENORMOUS),
                "The reference continents must exercise both types of domain allotment");
        helper.assertTrue(SectApi.continentAt(level, 0, 0).isEmpty()
                        && SectApi.sects(level, new ContinentId(0, 0)).getNow(List.of()).isEmpty(),
                "Non-cultivation levels must have no sect directory");
        Sect.LOGGER.info("Cultivation sect forecast for the origin on seed {}: {}", seed, tiers);
        helper.succeed();
    }

    private static void checkSectQuotas(GameTestHelper helper, List<SectForecast.Candidate> candidates, CultivationRealmPlan plan,
                                        RegistryAccess registries) {
        Map<Integer, List<SectForecast.Candidate>> byDomain = new HashMap<>();
        var campuses = candidates.stream().filter(c -> c.tier() == SectInfo.Tier.LARGE || c.tier() == SectInfo.Tier.ENORMOUS).toList();
        var structures = registries.lookupOrThrow(Registries.STRUCTURE);
        var reaches = new HashMap<Identifier, Integer>();
        for (var campus : campuses) reaches.computeIfAbsent(campus.structure(), id -> {
            var structure = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, id)).value();
            return structure instanceof MountainSectStructure mountain ? mountain.campusReach()
                    : campus.tier() == SectInfo.Tier.ENORMOUS ? 1024 : 576;
        });
        for (var campus : campuses) {
            BlockPos pos = campus.position();
            var column = plan.sample(pos.getX(), pos.getZ());
            byDomain.computeIfAbsent(column.domain(), _ -> new ArrayList<>()).add(campus);
            if (!campus.mountain()) continue;
            helper.assertTrue(CultivationSiting.mountainCampusTerrain(column), "A mountain campus left the dry highlands");
            for (var other : campuses) {
                if (campus.equals(other)) continue;
                int reach = reaches.get(campus.structure()), otherReach = reaches.get(other.structure());
                helper.assertTrue(pos.atY(0).distSqr(other.position().atY(0)) >= Mth.square(reach + otherReach + 64),
                        "The continent forecast placed overlapping campus reservations at " + campus.root() + " and " + other.root());
            }
        }
        for (var domain : byDomain.values()) {
            long enormous = domain.stream().filter(c -> c.tier() == SectInfo.Tier.ENORMOUS).count();
            long large = domain.size() - enormous;
            helper.assertTrue(enormous <= 1 && large <= (enormous == 0 ? 4 : 1),
                    "Mountain and conventional campuses must obey the existing domain quota");
            helper.assertTrue(enormous == 0 || domain.stream().filter(c -> c.tier() == SectInfo.Tier.LARGE).allMatch(SectForecast.Candidate::mountain),
                    "A large campus accompanying an enormous campus must be mountainous");
        }
    }

    public static void sectRetreat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = -7495830396461031125L;
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        SectForecast forecast = generator.sectForecast(registries, state);
        ChunkPos root = new ChunkPos(-1212, 432);
        helper.assertTrue(forecast.survey(geography, geography.site(0, 0)).stream()
                        .anyMatch(candidate -> candidate.root().equals(root) && candidate.tier() == SectInfo.Tier.MEDIUM),
                "Expected a medium sect candidate before layout validation");
        ProtoChunk chunk = new ProtoChunk(root, UpgradeData.EMPTY, height, containers, null);
        Structure small = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                ResourceKey.create(Registries.STRUCTURE, Sect.id("small"))).value();
        Holder<Structure> mediumHolder = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                ResourceKey.create(Registries.STRUCTURE, Sect.id("medium")));
        Structure medium = mediumHolder.value();

        // The GameTest level disables structure starts. Use an enabled manager for this isolated protochunk.
        StructureManager structureManager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        generator.createStructures(registries, state, structureManager, chunk, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
        StructureStart start = chunk.getStartForStructure(small);
        helper.assertTrue(start != null && start.isValid()
                        && start.getPieces().stream().filter(PoolElementStructurePiece.class::isInstance).count() > 3,
                "Rejected medium sect must place a complete small layout");
        helper.assertTrue(chunk.getStartForStructure(medium) == null, "Reduced layout must be registered only as small");
        GameTestSupport.checkReferences(helper, root, start.getBoundingBox());
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        StructureStart restored = StructureStart.loadStaticStart(serialization, start.createTag(serialization, root), seed);
        helper.assertTrue(restored != null && restored.isValid() && restored.getChunkPos().equals(root)
                        && restored.getPieces().size() == start.getPieces().size()
                        && restored.getStructure() == small,
                "Small fallback lost its identity or layout when saved");
        generator.createStructures(registries, state, structureManager, chunk, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
        helper.assertTrue(chunk.getStartForStructure(small) == start, "Retried generation replaced an existing retreat");
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) state.getPlacementsForStructure(mediumHolder).getFirst();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        CultivationSiting siting = CultivationSiting.FIELD.codec().parse(ops, Structure.DIRECT_CODEC.encodeStart(ops, medium).getOrThrow()).getOrThrow();
        int spacing = placement.spacing();
        int cells = Math.ceilDiv(geography.site(0, 0).reach(), spacing * 16);
        ChunkPos sparseRoot = IntStream.rangeClosed(-cells, cells).boxed().flatMap(x -> IntStream.rangeClosed(-cells, cells)
                        .mapToObj(z -> placement.getPotentialStructureChunk(seed, x * spacing, z * spacing)))
                .filter(candidate -> !CultivationSiting.permitsNaturalStructure(seed, candidate, geography)
                        && CultivationSiting.roll(seed, candidate) < siting.chance(candidate, geography))
                .filter(candidate -> {
                    CultivationRealmPlan.Column column = geography.sample(candidate.getMiddleBlockX(), candidate.getMiddleBlockZ());
                    return column.floor() >= CultivationRealmPlan.SEA
                            && medium.biomes().contains(generator.getBiomeSource().biomeForZone(column.zone()));
                }).findFirst().orElseThrow();
        helper.assertTrue(placement.isStructureChunk(state, sparseRoot.x(), sparseRoot.z()), "Expected a natural medium placement before the domain roll");
        ProtoChunk skipped = new ProtoChunk(sparseRoot, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, structureManager, skipped, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
        helper.assertTrue(skipped.getStartForStructure(small) == null && skipped.getStartForStructure(medium) == null,
                "A rejected domain roll must suppress both the normal sect and its fallback");
        helper.succeed();
    }

    public static void structureDimensions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        Registry<NormalNoise.NoiseParameters> noises = registries.lookupOrThrow(Registries.NOISE);
        long seed = 41777;
        CultivationRealmChunkGenerator realm = defaultGenerator(helper);
        RandomState realmRandom = RandomState.create(realm.generatorSettings().value(), noises, seed);
        ChunkGeneratorStructureState cultivation = realm.createState(sets, realmRandom, seed);
        NoiseBasedChunkGenerator overworld = (NoiseBasedChunkGenerator) registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().overworld();
        RandomState vanillaRandom = RandomState.create(overworld.generatorSettings().value(), noises, seed);
        ChunkGeneratorStructureState normal = overworld.createState(sets, vanillaRandom, seed);
        ChunkGeneratorStructureState flat = ChunkGeneratorStructureState.createForFlat(
                vanillaRandom, seed, overworld.getBiomeSource(), sets.listElements().map(holder -> holder));
        for (String id : List.of("small", "medium", "large", "large_district", "enormous", "enormous_district", "county",
                "mountain_sect", "mountain_sect_district", "mountain_sect_enormous", "mountain_sect_enormous_district")) {
            Holder<Structure> structure = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id)));
            Holder<StructureSet> set = sets.getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id(id)));
            helper.assertTrue(cultivation.possibleStructureSets().contains(set)
                            && !cultivation.getPlacementsForStructure(structure).isEmpty(),
                    "Missing natural placement or locate entry in the Cultivation Realm for " + id);
            helper.assertTrue(!normal.possibleStructureSets().contains(set) && normal.getPlacementsForStructure(structure).isEmpty()
                            && !flat.possibleStructureSets().contains(set) && flat.getPlacementsForStructure(structure).isEmpty(),
                    "Unexpected natural placement or locate entry outside the Cultivation Realm for " + id);
        }
        Holder<Structure> village = structures.getOrThrow(BuiltinStructures.VILLAGE_PLAINS);
        helper.assertTrue(!normal.getPlacementsForStructure(village).isEmpty() && !flat.getPlacementsForStructure(village).isEmpty()
                && !cultivation.getPlacementsForStructure(village).isEmpty(), "Vanilla village placement must stay available");
        helper.succeed();
    }

    public static void highlandRetreat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = -6559830420390047735L;
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        Structure small = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                ResourceKey.create(Registries.STRUCTURE, Sect.id("small"))).value();
        ChunkPos root = new ChunkPos(-452, -318);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        SectForecast.Candidate predicted = generator.sectForecast(registries, state).at(root, geography);
        CultivationRealmPlan.Zone zone = geography.sample(root.getMiddleBlockX(), root.getMiddleBlockZ()).zone();
        helper.assertTrue(predicted != null && predicted.tier() != SectInfo.Tier.SMALL
                        && !small.biomes().contains(generator.getBiomeSource().biomeForZone(zone)),
                "The fixture must exercise a larger forecast outside the small sect biome tag");
        ProtoChunk chunk = new ProtoChunk(root, UpgradeData.EMPTY, height, PalettedContainerFactory.create(registries), null);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), ContinentId.DEFAULT_DIMENSION);
        StructureStart start = chunk.getStartForStructure(small);
        helper.assertTrue(start != null && start.isValid(), "The rejected highland seed must place its small sect");
        Set<String> buildings = GameTestSupport.templates(start.getPieces());
        helper.assertTrue(buildings.containsAll(Set.of("small_plaza", "gate", "hall")),
                "The retreat must have a plaza, gate and hall, found " + buildings);
        GameTestSupport.checkReferences(helper, root, start.getBoundingBox());
        helper.assertTrue(generator.settlements(registries, state).sectsAt(root, height, level.getStructureManager()).stream()
                        .anyMatch(site -> site.tier() == SectInfo.Tier.SMALL),
                "The atlas must resolve the same highland retreat");
        helper.succeed();
    }

    public static void mountainDistricts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = 5199145417872916283L;
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        var settlements = generator.settlements(registries, state);
        var structures = registries.lookupOrThrow(Registries.STRUCTURE);
        var serialization = StructurePieceSerializationContext.fromLevel(level);
        for (SectInfo.Tier tier : List.of(SectInfo.Tier.LARGE, SectInfo.Tier.ENORMOUS)) {
            boolean enormous = tier == SectInfo.Tier.ENORMOUS;
            ChunkPos root = enormous ? new ChunkPos(1809, -17140) : new ChunkPos(-4411, 3286);
            var primary = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, tier.structure(true))).value();
            var district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(tier.structure(true).getPath() + "_district"))).value();
            var original = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, tier.structure())).value();
            helper.assertTrue(primary.type() == SectStructureTypes.MOUNTAIN.get() && district.type() == primary.type()
                            && original.type() == SectStructureTypes.LARGE.get(),
                    "The mountain and jigsaw IDs must select their own generators");
            var mountain = (MountainSectStructure) primary;
            var ops = registries.createSerializationContext(JsonOps.INSTANCE);
            var codec = MountainSectStructure.CODEC.codec();
            var definition = codec.encodeStart(ops, mountain).getOrThrow().getAsJsonObject();
            helper.assertTrue(!definition.has("size") && definition.get("scale").getAsDouble() == (enormous ? 1.7 : 1.0)
                            && definition.get("reach").getAsInt() == (enormous ? 1024 : 576)
                            && definition.get("halls_per_peak").getAsInt() == (enormous ? 10 : 8),
                    "The shipped structure should encode its previous dimensions as direct parameters");
            var edited = definition.deepCopy();
            edited.addProperty("scale", 1.25);
            edited.addProperty("reach", 800);
            edited.addProperty("halls_per_peak", 1);
            edited.addProperty("campus_scale", 1.2);
            var custom = codec.parse(ops, edited).getOrThrow();
            helper.assertTrue(custom.campusReach() == 960 && codec.encodeStart(ops, custom).getOrThrow().equals(edited),
                    "Each layout parameter should round trip without depending on the old size preset");
            var legacyDefinition = definition.deepCopy();
            for (String parameter : List.of("scale", "reach", "halls_per_peak", "max_peaks")) legacyDefinition.remove(parameter);
            legacyDefinition.addProperty("size", enormous ? "enormous" : "large");
            int defaultPeakCap = enormous ? 6 : 4;
            var migrated = codec.parse(ops, legacyDefinition).getOrThrow();
            helper.assertTrue(migrated.campusReach() == mountain.campusReach() && migrated.maxPeaks() == defaultPeakCap
                            && !codec.encodeStart(ops, migrated).getOrThrow().getAsJsonObject().has("size"),
                    "Legacy definitions should keep their placement radius and peak defaults when decoded");
            var pool = List.of(MountainSect.Peak.values());
            var counts = new HashSet<Integer>();
            var rosters = new HashSet<List<MountainSect.Peak>>();
            var draws = RandomSource.create(seed);
            var replay = RandomSource.create(seed);
            for (int i = 0; i < 32; i++) {
                var roster = MountainSect.drawSchools(defaultPeakCap, pool, draws);
                counts.add(roster.size());
                rosters.add(roster);
                helper.assertTrue(roster.equals(MountainSect.drawSchools(defaultPeakCap, pool, replay))
                                && new HashSet<>(roster).size() == Math.min(pool.size(), roster.size()),
                        "Peak schools should be reproducible and draw distinct schools before repeating");
            }
            helper.assertTrue(counts.equals(enormous ? Set.of(5, 6) : Set.of(3, 4)) && rosters.size() > 2,
                    "The mountain tier should produce different peak counts and schools");
            for (int cap : new int[]{1, 2, 8, MountainSect.MAX_PEAKS}) {
                int count = MountainSect.drawSchools(cap, pool, draws).size();
                helper.assertTrue(count >= Math.max(1, cap - 1) && count <= cap, "The configured peak count must be an upper bound");
            }
            var anchors = new ArrayList<ChunkPos>();
            int reach = enormous ? 60 : 36;
            for (int dx = -reach; dx <= reach; dx += 12)
                for (int dz = -reach; dz <= reach; dz += 12)
                    anchors.add(new ChunkPos(root.x() + dx, root.z() + dz));
            anchors.sort(Comparator.<ChunkPos>comparingInt(anchor -> anchor.getChessboardDistance(root)).reversed());
            var bounds = new ArrayList<BoundingBox>();
            var halls = new HashSet<String>();
            Set<String> roadsideFamilies = Set.of("wayside_pavilion", "tea_shelter", "stone_shrine");
            Set<BlockPos> roadsideEntries = new HashSet<>();
            Map<BlockPos, Integer> walkableTreads = new HashMap<>();
            var hallHeights = new HashMap<String, Integer>();
            var names = new HashSet<String>();
            var squares = new HashSet<BlockPos>();
            var junctions = new HashSet<BlockPos>();
            var junctionCourts = new HashSet<BlockPos>();
            var timber = new HashSet<BlockPos>();
            var gateControls = new HashSet<BlockPos>();
            var crowns = new HashSet<BlockPos>();
            var interests = new HashMap<BlockPos, Byte>();
            int paved = 0, residences = 0, lamps = 0;
            int planted = 0, footpaths = 0, mainPaths = 0;
            var switchbacks = new HashSet<BlockPos>();
            for (ChunkPos anchor : anchors) {
                var choice = settlements.sect(anchor.equals(root) ? primary : district, anchor, height, level.getStructureManager());
                if (choice.isEmpty()) continue;
                var pieces = choice.get().pieces();
                helper.assertTrue(pieces.pieces().getFirst() instanceof MountainLandform,
                        "Mountain districts must carry their shared terrain profile");
                var landform = (MountainLandform) pieces.pieces().getFirst();
                helper.assertTrue(landform.campusRoot().orElseThrow() == root.pack(), "A remote district changed owners");
                GameTestSupport.checkReferences(helper, anchor, pieces.calculateBoundingBox());
                bounds.add(landform.getBoundingBox());
                for (var piece : pieces.pieces()) {
                    if (piece instanceof MountainHall hall) {
                        var saved = hall.createTag(serialization);
                        String family = GameTestSupport.family(Identifier.parse(saved.getStringOr("Template", "")));
                        halls.add(family);
                        if (roadsideFamilies.contains(family)) {
                            var rotation = Rotation.valueOf(saved.getStringOr("Rot", "NONE"));
                            var template = level.getStructureManager().get(Identifier.parse(saved.getStringOr("Template", ""))).orElseThrow();
                            Vec3i dimensions = template.getSize();
                            var entrance = new BlockPos(dimensions.getX() / 2, 2, dimensions.getZ()).rotate(rotation)
                                    .offset(saved.getIntOr("TPX", 0), saved.getIntOr("TPY", 0), saved.getIntOr("TPZ", 0));
                            roadsideEntries.add(entrance);
                        }
                        hallHeights.put(family, hall.getBoundingBox().minY() + 2);
                        if (family.equals("lodging")) residences++;
                        saved.getString("peak_name").ifPresent(name -> {
                            String school = switch (family) {
                                case "alchemy", "sword", "scripture" -> family;
                                case "pavilion" -> "meditation";
                                case "herb_garden" -> "herbalism";
                                default -> throw new AssertionError("Unexpected peak hall " + family);
                            };
                            var terms = saved.read("peak_terms", Name.CODEC).orElseThrow();
                            var poolRules = AtlasNaming.readPool(registries.lookupOrThrow(AtlasNameRules.Pool.REGISTRY), "peaks/" + school);
                            helper.assertTrue(hall.mapKind() != null && school.equals(saved.getStringOr("peak_school", ""))
                                            && school.equals(hall.mapKind().getSerializedName()),
                                    "Peak purpose should survive in structure data and select its atlas icon");
                            helper.assertTrue((poolRules.roots().contains(terms.root()) && poolRules.prefixes().contains(terms.prefix())
                                            || poolRules.roots().contains(terms.prefix()) && poolRules.prefixes().contains(terms.root()))
                                            && poolRules.suffixes().stream().anyMatch(title -> title.term().equals(terms.suffix()))
                                            && name.equals(AtlasTranslations.signText(serialization.resourceManager(), terms)) && names.add(name),
                                    "Each peak needs its own school term and a distinct name from the active pack: " + name);
                        });
                    }
                    if (piece instanceof SectStairway stairs) {
                        int[] treads = stairs.packedTreads();
                        paved += treads.length / 4;
                        for (int i = 0; i < treads.length; i += 4) {
                            if (SectStairway.hasRoadLamp(treads[i + 3])) lamps++;
                            int flags = treads[i + 3];
                            helper.assertTrue(flags >= 0 || !SectStairway.isTimber(flags), "Summit roads must keep their stone paving");
                            if (SectStairway.isTimber(flags)) timber.add(new BlockPos(treads[i], treads[i + 1], treads[i + 2]));
                            if (!SectStairway.hasRoadLamp(flags) && (flags & 8) == 0)
                                walkableTreads.put(new BlockPos(treads[i], treads[i + 1], treads[i + 2]), flags);
                        }
                    }
                }
                var tag = landform.createTag(serialization);
                var reloaded = new MountainLandform(tag);
                long[] controls = tag.getLongArray("plazas").orElseThrow();
                byte[] paving = tag.getByteArray("square_plazas").orElseThrow();
                byte[] profiles = tag.getByteArray("summit_profiles").orElseThrow();
                byte[] widths = tag.getByteArray("summit_widths").orElseThrow();
                byte[] tops = tag.getByteArray("summit_tops").orElseThrow();
                BlockPos origin = BlockPos.of(tag.getLong("origin").orElseThrow());
                planted += tag.getLongArray("plantings").orElseThrow().length;
                long[] roads = tag.getLongArray("ridges").orElseThrow();
                byte[] lanes = tag.getByteArray("road_widths").orElseThrow();
                helper.assertTrue(roads.length == lanes.length * 2, "Road widths should survive district serialization");
                for (int i = 0; i < lanes.length; i++) {
                    if (lanes[i] == 3) {
                        gateControls.add(origin.offset(BlockPos.of(roads[2 * i])));
                        gateControls.add(origin.offset(BlockPos.of(roads[2 * i + 1])));
                    }
                    if (lanes[i] == 1) {
                        footpaths++;
                        continue;
                    }
                    mainPaths++;
                    if (lanes[i] == 2) switchbacks.add(BlockPos.of(roads[2 * i]));
                }
                tag.remove("square_plazas");
                tag.remove("summit_profiles");
                tag.remove("summit_widths");
                tag.remove("summit_tops");
                tag.remove("road_widths");
                tag.remove("plantings");
                var legacy = new MountainLandform(tag);
                for (int i = 0; i < paving.length; i++) {
                    BlockPos center = origin.offset(BlockPos.of(controls[3 * i]));
                    int rise = profiles[3 * i];
                    if (rise > 0) {
                        var geography = CultivationRealmTerrain.plan(random.sampler());
                        int x = center.getX(), z = center.getZ();
                        int crest = (int) Math.round(geography.sample(x, z).floor());
                        helper.assertTrue(center.getY() == crest + rise && (widths[i] == 28 ? rise <= 6 : rise >= 7 && rise <= 21),
                                "Shelves and crowns must have their own bounded lift above the original surface");
                        if (widths[i] == 62 || widths[i] == 56) {
                            helper.assertTrue(tops[i] >= 20, "Every named summit needs a softened crest");
                            crowns.add(center);
                        }
                    }
                    int radius = (int) controls[3 * i + 1];
                    BlockPos corner = center.offset(radius, 0, radius);
                    if (paving[i] == 5) continue;
                    boolean square = paving[i] > 0;
                    if (paving[i] == 2 || paving[i] == 3) interests.put(center, paving[i]);
                    else if (paving[i] == 4) junctionCourts.add(center);
                    else (square ? squares : junctions).add(center);
                    helper.assertTrue(reloaded.plazaAt(center, 0, 0) == square && reloaded.plazaAt(corner, 0, 0) == square,
                            "Only a designated stone court should pave the four corners");
                    helper.assertTrue(legacy.plazaAt(center, 0, 0) && !legacy.plazaAt(corner, 0, 0),
                            "Existing districts must retain their circular plazas");
                }
                helper.assertTrue(reloaded.campusRoot().equals(landform.campusRoot())
                                && reloaded.getLocatorPosition().equals(landform.getLocatorPosition()),
                        "A saved mountain district must retain its owner and locator");
            }
            BoundingBox campus = BoundingBox.encapsulatingBoxes(bounds).orElseThrow();
            int peakCap = ((MountainSectStructure) primary).maxPeaks();
            helper.assertTrue(names.size() >= Math.max(1, peakCap - 1) && names.size() <= peakCap,
                    "Every generated peak must have a named main hall within the configured cap: " + names);
            helper.assertTrue(crowns.size() == names.size() && crowns.stream().allMatch(a -> crowns.stream().allMatch(b -> a.equals(b)
                            || Mth.square(a.getX() - b.getX()) + Mth.square(a.getZ() - b.getZ()) >= 100 * 100)),
                    "Each named peak should have its own separated terrain crown");
            helper.assertTrue(squares.size() == 2 && junctions.size() > squares.size(), "The arrival and summit need a main court");
            helper.assertTrue(Math.max(campus.getXSpan(), campus.getZSpan()) >= (enormous ? 43 : 29) * 16,
                    "The mountain campus is smaller than its tier: " + tier + " " + campus.getXSpan() + "x" + campus.getZSpan());
            helper.assertTrue(bounds.size() >= (enormous ? 16 : 7) && paved >= (enormous ? 9500 : 4500)
                            && paved <= (enormous ? 33000 : 16500) && lamps >= bounds.size() / 2,
                    "The campus must generate a sparse, lit network across multiple districts: " + tier
                            + ", districts=" + bounds.size() + ", paved=" + paved + ", lamps=" + lamps);
            helper.assertTrue(residences >= (enormous ? 5 : 3) && planted >= 20 && mainPaths > 0 && footpaths > 0 && switchbacks.size() >= 2,
                    "The campus must have occupied neighborhoods, roadside planting, narrow lanes and switchbacks: "
                            + tier + " " + residences + " residences, " + planted + " plants, " + switchbacks.size() + " switchback controls");
            helper.assertTrue(halls.containsAll(Set.of("gate", "great_hall", "rear_garden", "ancestral_hall", "steward_office", "dining_hall")),
                    "Every mountain campus needs a processional route and common facilities, found " + halls);
            helper.assertTrue(roadsideEntries.size() >= (enormous ? 4 : 2),
                    "Grounded sections of the reference routes should still have roadside buildings: " + tier + " " + roadsideEntries.size());
            helper.assertTrue(!gateControls.isEmpty() && timber.stream().noneMatch(p -> gateControls.stream().anyMatch(q ->
                    Math.abs(p.getY() - q.getY()) <= 1 && p.atY(0).distSqr(q.atY(0)) <= 4)),
                    "The gate approach must never be a timber span");
            helper.assertTrue(timber.stream().noneMatch(p -> junctionCourts.stream().anyMatch(q -> Math.abs(p.getY() - q.getY()) < 4
                            && Math.max(Math.abs(p.getX() - q.getX()), Math.abs(p.getZ() - q.getZ())) <= 4)),
                    "Same-level junction courts must be clear of bridges and cliff walks");
            int middleHeight = crowns.stream().mapToInt(BlockPos::getY).sorted().skip(crowns.size() / 2).findFirst().orElseThrow();
            helper.assertTrue(interests.size() <= (enormous ? 5 : 3)
                            && interests.keySet().stream().allMatch(p -> p.getY() < middleHeight),
                    "Low courts and sparring rings must stay below the peak districts: " + interests);
            for (var entrance : roadsideEntries) {
                Integer flags = walkableTreads.get(entrance);
                helper.assertTrue(flags != null && (flags & 7) == 0 && !SectStairway.isTimber(flags)
                                && (SectStairway.mountainSurfaceHeight(entrance.getY(), flags) & 1) == 0,
                        "Wayside entrance must meet a level stone road: " + entrance);
            }
            helper.assertTrue(hallHeights.get("great_hall") >= hallHeights.get("gate") + 2
                            && hallHeights.get("ancestral_hall") >= hallHeights.get("great_hall") + 5
                            && hallHeights.get("ancestral_hall") >= hallHeights.get("rear_garden"),
                    "The main climb should lead from the gate to a higher great hall and ancestral hall");
        }
        helper.succeed();
    }

    private static Set<BlockPos> walkFromPlaza(BlockPos plaza, Map<BlockPos, Integer> treads) {
        Set<BlockPos> reached = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        if (treads.containsKey(plaza)) {
            reached.add(plaza);
            queue.add(plaza);
        }
        while (!queue.isEmpty()) {
            BlockPos from = queue.remove();
            int height = SectStairway.mountainSurfaceHeight(from.getY(), treads.get(from));
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos adjacent = from.relative(direction);
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = adjacent.above(dy);
                    Integer flags = treads.get(next);
                    if (flags == null || Math.abs(SectStairway.mountainSurfaceHeight(next.getY(), flags) - height) > 1) continue;
                    if (reached.add(next)) queue.add(next);
                }
            }
        }
        return reached;
    }

    public static void mountainRecovery(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var registries = level.registryAccess();
        var generator = defaultGenerator(helper);
        long seed = 5199145417872916283L;
        var settings = generator.generatorSettings().value();
        var random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        var state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        var height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        var geography = CultivationRealmTerrain.plan(random.sampler());
        var settlements = generator.settlements(registries, state);
        var structures = registries.lookupOrThrow(Registries.STRUCTURE);
        var serialization = StructurePieceSerializationContext.fromLevel(level);
        var reduced = new ChunkPos(298, -656);
        var highland = new ChunkPos(7, 21);
        for (var root : List.of(new ChunkPos(109, 581), highland, reduced)) {
            boolean enormous = root.equals(highland);
            boolean fewPeaks = root.equals(reduced);
            var tier = enormous ? SectInfo.Tier.ENORMOUS : SectInfo.Tier.LARGE;
            var primary = (MountainSectStructure) structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, tier.structure(true))).value();
            var districtId = Sect.id(tier.structure(true).getPath() + "_district");
            var district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, districtId)).value();
            var start = settlements.sect(primary, root, height, level.getStructureManager())
                    .orElseThrow(() -> new IllegalStateException("Missing mountain recovery campus at " + root));
            var gateSector = (MountainLandform) start.pieces().pieces().getFirst();
            BlockPos gate = gateSector.getLocatorPosition();
            double offset = gate.atY(0).distSqr(root.getMiddleBlockPosition(0));
            helper.assertTrue((fewPeaks || offset > 0) && offset <= 33 * 33 && gateSector.campusRoot().orElseThrow() == root.pack(),
                    "The re-sited gate must keep the original campus anchor");

            var peaks = new HashSet<BlockPos>();
            var shoulders = new HashSet<BlockPos>();
            var names = new HashSet<String>();
            var entries = new HashMap<String, BlockPos>();
            var treads = new HashMap<BlockPos, Integer>();
            int reach = Math.ceilDiv(primary.campusReach(), MountainSect.SECTOR_CHUNKS * 16) * MountainSect.SECTOR_CHUNKS;
            for (int dx = -reach; dx <= reach; dx += MountainSect.SECTOR_CHUNKS) {
                for (int dz = -reach; dz <= reach; dz += MountainSect.SECTOR_CHUNKS) {
                    var anchor = new ChunkPos(root.x() + dx, root.z() + dz);
                    var sector = settlements.sect(anchor.equals(root) ? primary : district, anchor, height, level.getStructureManager());
                    if (sector.isEmpty()) continue;
                    GameTestSupport.checkReferences(helper, anchor, sector.get().pieces().calculateBoundingBox());
                    for (var piece : sector.get().pieces().pieces()) {
                        if (piece instanceof MountainLandform land) {
                            helper.assertTrue(land.campusRoot().orElseThrow() == root.pack(), "An offset gate must not change district ownership");
                            var tag = land.createTag(serialization);
                            var widths = tag.getByteArray("summit_widths").orElseThrow();
                            var plazas = tag.getLongArray("plazas").orElseThrow();
                            var profiles = tag.getByteArray("summit_profiles").orElseThrow();
                            var origin = BlockPos.of(tag.getLongOr("origin", 0));
                            for (int i = 0; i < widths.length; i++) {
                                if (widths[i] != 56 && widths[i] != 62) continue;
                                var crown = origin.offset(BlockPos.of(plazas[3 * i]));
                                peaks.add(crown);
                                if (widths[i] == 56 && shoulders.add(crown)) {
                                    var surface = geography.sample(crown.getX(), crown.getZ());
                                    int rise = profiles[3 * i];
                                    helper.assertTrue(rise >= 7 && rise <= 12 && crown.getY() == Math.round(surface.floor()) + rise
                                                    && CultivationSiting.mountainCampusTerrain(surface),
                                            "A fallback peak must use a bounded lift on dry highland");
                                }
                            }
                        } else if (piece instanceof MountainHall hall) {
                            var tag = hall.createTag(serialization);
                            tag.getString("peak_name").ifPresent(names::add);
                            var id = Identifier.parse(tag.getStringOr("Template", ""));
                            String family = GameTestSupport.family(id);
                            if (!Set.of("gate", "great_hall", "rear_garden", "ancestral_hall").contains(family)) continue;
                            var size = level.getStructureManager().get(id).orElseThrow().getSize();
                            var rotation = Rotation.valueOf(tag.getStringOr("Rot", "NONE"));
                            int doorZ = family.equals("gate") ? -1 : size.getZ();
                            entries.put(family, new BlockPos(size.getX() / 2, 2, doorZ).rotate(rotation)
                                    .offset(tag.getIntOr("TPX", 0), tag.getIntOr("TPY", 0), tag.getIntOr("TPZ", 0)));
                        } else if (piece instanceof SectStairway road) {
                            int[] paving = road.packedTreads();
                            for (int i = 0; i < paving.length; i += 4) {
                                int flags = paving[i + 3];
                                if (!SectStairway.hasRoadLamp(flags) && (flags & 8) == 0)
                                    treads.put(new BlockPos(paving[i], paving[i + 1], paving[i + 2]), flags);
                            }
                        }
                    }
                }
            }
            helper.assertTrue(!peaks.isEmpty() && peaks.size() <= primary.maxPeaks() && names.size() == peaks.size()
                            && shoulders.size() <= (enormous ? 3 : 2),
                    "Recovery must preserve named peaks within the configured cap: " + root + " " + peaks.size());
            helper.assertTrue(peaks.stream().allMatch(a -> peaks.stream().allMatch(b -> a.equals(b) || a.atY(0).distSqr(b.atY(0)) >= 100 * 100)),
                    "Fallback peaks must honor the minimum separation");
            helper.assertTrue(entries.size() == 4 && gate.getY() == entries.get("gate").getY(),
                    "The incomplete layout must keep the gate and shared halls");
            var reached = walkFromPlaza(entries.get("gate"), treads);
            helper.assertTrue(reached.size() > 1,
                    "The moved gate needs a walkable approach: " + root + " " + reached.size() + " treads");
        }

        // The new layout can reach the village candidate. The mountain plan decides the actual conflict.
        var villageRoot = new ChunkPos(563, -262);
        var village = settlements.village(villageRoot, height, level.getStructureManager());
        var enormous = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectInfo.Tier.ENORMOUS.structure(true))).value();
        var campus = settlements.sect(enormous, new ChunkPos(523, -249), height, level.getStructureManager())
                .orElseThrow(() -> new IllegalStateException("Missing mountain campus beside the village"));
        var context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, villageRoot, height, biome -> true);
        var gateBox = BoundingBox.fromCorners(campus.position(), campus.position());
        helper.assertTrue(!LargeSectStructure.clearOfMountainDistricts(context, List.of(gateBox)),
                "A village footprint overlapping the mountain gate must yield");
        village.ifPresent(choice -> helper.assertTrue(LargeSectStructure.clearOfMountainDistricts(context,
                        choice.pieces().pieces().stream().map(StructurePiece::getBoundingBox).toList()),
                "An accepted village footprint must remain clear of the mountain campus"));
        helper.succeed();
    }

    public static void highlandSettlements(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        long seed = 5199145417872916283L;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        var state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        var geography = CultivationRealmTerrain.plan(random.sampler());
        var settlements = generator.settlements(registries, state);
        var county = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county")));
        var snowEdges = new IntSummaryStatistics();
        for (int x = 8848; x <= 9016; x += 8) {
            for (int z = -3700; z <= -3400; z += 4) {
                var zone = geography.sample(x, z).zone();
                if (zone == CultivationRealmPlan.Zone.FROSTPINE_VALLEY || zone == CultivationRealmPlan.Zone.FROSTSTONE_PEAKS) {
                    snowEdges.accept(z);
                    break;
                }
            }
        }
        helper.assertTrue(snowEdges.getCount() == 22 && snowEdges.getMax() - snowEdges.getMin() >= 32,
                "The boundary of the frost forest should wind across the hillside");
        long dry = 0, uplands = 0, rugged = 0, sects = 0, highSects = 0, campuses = 0, highCampuses = 0, counties = 0, highCounties = 0;
        for (var site : List.of(geography.site(0, 0), geography.site(1, -2), geography.site(2, 3))) {
            for (int z = (int) site.centerZ() - site.reach(); z <= site.centerZ() + site.reach(); z += 300)
                for (int x = (int) site.centerX() - site.reach(); x <= site.centerX() + site.reach(); x += 300) {
                    var column = geography.sample(x, z);
                    if (!site.equals(column.continent()) || column.domain() < 0 || column.waterLevel() > 0) continue;
                    dry++;
                    if (column.zone().isHighland()) {
                        uplands++;
                        if (CultivationSiting.ruggedness(geography, x, z) >= .6) rugged++;
                    }
                }
            for (var candidate : settlements.forecast().survey(geography, site)) {
                BlockPos pos = candidate.position();
                boolean high = geography.sample(pos.getX(), pos.getZ()).zone().isHighland();
                helper.assertTrue(high || !candidate.mountain(), "Lowland campuses must use their original generator");
                sects++;
                if (high) highSects++;
                if (candidate.tier() == SectInfo.Tier.LARGE || candidate.tier() == SectInfo.Tier.ENORMOUS) {
                    campuses++;
                    if (high) highCampuses++;
                }
            }
            for (BlockPos pos : settlements.countySites().survey(county, site).values()) {
                counties++;
                if (geography.sample(pos.getX(), pos.getZ()).zone().isHighland()) highCounties++;
            }
        }
        helper.assertTrue(uplands * 3 > dry && rugged * 2 > uplands, "Expected broad highlands with frequent steep terrain");
        helper.assertTrue(highSects * 2 > sects && highCampuses * 5 > campuses * 3 && highCampuses < campuses,
                "Sect sites should favor the highlands, especially the larger campuses");
        helper.assertTrue(counties > 0 && highCounties > 0 && highCounties * 8 < counties,
                "County sites should be uncommon in the highlands");
        helper.succeed();
    }

    public static void compass(GameTestHelper helper) {
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RegistryAccess registries = helper.getLevel().registryAccess();
        RandomState random = RandomState.create(generator.generatorSettings().value(),
                registries.lookupOrThrow(Registries.NOISE), 41777);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site origin = plan.site(0, 0);
        helper.assertTrue(plan.nearestSite(0, 0, null).equals(origin), "The origin must be its own nearest center");
        CultivationRealmPlan.Site neighbor = plan.nearestSite(0, 0, origin);
        int oceanX = (int) ((origin.centerX() + neighbor.centerX()) / 2);
        int oceanZ = (int) ((origin.centerZ() + neighbor.centerZ()) / 2);
        helper.assertTrue(origin.equals(plan.mainlandAt(0, 0)) && plan.mainlandAt(oceanX, oceanZ) == null,
                "The Landfinder should only exclude the current mainland after landfall");
        for (int[] point : new int[][]{{0, 0}, {-3528, -6600}, {32768, 32768}, {-163840, 4607}, {29999900, -29999900}}) {
            int x = point[0], z = point[1];
            int gx = plan.placementCell(x), gz = plan.placementCell(z);
            for (CultivationRealmPlan.Site excluded : new CultivationRealmPlan.Site[]{null, origin}) {
                double closest = Double.POSITIVE_INFINITY;
                for (int dz = -6; dz <= 6; dz++)
                    for (int dx = -6; dx <= 6; dx++) {
                        CultivationRealmPlan.Site site = plan.site(gx + dx, gz + dz);
                        if (site == null || site.equals(excluded) || Math.abs(site.centerX()) >= Level.MAX_LEVEL_SIZE
                                || Math.abs(site.centerZ()) >= Level.MAX_LEVEL_SIZE) continue;
                        closest = Math.min(closest, Math.hypot(site.centerX() - x, site.centerZ() - z));
                    }
                CultivationRealmPlan.Site nearest = plan.nearestSite(x, z, excluded);
                helper.assertTrue(nearest != null && Math.hypot(nearest.centerX() - x, nearest.centerZ() - z) == closest,
                        "Nearest continent differed from a wider search at " + x + ", " + z);
            }
        }

        ItemStack stack = SectItems.CONTINENT_COMPASS.toStack();
        GlobalPos target = GlobalPos.of(ContinentId.DEFAULT_DIMENSION,
                new BlockPos((int) origin.centerX(), CultivationRealmPlan.SEA, (int) origin.centerZ()));
        stack.set(SectDataComponents.CONTINENT, new ContinentId(0, 0));
        stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(target), false));
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        Codec<ItemStack> codec = ItemStack.CODEC;
        ItemStack restored = codec.parse(ops, codec.encodeStart(ops, stack).getOrThrow()).getOrThrow();
        LodestoneTracker tracker = restored.get(DataComponents.LODESTONE_TRACKER);
        helper.assertTrue(restored.is(SectItems.CONTINENT_COMPASS) && new ContinentId(0, 0).equals(restored.get(SectDataComponents.CONTINENT))
                        && tracker != null && !tracker.tracked() && tracker.target().orElseThrow().equals(target),
                "The bound compass must preserve the continent and keep its target without a lodestone");
        helper.succeed();
    }

    public static void geography(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = defaultGenerator(helper);
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), 41777);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        EnumMap<CultivationRealmPlan.Zone, int[]> samples = new EnumMap<>(CultivationRealmPlan.Zone.class);
        CultivationRealmPlan.Site origin = plan.site(0, 0);
        CultivationRealmPlan.Column atOrigin = plan.sample(0, 0);
        CultivationRealmPlan.Site smallest = findContinent(plan, 4);
        CultivationRealmPlan.Site largest = findContinent(plan, 30);
        helper.assertTrue(atOrigin.equals(plan.sample(0, 0)), "Revisiting a continent changed its geography");
        int smallArea = 0;
        for (CultivationRealmPlan.Site continent : new CultivationRealmPlan.Site[]{smallest, largest, origin}) {
            Map<Integer, CultivationRealmPlan.Theme> domains = new HashMap<>();
            Map<Integer, Integer> areas = new HashMap<>();
            boolean island = false;
            int bambooSamples = 0, plainsSamples = 0, forestSamples = 0;
            int half = continent.reach();
            for (int dz = -half; dz < half; dz += 192)
                for (int dx = -half; dx < half; dx += 192) {
                    int x = Math.toIntExact(continent.centerX() + dx) & ~3, z = Math.toIntExact(continent.centerZ() + dz) & ~3;
                    CultivationRealmPlan.Column col = plan.sample(x, z);
                    if (col.domain() >= 0) {
                        helper.assertTrue(continent.equals(col.continent()) && !col.island(), "Domain escaped its mainland");
                        CultivationRealmPlan.Theme theme = domains.putIfAbsent(col.domain(), col.theme());
                        helper.assertTrue(col.theme() != null && (theme == null || theme == col.theme()), "Theme changed inside a domain");
                        areas.merge(col.domain(), 1, Integer::sum);
                        if (col.zone().isForbidden())
                            helper.assertTrue(col.theme() == CultivationRealmPlan.Theme.FORBIDDEN, "Forbidden biome escaped its own domain");
                    } else {
                        helper.assertTrue(col.theme() == null, "Ocean or island received a domain theme");
                    }
                    if (col.island()) island = true;
                    if (col.zone() == CultivationRealmPlan.Zone.BAMBOO_VALLEY) bambooSamples++;
                    if (col.zone() == CultivationRealmPlan.Zone.TEMPERATE_LOWLANDS) plainsSamples++;
                    if (col.zone() == CultivationRealmPlan.Zone.TEMPERATE_FOREST) forestSamples++;
                    samples.putIfAbsent(col.zone(), new int[]{x, z});
                }
            int lowlands = plainsSamples + forestSamples + bambooSamples;
            double bambooShare = (double) bambooSamples / lowlands;
            helper.assertTrue(bambooShare >= .02 && bambooShare <= .14,
                    "Bamboo must form occasional patches in temperate lowlands, sampled share: " + bambooShare);
            double forestShare = (double) forestSamples / lowlands;
            helper.assertTrue(forestShare >= .45 && forestShare <= .70,
                    "Vanilla forest must break up the temperate plains, sampled share: " + forestShare);
            helper.assertTrue(domains.size() == continent.domainCount() && island, "Missing island or domains on continent " + continent);
            for (CultivationRealmPlan.Theme theme : CultivationRealmPlan.Theme.values())
                helper.assertTrue(domains.containsValue(theme), "Missing theme " + theme);
            List<Map.Entry<Integer, CultivationRealmPlan.Theme>> forbidden = domains.entrySet().stream().filter(e -> e.getValue() == CultivationRealmPlan.Theme.FORBIDDEN).toList();
            int area = areas.values().stream().mapToInt(Integer::intValue).sum();
            int forbiddenArea = forbidden.stream().mapToInt(domain -> areas.get(domain.getKey())).sum();
            int maximum = Math.max(1, continent.domainCount() / 8);
            helper.assertTrue(forbidden.size() >= Math.min(2, maximum) && forbidden.size() <= maximum,
                    "Forbidden lands did not scale with the domain count");
            helper.assertTrue((long) forbiddenArea * domains.size() < (long) area * forbidden.size(),
                    "Forbidden domains should be smaller than average on the reference continents");
            if (continent.equals(smallest)) smallArea = area;
            if (continent.equals(largest))
                helper.assertTrue(area > smallArea * 4, "Land area failed to scale with domain count");
            if (continent.equals(origin)) checkSectCapacity(helper, plan, continent);
        }
        // Reference river and lake samples are aligned to the biome sampler's four-block columns.
        int iceX = 18600, iceZ = -800;
        samples.putIfAbsent(plan.sample(iceX, iceZ).zone(), new int[]{iceX, iceZ});
        int[] smallIsland = islandSpans(plan, 149307, -346302, 32, 1, 0);
        int[] longIsland = islandSpans(plan, -84295, -368955, 400, -.33661224, -.94164335);
        helper.assertTrue(Math.max(smallIsland[0], smallIsland[1]) >= 24 && Math.max(smallIsland[0], smallIsland[1]) <= 36,
                "Small offshore island lost its shoreline");
        helper.assertTrue(longIsland[0] > 500 && longIsland[0] > 2 * longIsland[1],
                "Long offshore island lost its narrow profile");
        for (int x = -195176; x <= -195048; x += 32) {
            CultivationRealmPlan.Column lake = plan.sample(x, -253160);
            helper.assertTrue(lake.zone() == CultivationRealmPlan.Zone.INLAND_LAKE && lake.inlandLake()
                            && lake.floor() >= CultivationRealmPlan.SEA - 15 && lake.floor() < CultivationRealmPlan.INLAND_LAKE_LEVEL - 7,
                    "Closed lake must stay shallow through its center");
        }
        for (CultivationRealmPlan.Zone zone : CultivationRealmPlan.Zone.values())
            if (!zone.isForbidden()) helper.assertTrue(samples.containsKey(zone), "Missing geographic zone: " + zone);
        checkContinents(helper, plan);
        for (Map.Entry<CultivationRealmPlan.Zone, int[]> entry : samples.entrySet()) {
            int x = entry.getValue()[0], z = entry.getValue()[1];
            Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), -12, QuartPos.fromBlock(z), random.sampler());
            helper.assertTrue(biome.is(entry.getKey().defaultBiome()),
                    "Biome source diverged from the plan");
            int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1;
            int surface = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random) - 1;
            NoiseColumn column = generator.getBaseColumn(x, z, level, random);
            CultivationRealmPlan.Column planned = plan.sample(x, z);
            helper.assertTrue(column.getBlock(floor).blocksMotion() && column.getBlock(surface + 1).isAir(),
                    "Height/column mismatch at " + x + ", " + z);
            if (planned.waterLevel() > 0) {
                int waterLevel = planned.waterLevel();
                helper.assertTrue(Math.abs(floor - planned.floor()) <= 1 && surface == waterLevel - 1
                        && column.getBlock(surface).is(Blocks.WATER), "Aquifers disrupted the planned water at " + x + ", " + z);
            }
        }
        CultivationRealmBiomeSource biomeSource = generator.getBiomeSource();
        helper.assertTrue(biomeSource.biomeForZone(CultivationRealmPlan.Zone.FORBIDDEN_LAND).is(Biomes.BASALT_DELTAS),
                "The default palette must use a Nether biome for forbidden lands");
        Registry<PlacedFeature> placedFeatures = registries.lookupOrThrow(Registries.PLACED_FEATURE);
        Holder<PlacedFeature> grotto = placedFeatures.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Sect.id("blessed_grotto")));
        Holder<PlacedFeature> dripstone = placedFeatures.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Sect.id("cultivation_realm/dripstone_cluster")));
        Holder<Biome> bamboo = biomeSource.biomeForZone(CultivationRealmPlan.Zone.BAMBOO_VALLEY);
        Holder<Biome> plains = biomeSource.biomeForZone(CultivationRealmPlan.Zone.TEMPERATE_LOWLANDS);
        Holder<Biome> peaks = biomeSource.biomeForZone(CultivationRealmPlan.Zone.FROSTSTONE_PEAKS);
        PlacedFeature bambooGrowth = placedFeatures.getOrThrow(VegetationPlacements.BAMBOO).value();
        helper.assertTrue(plains.is(Biomes.PLAINS) && bamboo.is(Biomes.BAMBOO_JUNGLE)
                        && !generator.getBiomeGenerationSettings(plains).hasFeature(bambooGrowth)
                        && generator.getBiomeGenerationSettings(bamboo).hasFeature(bambooGrowth),
                "Bamboo vegetation must stay in the vanilla bamboo jungle patches");
        int local = GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal();
        int underground = GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal();
        helper.assertTrue(generator.getBiomeGenerationSettings(bamboo).features().get(local).contains(grotto)
                        && generator.getBiomeGenerationSettings(plains).features().get(local).contains(grotto)
                        && generator.getBiomeGenerationSettings(peaks).features().get(underground).contains(dripstone)
                        && !generator.getBiomeGenerationSettings(plains).hasFeature(dripstone.value())
                        && !generator.getBiomeGenerationSettings(peaks).hasFeature(grotto.value()),
                "The cultivation biome modifiers must add each feature to its tagged biomes and decoration step");
        for (Holder<PlacedFeature> decoration : List.of(grotto, dripstone)) {
            PlacementModifier filter = decoration.value().placement().getFirst();
            PlacementContext cultivation = new PlacementContext(level, generator, Optional.of(decoration.value()));
            PlacementContext vanilla = new PlacementContext(level, level.getChunkSource().getGenerator(), Optional.of(decoration.value()));
            RandomSource placementRandom = RandomSource.create(41777);
            helper.assertTrue(filter.getPositions(cultivation, placementRandom, BlockPos.ZERO).count() == 1
                            && filter.getPositions(vanilla, placementRandom, BlockPos.ZERO).findAny().isEmpty(),
                    "Cultivation decoration must stop at the placement filter in a vanilla generator");
        }
        List<Holder<StructureSet>> sets = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, 41777).possibleStructureSets();
        for (String name : new String[]{"small", "medium", "large", "large_district", "enormous", "enormous_district"})
            helper.assertTrue(sets.stream().anyMatch(s -> s.unwrapKey().orElseThrow().identifier().equals(Sect.id(name))), "Missing sect structure set " + name);
        checkSiting(helper, generator, random, plan);
        helper.succeed();
    }

    private static void checkContinents(GameTestHelper helper, CultivationRealmPlan plan) {
        ArrayList<CultivationRealmPlan.Site> sites = new ArrayList<>();
        for (int gz = -12; gz <= 12; gz++)
            for (int gx = -12; gx <= 12; gx++) {
                CultivationRealmPlan.Site site = plan.site(gx, gz);
                if (site == null) continue;
                for (CultivationRealmPlan.Site other : sites) {
                    double distance = Math.hypot(site.centerX() - other.centerX(), site.centerZ() - other.centerZ());
                    helper.assertTrue(distance >= 2 * Math.max(site.reach(), other.reach()) + 3072,
                            "Two continent envelopes closed the ocean passage or crossed a Voronoi boundary");
                }
                sites.add(site);
            }
        helper.assertTrue(sites.size() >= 20 && sites.size() < 100, "Expected continents interspersed with open ocean");
        CultivationRealmPlan fresh = plan.independentSurvey();
        for (CultivationRealmPlan.Site site : sites.reversed())
            helper.assertTrue(site.equals(fresh.site(site.gridX(), site.gridZ())), "Continent depended on search order");
        for (int z = -180000; z <= 180000; z += 15973)
            for (int x = -180000; x <= 180000; x += 17219) {
                CultivationRealmPlan.Site owner = plan.plateAt(x, z);
                long best = Long.MAX_VALUE;
                for (CultivationRealmPlan.Site candidate : sites) {
                    long dx = x - candidate.centerX(), dz = z - candidate.centerZ();
                    best = Math.min(best, dx * dx + dz * dz);
                }
                long dx = x - owner.centerX(), dz = z - owner.centerZ();
                helper.assertTrue(dx * dx + dz * dz == best && owner.equals(fresh.plateAt(x, z)),
                        "Voronoi owner disagreed with the nearest center");
                CultivationRealmPlan.Site land = plan.siteAt(x, z);
                helper.assertTrue(land == null || land.equals(owner), "Terrain envelope crossed into another plate");
            }
        CultivationRealmPlan.Site origin = plan.site(0, 0), near = plan.nearestSite(0, 0, origin);
        int x = (int) ((origin.centerX() + near.centerX()) / 2), z = (int) ((origin.centerZ() + near.centerZ()) / 2);
        int dx = 32 * Long.signum(near.centerX() - origin.centerX());
        int dz = 32 * Long.signum(near.centerZ() - origin.centerZ());
        helper.assertTrue(origin.equals(plan.plateAt(x - dx, z - dz)) && near.equals(plan.plateAt(x + dx, z + dz)),
                "The open-ocean bisector must change plate ownership");
        CultivationRealmPlan overview = plan.independentSurvey();
        PlateCartography.Chart chart = overview.plateChart(x, z);
        int oldReach = 2 * CultivationRealmPlan.SPACING;
        helper.assertTrue(chart.reach() == 3 * CultivationRealmPlan.SPACING && chart.sites().stream().anyMatch(site -> {
            long distance = Math.max(Math.abs(site.centerX() - x), Math.abs(site.centerZ() - z));
            return distance > oldReach && distance <= chart.reach();
        }), "The wider overview must include additional mainland centers");
        helper.assertTrue(new HashSet<>(chart.sites()).containsAll(List.of(origin, near)) && chart.edges().size() > 1,
                "A map opened over deep ocean must show both surrounding plates and their borders");
        helper.assertTrue(chart.land().length == PlateCartography.SIZE * PlateCartography.SIZE
                        && chart.land()[PlateCartography.SIZE * (PlateCartography.SIZE / 2) + PlateCartography.SIZE / 2] == PlateCartography.OCEAN,
                "Plate map must show deep ocean at the bisector");
        int mainland = 0;
        for (int row = 0; row < PlateCartography.SIZE; row += 8) {
            for (int col = 0; col < PlateCartography.SIZE; col += 8) {
                int bx = x + PlateCartography.offset(col, chart.reach()), bz = z + PlateCartography.offset(row, chart.reach());
                if (plan.mainlandAt(bx, bz) == null) continue;
                mainland++;
                helper.assertTrue(chart.land()[row * PlateCartography.SIZE + col] == PlateCartography.LAND,
                        "Plate outline lost mainland at " + bx + ", " + bz);
            }
        }
        helper.assertTrue(mainland > 80, "The overview must sample multiple mainland outlines");
        ByteBuf plateBuffer = Unpooled.buffer();
        try {
            PlateMapS2CPayload packet = new PlateMapS2CPayload(x, z, chart.reach(), chart.land(), chart.edges(), List.of());
            PlateMapS2CPayload.STREAM.encode(plateBuffer, packet);
            PlateMapS2CPayload decoded = PlateMapS2CPayload.STREAM.decode(plateBuffer);
            helper.assertTrue(decoded.reach() == chart.reach() && Arrays.equals(decoded.land(), chart.land())
                    && decoded.edges().equals(chart.edges()), "The larger plate map must survive the network codec");
        } finally {
            plateBuffer.release();
        }
        for (PlateCartography.Edge edge : chart.edges()) {
            double length = Math.hypot(edge.toX() - edge.fromX(), edge.toZ() - edge.fromZ());
            if (length < 200) continue;
            int mx = (edge.fromX() + edge.toX()) / 2, mz = (edge.fromZ() + edge.toZ()) / 2;
            int nx = (int) Math.round(24 * (edge.toZ() - edge.fromZ()) / length);
            int nz = (int) Math.round(24 * (edge.toX() - edge.fromX()) / length);
            CultivationRealmPlan.Site a = plan.plateAt(mx + nx, mz - nz);
            CultivationRealmPlan.Site b = plan.plateAt(mx - nx, mz + nz);
            helper.assertTrue(!Objects.equals(a, b),
                    "The chart drew a boundary without a change of Voronoi owner: " + edge + " is in " + a
                            + " at " + mx + ", " + mz + " with normal " + nx + ", " + nz);
        }
        PlateCartography.Chart border = plan.independentSurvey().plateChart(Level.MAX_LEVEL_SIZE - 256, Level.MAX_LEVEL_SIZE - 256);
        helper.assertTrue(border.land()[border.land().length - 1] == PlateCartography.OUTSIDE,
                "The plate map must distinguish the area beyond the world limit");
        for (int direction : new int[]{-1, 1}) {
            CultivationRealmPlan.Column open = plan.sample(x + direction * dx, z + direction * dz);
            helper.assertTrue(open.zone() == CultivationRealmPlan.Zone.ENDLESS_SEA && open.floor() < 40,
                    "The plate border must stay deep ocean");
        }
    }

    private static void checkSiting(GameTestHelper helper, CultivationRealmChunkGenerator generator, RandomState random, CultivationRealmPlan plan) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), 41777, new ChunkPos(0, 0), level, biome -> true);
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        double previousDistance = Double.POSITIVE_INFINITY;
        for (String tier : new String[]{"small", "medium", "large", "enormous"}) {
            Structure structure = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(tier))).value();
            JsonElement encoded = Structure.DIRECT_CODEC.encodeStart(ops, structure).getOrThrow();
            CultivationSiting siting = CultivationSiting.FIELD.codec().parse(ops, encoded).getOrThrow();
            int count = 0;
            double distance = 0;
            for (int z = -1000; z <= 1000; z += 13)
                for (int x = -1000; x <= 1000; x += 13) {
                    ChunkPos root = new ChunkPos(x, z);
                    int bx = root.getMiddleBlockX(), bz = root.getMiddleBlockZ();
                    CultivationRealmPlan.DomainCenter center = plan.domainCenterAt(bx, bz);
                    if (center == null || !siting.allows(context, root)) continue;
                    count++;
                    distance += center.relativeDistance(bx, bz);
                }
            helper.assertTrue(count > 0 && distance / count < previousDistance,
                    "Larger sects must favor positions closer to their own domain centers: " + tier);
            previousDistance = distance / count;
        }
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = generator.createState(sets, random, 41777);
        StructurePlacement placement = sets.getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("large"))).value().placement();
        helper.assertTrue(placement.isStructureChunk(state, -79, -99) && !placement.isStructureChunk(state, -74, -80),
                "Cultivation generation must use the same jittered root grid as the survey");
    }

    private static int[] islandSpans(CultivationRealmPlan plan, int x, int z, int radius, double cos, double sin) {
        int minX = radius, minZ = radius, maxX = -radius, maxZ = -radius;
        for (int dz = -radius; dz <= radius; dz += 4)
            for (int dx = -radius; dx <= radius; dx += 4) {
                int worldX = x + (int) Math.round(dx * cos - dz * sin);
                int worldZ = z + (int) Math.round(dx * sin + dz * cos);
                if (!plan.sample(worldX, worldZ).island()) continue;
                minX = Math.min(minX, dx);
                minZ = Math.min(minZ, dz);
                maxX = Math.max(maxX, dx);
                maxZ = Math.max(maxZ, dz);
            }
        return new int[]{maxX - minX, maxZ - minZ};
    }

    private static CultivationRealmPlan.Site findContinent(CultivationRealmPlan plan, int count) {
        for (int gz = -24; gz <= 24; gz++)
            for (int gx = -24; gx <= 24; gx++) {
                CultivationRealmPlan.Site site = plan.site(gx, gz);
                if (site != null && site.domainCount() == count) return site;
            }
        throw new AssertionError("Missing reference continent of size " + count);
    }

    private static void checkSectCapacity(GameTestHelper helper, CultivationRealmPlan plan, CultivationRealmPlan.Site continent) {
        RegistryAccess registry = helper.getLevel().registryAccess();
        StructureSet set = registry.lookupOrThrow(Registries.STRUCTURE_SET)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("small"))).value();
        RandomSpreadStructurePlacement spread = (RandomSpreadStructurePlacement) set.placement();
        HolderSet<Biome> allowed = set.structures().getFirst().structure().value().biomes();
        Registry<Biome> biomes = registry.lookupOrThrow(Registries.BIOME);
        Map<Integer, Integer> candidates = new HashMap<>();
        int center = Math.toIntExact(continent.centerX()) / 16, centerZ = Math.toIntExact(continent.centerZ()) / 16;
        int half = Math.ceilDiv(continent.reach(), 16);
        for (int gx = Math.floorDiv(center - half, spread.spacing()); gx <= Math.floorDiv(center + half, spread.spacing()); gx++) {
            for (int gz = Math.floorDiv(centerZ - half, spread.spacing()); gz <= Math.floorDiv(centerZ + half, spread.spacing()); gz++) {
                ChunkPos chunk = spread.getPotentialStructureChunk(41777, gx * spread.spacing(), gz * spread.spacing());
                CultivationRealmPlan.Column col = plan.sample(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ());
                if (!continent.equals(col.continent()) || col.domain() < 0) continue;
                if (allowed.contains(biomes.getOrThrow(col.zone().defaultBiome())))
                    candidates.merge(col.domain(), 1, Integer::sum);
            }
        }
        int maximum = candidates.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        helper.assertTrue(maximum >= 30, "No domain has room for dozens of small sect candidates");
        Sect.LOGGER.info("Cultivation realm seed 41777, continent {} small sect candidates by domain (zero-based): {}", continent, candidates);
    }
}
