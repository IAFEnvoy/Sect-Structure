package com.iafenvoy.mxt.sect.world.site;

import com.google.gson.JsonParser;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.*;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.mojang.serialization.JsonOps;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.*;

@EventBusSubscriber
public final class SiteFixture {
    private static final SectSiteAppearance RUINS = new SectSiteAppearance(SectSiteState.ABANDONED,
            Optional.empty(), Optional.of(Sect.id("ruined")), 42L);

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, Sect.id("site_appearance"), () -> SiteFixture::test);
    }

    @SubscribeEvent
    public static void tests(RegisterGameTestsEvent event) {
        var env = event.registerEnvironment(Sect.id("site_fixture"));
        var key = Sect.id("site_appearance");
        event.registerTest(key, new FunctionGameTestInstance(ResourceKey.create(Registries.TEST_FUNCTION, key),
                new TestData<>(env, Sect.id("roads/road_joint_1"), 100, 0, true)));
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sectruins").executes(ctx -> {
            var source = ctx.getSource();
            var level = source.getLevel();
            if (!SectApi.supports(level)) return 0;
            var id = new ContinentId(0, 0, level.dimension());
            SectApi.sects(level, id).thenAccept(list -> {
                Map<SectSiteId, SectSiteAppearance> entries = new HashMap<>();
                for (var info : list) if (info.status() == SectInfo.Status.PLANNED) {
                    entries.put(SectSiteId.of(info), RUINS);
                    if (entries.size() <= 6) source.sendSuccess(() -> Component.literal(info.tier() + " " + info.position()), false);
                }
                SectApi.publishSites(level, Sect.id("fixture"), entries);
                source.sendSuccess(() -> Component.literal("Published: " + entries.size()), false);
            });
            return 1;
        }));
    }

    private static void test(GameTestHelper helper) {
        var level = helper.getLevel();
        var registries = level.registryAccess();
        var live = level.getChunkSource().getGeneratorState();
        long seed = -7495830396461031125L;
        CultivationRealmChunkGenerator generator;
        try (var reader = level.getServer().getResourceManager().openAsReader(Sect.id("dimension/cultivation.json"))) {
            generator = (CultivationRealmChunkGenerator) LevelStem.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE),
                    JsonParser.parseReader(reader)).getOrThrow().generator();
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        var settings = generator.generatorSettings().value();
        var random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        var state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        // The vanilla test preset has no cultivation level. Bind the synthetic generator to its own snapshot.
        var scope = new SiteSnapshots(level);
        SiteSnapshots.attach(live, scope);
        SiteSnapshots.attach(state, scope);
        try {
            var root = new ChunkPos(-1212, 432);
            var id = new SectSiteId(new ContinentId(0, 0, level.dimension()), new SectInfo.Id(Sect.id("medium"), root));
            var publisher = Sect.id("fixture");
            var manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
            var small = registries.lookupOrThrow(Registries.STRUCTURE).getValue(Sect.id("small"));
            var serialization = StructurePieceSerializationContext.fromLevel(level);
            var height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
            java.util.function.Supplier<StructureStart> generate = () -> {
                var chunk = new ProtoChunk(root, UpgradeData.EMPTY, height, PalettedContainerFactory.create(registries), null);
                generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), level.dimension());
                return Objects.requireNonNull(chunk.getStartForStructure(small), "Missing real retreat");
            };
            var normal = generate.get().createTag(serialization, root);
            helper.assertTrue(!normal.contains("sect:ruin"), "Unpublished start changed");
            var original = new SectInfo(id.start(), id.continent(), SectInfo.Tier.MEDIUM, BlockPos.ZERO,
                    new LocalizedName(Map.of("en_us", "Original")), SectInfo.Status.PLANNED, false);
            var renamed = new LocalizedName(Map.of("en_us", "Ruins", "zh_cn", "故址"));
            SectApi.updateSite(level, publisher, id, new SectSiteAppearance(SectSiteState.ABANDONED,
                    Optional.of(renamed), RUINS.appearanceProfile(), RUINS.decorationSeed()));
            helper.assertTrue(SectApi.siteDisplayName(level, original).equals(renamed), "Missing external localized name");
            SectApi.updateSite(level, Sect.id("a"), id, new SectSiteAppearance(SectSiteState.OCCUPIED, Optional.empty(), Optional.empty(), 2));
            helper.assertTrue(normal.equals(generate.get().createTag(serialization, root)), "Occupied changed layout");
            SectApi.clearSites(level, Sect.id("a"));
            var abandoned = generate.get().createTag(serialization, root);
            helper.assertTrue(abandoned.contains("sect:ruin"), "Medium to small fallback lost logical ID");
            var restored = StructureStart.loadStaticStart(serialization, abandoned, seed);
            SectApi.publishSites(level, publisher, Map.of());
            helper.assertTrue(SectApi.siteDisplayName(level, original).equals(original.name()), "Original name lost");
            helper.assertTrue(!SectApi.isAbandoned(level, id) && restored.createTag(serialization, root).equals(abandoned), "Live edit rewrote start");
            var skin = RuinSkin.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, abandoned.getCompoundOrEmpty("sect:ruin")).getOrThrow();
            abandoned.remove("sect:ruin");
            helper.assertTrue(abandoned.equals(normal), "Appearance changed structure pieces");
            var locks = level.getDataStorage().computeIfAbsent(CampusLocks.TYPE);
            var decisions = locks.decisions;
            helper.assertTrue(decisions.lock(id, () -> skin).equals(decisions.lock(id, () -> RuinSkin.NORMAL)), "Mixed districts");
            var encoded = CampusLocks.CODEC.encodeStart(JsonOps.INSTANCE, locks).getOrThrow();
            var reloaded = CampusLocks.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            helper.assertTrue(skin.equals(reloaded.decisions.lock(id, () -> RuinSkin.NORMAL)), "Lost district lock");
            var sample = new ArrayList<StructureTemplate.StructureBlockInfo>();
            for (int x = -32; x < 32; x++) sample.add(new StructureTemplate.StructureBlockInfo(
                    new BlockPos(x, 100, 11), Blocks.STONE_BRICKS.defaultBlockState(), null));
            skin.place(() -> {
                var forward = RuinSkin.decorate(sample);
                helper.assertTrue(!forward.equals(sample) && forward.equals(RuinSkin.decorate(sample.reversed()).reversed()), "Order-dependent masonry");
            });
            SectApi.updateSite(level, publisher, id, new SectSiteAppearance(SectSiteState.ABANDONED, Optional.empty(), Optional.of(Sect.id("missing")), 1));
            helper.assertTrue(generate.get().createTag(serialization, root).equals(normal), "Unknown profile changed start");
            SectApi.clearSites(level);
            helper.assertTrue(SectApi.siteAppearance(level, id).equals(SectSiteAppearance.DEFAULT), "Clear failed");
            var pos = helper.absolutePos(new BlockPos(1, 5, 1));
            // Two 8x8 halves of the real hall's uninterrupted brick floor straddle a chunk boundary.
            int edge = ChunkPos.containing(pos).getMinBlockX();
            int z = ChunkPos.containing(pos).getMinBlockZ() + 4;
            int y = pos.getY() + 6;
            var hall = com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainHall.onPlatform(
                    level.getStructureManager(), Sect.id("sect/halls/hall_1"), new BlockPos(edge - 16, y - 3, z - 8),
                    net.minecraft.world.level.block.Rotation.NONE, null, null);
            var large = registries.lookupOrThrow(Registries.STRUCTURE).getValue(Sect.id("large"));
            var building = new StructureStart(large, ChunkPos.containing(pos), 0,
                    new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(List.of(hall)));
            var largeId = new SectSiteId(id.continent(), new SectInfo.Id(Sect.id("large"), root));
            SectApi.updateSite(level, publisher, largeId, RUINS);
            var origin = new StructureStart(large, root, 0, new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(List.of(hall)));
            SiteSnapshots.bind(state, origin, Sect.id("large"), Optional.empty());
            var saved = origin.createTag(serialization, root);
            SectApi.clearSites(level);
            var districtKey = Sect.id("large_district");
            var districtType = registries.lookupOrThrow(Registries.STRUCTURE).getValue(districtKey);
            var works = new MountainWorksPiece(List.of(new MountainWorks.Run(edge, z, y, y, MountainWorks.Material.DECK)));
            var data = works.createTag(serialization);
            data.putLong("campus_root", root.pack());
            var districtPos = new ChunkPos(root.x() + 6, root.z());
            var district = new StructureStart(districtType, districtPos, 0,
                    new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(List.of(new MountainWorksPiece(data), hall)));
            SiteSnapshots.bind(state, district, districtKey, Optional.empty());
            helper.assertTrue(saved.contains("sect:ruin") && saved.getCompoundOrEmpty("sect:ruin").equals(
                    district.createTag(serialization, districtPos).getCompoundOrEmpty("sect:ruin")), "District ignored primary lock");
            var after = StructureStart.loadStaticStart(serialization, saved, seed);
            java.util.function.BiConsumer<StructureStart, Integer> half = (start, x) -> start.placeInChunk(level, manager,
                    generator, RandomSource.create(6), new net.minecraft.world.level.levelgen.structure.BoundingBox(
                    x, y, z, x + 7, y, z + 7), ChunkPos.containing(new BlockPos(x, y, z)));
            java.util.function.Supplier<List<net.minecraft.world.level.block.state.BlockState>> floor = () ->
                    BlockPos.betweenClosedStream(edge - 8, y, z, edge + 7, y, z + 7).map(level::getBlockState).toList();
            half.accept(origin, edge - 8);
            half.accept(after, edge);
            var aged = floor.get();
            helper.assertTrue(aged.stream().filter(b -> b.is(Blocks.MOSSY_STONE_BRICKS) || b.is(Blocks.CRACKED_STONE_BRICKS)).count() > 64,
                    "Hall did not weather across chunks");
            half.accept(building, edge);
            half.accept(building, edge - 8);
            helper.assertTrue(floor.get().stream().allMatch(b -> b.is(Blocks.STONE_BRICKS)), "Normal hall changed");
            half.accept(after, edge);
            half.accept(after, edge - 8);
            helper.assertTrue(aged.equals(floor.get()), "Hall changed after reverse order and reload");
            var template = new StructureTemplate();
            level.setBlock(pos, Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 2);
            template.fillFromWorld(level, pos, new Vec3i(1, 1, 1), false, List.of());
            Runnable place = () -> template.placeInWorld(level, pos, pos, new StructurePlaceSettings(), RandomSource.create(5), 2);
            skin.place(place);
            helper.assertTrue(level.getBlockState(pos).is(Blocks.POLISHED_ANDESITE), "Template lighting not aged");
            place.run();
            helper.assertTrue(level.getBlockState(pos).is(Blocks.OCHRE_FROGLIGHT), "Leaked placement scope");
            SectApi.updateSite(level, publisher, id, RUINS);
            SiteSnapshots.detach(live);
            helper.assertTrue(!SectApi.isAbandoned(level, id), "Detached state leaked");
            SiteSnapshots.attach(live, new SiteSnapshots(level));
            helper.assertTrue(!SectApi.isAbandoned(level, id), "New logical snapshot inherited old values");
            helper.succeed();
        } finally {
            SiteSnapshots.detach(state);
            SiteSnapshots.detach(live);
        }
    }
}
