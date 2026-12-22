package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.gametest.cultivation.CityGameTests;
import com.iafenvoy.mxt.sect.gametest.cultivation.CultivationRealmGameTests;
import com.iafenvoy.mxt.sect.gametest.cultivation.MountainPhaseGameTests;
import com.iafenvoy.mxt.sect.gametest.road.BridgeGameTests;
import com.iafenvoy.mxt.sect.gametest.road.CountyNetworkGameTests;
import com.iafenvoy.mxt.sect.gametest.road.RoadGameTests;
import com.iafenvoy.mxt.sect.gametest.structure.DistrictGameTests;
import com.iafenvoy.mxt.sect.gametest.structure.JigsawGameTests;
import com.iafenvoy.mxt.sect.gametest.structure.LightingGameTests;
import com.iafenvoy.mxt.sect.gametest.structure.TerrainGameTests;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Consumer;

public final class SectGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS = DeferredRegister.create(Registries.TEST_FUNCTION, "sect");
    private static final List<Test> TESTS = List.of(
            new Test("cultivation_realm_geography", CultivationRealmGameTests::geography),
            new Test("cultivation_realm_settings", CultivationRealmGameTests::settings),
            new Test("cultivation_realm_plate_scaling", CultivationRealmGameTests::plateScaling),
            new Test("cultivation_realm_domain_limits", CultivationRealmGameTests::domainLimits),
            new Test("cultivation_realm_salt", CultivationRealmGameTests::salt),
            new Test("cultivation_realm_relief", CultivationRealmGameTests::relief),
            new Test("cultivation_realm_lake_water", CultivationRealmGameTests::lakeWater),
            new Test("cultivation_realm_lake_shore", CultivationRealmGameTests::lakeShore),
            new Test("cultivation_realm_water_biomes", CultivationRealmGameTests::waterBiomes),
            new Test("cultivation_realm_tributaries", CultivationRealmGameTests::tributaries),
            new Test("cultivation_realm_river_sources", CultivationRealmGameTests::riverSources),
            new Test("cultivation_realm_estuary", CultivationRealmGameTests::estuary),
            new Test("cultivation_realm_sect_forecast", CultivationRealmGameTests::sectForecast),
            new Test("cultivation_realm_structure_dimensions", CultivationRealmGameTests::structureDimensions),
            new Test("cultivation_realm_sect_retreat", CultivationRealmGameTests::sectRetreat),
            new Test("cultivation_realm_highland_retreat", CultivationRealmGameTests::highlandRetreat),
            new Test("mountain_phase_0", MountainPhaseGameTests::phase0),
            new Test("mountain_peak_data", MountainPhaseGameTests::peakData),
            new Test("mountain_peak_map_marker", MountainPhaseGameTests::peakMapMarker),
            new Test("mountain_phase_1", MountainPhaseGameTests::phase1),
            new Test("mountain_phase_2", MountainPhaseGameTests::phase2),
            new Test("mountain_phase_3", MountainPhaseGameTests::phase3),
            new Test("mountain_phase_4", MountainPhaseGameTests::phase4),
            new Test("mountain_phase_5", MountainPhaseGameTests::phase5),
            new Test("mountain_terrace_railings", "sect/halls/hall_1", MountainPhaseGameTests::terraceRailings),
            new Test("mountain_retaining_wall", "sect/halls/hall_1", MountainPhaseGameTests::retainingWall),
            new Test("mountain_phase_6", MountainPhaseGameTests::phase6),
            new Test("mountain_river_grading", CultivationRealmGameTests::riverGrading),
            new Test("mountain_terrain_grading", MountainPhaseGameTests::terrainGrading),
            new Test("mountain_stair_flights", MountainPhaseGameTests::stairFlights),
            new Test("mountain_surface_switchback", MountainPhaseGameTests::surfaceSwitchback),
            new Test("mountain_surface_fold_landings", MountainPhaseGameTests::surfaceFoldLandings),
            new Test("mountain_surface_fallback_landing", MountainPhaseGameTests::surfaceFallbackLanding),
            new Test("mountain_surface_grade_dip", MountainPhaseGameTests::surfaceGradeDip),
            new Test("mountain_surface_boardwalk", MountainPhaseGameTests::surfaceBoardwalk),
            new Test("mountain_surface_corner", MountainPhaseGameTests::surfaceCorner),
            new Test("mountain_surface_half_grade", MountainPhaseGameTests::surfaceHalfGrade),
            new Test("mountain_surface_deep_gap", MountainPhaseGameTests::surfaceDeepGap),
            new Test("mountain_surface_bridge_junction", MountainPhaseGameTests::surfaceBridgeJunction),
            new Test("mountain_valley_bridge", MountainPhaseGameTests::valleyBridge),
            new Test("mountain_surface_fit", "sect/halls/hall_1", MountainPhaseGameTests::surfaceFit),
            new Test("mountain_road_finish", MountainPhaseGameTests::roadFinish),
            new Test("mountain_campus_plateau", MountainPhaseGameTests::plateau),
            new Test("mountain_campus_bamboo", MountainPhaseGameTests::bamboo),
            new Test("mountain_campus_bridge_approach", MountainPhaseGameTests::campusBridgeApproach),
            new Test("mountain_campus_enormous_start", MountainPhaseGameTests::campusStart),
            new Test("mountain_campus_large_start", MountainPhaseGameTests::campusLargeStart),
            new Test("cultivation_realm_mountain_districts", CultivationRealmGameTests::mountainDistricts),
            new Test("cultivation_realm_mountain_recovery", CultivationRealmGameTests::mountainRecovery),
            new Test("cultivation_realm_highland_settlements", CultivationRealmGameTests::highlandSettlements),
            new Test("cultivation_realm_compass", CultivationRealmGameTests::compass),
            new Test("public_geography", CultivationRealmGameTests::publicGeography),
            new Test("cultivation_realm_planning_survey", CultivationRealmGameTests::planningSurvey),
            new Test("cultivation_realm_atlas_priority", CultivationRealmGameTests::atlasPriority),
            new Test("cultivation_realm_atlas", CultivationRealmGameTests::atlas),
            new Test("cultivation_realm_names", CultivationRealmGameTests::names),
            new Test("cultivation_realm_exclusive_names", CultivationRealmGameTests::exclusiveNames),
            new Test("cultivation_realm_grotto", "sect/halls/hall_1", CultivationRealmGameTests::grotto),
            new Test("lighting_county_shop", "city/shop/6", LightingGameTests::countyShop),
            new Test("lighting_hall", "sect/halls/hall_1", LightingGameTests::hall),
            new Test("lighting_arena", "sect/training/training_yard_2", LightingGameTests::arena),
            new Test("lighting_sword_workshop", "sect/training/sword_3", LightingGameTests::swordWorkshop),
            new Test("lighting_street", "roads/streets/campus_street_1", LightingGameTests::street),
            new Test("lighting_dining", "sect/facilities/dining_hall_1", LightingGameTests::dining),
            new Test("small_variants", JigsawGameTests::smallVariants),
            new Test("medium_variants", JigsawGameTests::mediumVariants),
            new Test("city_county", CityGameTests::county),
            new Test("city_county_natural_generation", CityGameTests::countyNaturalGeneration),
            new Test("city_county_parallel_network", CountyNetworkGameTests::parallelNetwork),
            new Test("city_county_coarse_network", CountyNetworkGameTests::network),
            new Test("city_county_nearest_gate", CityGameTests::countyNearestGate),
            new Test("city_county_unified_settlements", CityGameTests::unifiedSettlements),
            new Test("city_county_sparse_domains", CityGameTests::sparseDomains),
            new Test("city_county_road_grading", CityGameTests::countyRoadGrading),
            new Test("city_county_cliff_walk", CityGameTests::countyCliffWalk),
            new Test("city_county_cliff_cut", CityGameTests::countyCliffCut),
            new Test("city_county_cliff_route", CityGameTests::countyCliffRoute),
            new Test("city_county_road_fallback", CityGameTests::countyRoadFallback),
            new Test("city_county_dock", CityGameTests::countyDock),
            new Test("city_county_road_atlas_coverage", CityGameTests::countyRoadAtlasCoverage),
            new Test("city_county_high_bridge", CityGameTests::countyHighBridge),
            new Test("city_county_dry_bridge", CityGameTests::countyDryBridge),
            new Test("city_county_sloped_bridge", CityGameTests::countySlopedBridge),
            new Test("city_county_diagonal_width", CityGameTests::countyDiagonalWidth),
            new Test("city_county_road_merge", CityGameTests::countyRoadMerge),
            new Test("city_county_shared_road_forks", CityGameTests::countySharedRoadForks),
            new Test("city_county_road_vegetation", CityGameTests::countyRoadVegetation),
            new Test("city_county_gate_stairs", CityGameTests::countyGateStairs),
            new Test("city_county_gate_road_connection", CityGameTests::countyGateRoadConnection),
            new Test("graded_road_support_and_fence", RoadGameTests::gradedRoad),
            new Test("smooth_district_road", RoadGameTests::smoothDistrictRoad),
            new Test("smooth_local_street", RoadGameTests::smoothLocalStreet),
            new Test("open_side_exits", RoadGameTests::openSideExits),
            new Test("bridge_and_foundations", BridgeGameTests::bridgeAndFoundations),
            new Test("bridges_before_junctions", BridgeGameTests::bridgesBeforeJunctions),
            new Test("coastal_bridge_seam", BridgeGameTests::coastalBridgeSeam),
            new Test("terrace_elevations", TerrainGameTests::terraceElevations),
            new Test("district_terrace_edges", TerrainGameTests::districtTerraceEdges),
            new Test("building_terrace_edges", TerrainGameTests::buildingTerraceEdges),
            new Test("district_shortcuts", RoadGameTests::districtShortcuts),
            new Test("mountain_switchback_landing", RoadGameTests::mountainSwitchback),
            new Test("mountain_road_fill_limit", RoadGameTests::mountainRoadFillLimit),
            new Test("village_spacing", JigsawGameTests::villageSpacing),
            new Test("snow_on_paving", TerrainGameTests::snowOnPaving),
            new Test("structure_generation_snow", TerrainGameTests::structureGenerationSnow),
            new Test("flat_districts", DistrictGameTests::flatDistricts),
            new Test("enormous_districts", DistrictGameTests::enormousDistricts),
            new Test("mountain_districts", DistrictGameTests::mountainDistricts)
    );

    private SectGameTests() {
    }

    public static void register(IEventBus bus) {
        for (Test test : TESTS) {
            FUNCTIONS.register(test.name(), test::body);
        }
        FUNCTIONS.register(bus);
        bus.addListener(SectGameTests::registerTests);
    }

    private static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(Sect.id("worldgen"));
        for (Test test : TESTS) {
            Identifier name = Sect.id(test.name());
            TestData<Holder<TestEnvironmentDefinition<?>>> info = new TestData<>(environment, Sect.id(test.structure()), 100, 0, true);
            event.registerTest(name, new FunctionGameTestInstance(ResourceKey.create(Registries.TEST_FUNCTION, name), info));
        }
    }

    public record Test(String name, String structure, Consumer<GameTestHelper> body) {
        Test(String name, Consumer<GameTestHelper> body) {
            this(name, "roads/road_joint_1", body);
        }
    }
}
