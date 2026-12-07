package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Seeded geography in block coordinates. All queries, including overview maps, are independent of chunks.
 */
public final class CultivationRealmPlan {
    public static final int SPACING = CultivationRealmSettings.DEFAULT.continentSpacing();
    public static final int CONTINENT_SEARCH_RADIUS = 9;
    static final int MAINLAND_LIMIT = 24576; // At the reference size of 14 domains.
    static final int ISLAND_BELT = 4608;
    public static final int SEA = 63; // First air block over still water.
    public static final int INLAND_LAKE_LEVEL = SEA + 8; // First air block over a closed lake.
    public static final int LOWEST_LAKE_WATER = INLAND_LAKE_LEVEL - 14;
    private static final double LAKE_RIM = INLAND_LAKE_LEVEL + 2.5;
    private static final int LAKE_BANK_WIDTH = 64;
    private final long seed;
    private final CultivationRealmSettings settings;
    private final ContinentPlates plates;
    private final Cache<Long, Continent> continents = CacheBuilder.newBuilder().maximumSize(12).build();
    private final Cache<Long, Region> regions = CacheBuilder.newBuilder().maximumSize(12).build();
    private volatile @Nullable Region recentRegion;
    private volatile @Nullable Continent recent;
    private final double seaPhase;

    public CultivationRealmPlan(long seed) {
        this(seed, CultivationRealmSettings.DEFAULT);
    }

    public CultivationRealmPlan(long seed, CultivationRealmSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.plates = new ContinentPlates(seed, settings, this.drawOrigin(this.siteRandom(0, 0)));
        this.seaPhase = new Random(seed).nextDouble() * Math.TAU;
    }

    public String atlasCacheSuffix() {
        return this.settings.atlasCacheSuffix();
    }

    /**
     * Independent caches for background surveys that must not hold chunk-generation locks.
     */
    public CultivationRealmPlan independentSurvey() {
        return new CultivationRealmPlan(this.seed, this.settings);
    }

    public record Site(int gridX, int gridZ, long centerX, long centerZ, int domainCount, int reach, double landScale) {
        private boolean contains(long x, long z) {
            long dx = x - this.centerX, dz = z - this.centerZ;
            return dx * dx + dz * dz <= (long) this.reach * this.reach;
        }
    }

    private record Region(int x, int z, List<Site> sites) {
    }

    /**
     * Radius of a circle with the same dry-land area as this domain. Coordinates are in blocks.
     */
    public record DomainCenter(long x, long z, double radius) {
        public double relativeDistance(int blockX, int blockZ) {
            return Math.hypot(blockX - this.x, blockZ - this.z) / this.radius;
        }
    }

    public @Nullable DomainCenter domainCenterAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0) return null;
        DomainGrid grid = land.domains.get();
        return grid.center(land.domainAt(dx, dz, coast, Math.abs(land.river(dx, dz))).id());
    }

    public @Nullable Theme themeAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        return coast < 0 ? null : land.domainAt(dx, dz, coast, Math.abs(land.river(dx, dz))).theme();
    }

    /**
     * Returns the accepted mainland proposed by this cell, or null when another candidate claimed its sea space.
     */
    public @Nullable Site site(int gx, int gz) {
        return this.plates.site(gx, gz);
    }

    public @Nullable Site siteInWorld(int gx, int gz) {
        return this.site(gx, gz);
    }

    public int placementCell(int coordinate) {
        return this.plates.cellAt(coordinate);
    }

    /**
     * Finds the Voronoi owner of land or deep ocean without constructing terrain or loading chunks.
     */
    public @Nullable Site plateAt(int x, int z) {
        return this.plates.nearest(x, z, null);
    }

    public PlateCartography.Chart plateChart(int x, int z) {
        PlateCartography.Region region = this.plates.chart(x, z);
        List<Continent> continents = region.sites().stream().filter(site ->
                Math.abs(site.centerX() - x) <= region.reach() + site.reach()
                        && Math.abs(site.centerZ() - z) <= region.reach() + site.reach()).map(this::newContinent).toList();
        return new PlateCartography.Chart(region.reach(), region.sites(), region.edges(),
                PlateCartography.drawLand(region, x, z, continents));
    }

    private static long key(int gx, int gz) {
        return ((long) gx << 32) | Integer.toUnsignedLong(gz);
    }

    private long siteSeed(int gx, int gz) {
        return HashCommon.murmurHash3(this.seed ^ HashCommon.murmurHash3(key(gx, gz)));
    }

    private Random siteRandom(int gx, int gz) {
        return new Random(this.siteSeed(gx, gz));
    }

    static int reach(double landScale) {
        return (int) Math.ceil(MAINLAND_LIMIT * landScale) + ISLAND_BELT;
    }

    private ContinentPlates.Center drawOrigin(Random random) {
        int count = random.nextInt(this.settings.minDomains(), this.settings.maxDomains() + 1);
        return new ContinentPlates.Center(0, 0, random.nextInt(-640, 641), random.nextInt(-640, 641), count);
    }

    private Region region(int gx, int gz) {
        Region last = this.recentRegion;
        if (last != null && last.x == gx && last.z == gz) return last;
        Region region = this.regions.asMap().computeIfAbsent(key(gx, gz), ignored -> {
            long west = this.plates.cellStart(gx), north = this.plates.cellStart(gz);
            int size = this.plates.cellSize(), radius = this.plates.cellsForReach();
            ArrayList<Site> sites = new ArrayList<>();
            for (int dz = -radius; dz <= radius; dz++)
                for (int dx = -radius; dx <= radius; dx++) {
                    Site site = this.siteInWorld(gx + dx, gz + dz);
                    if (site != null && site.contains(Math.clamp(site.centerX, west, west + size - 1),
                            Math.clamp(site.centerZ, north, north + size - 1))) sites.add(site);
                }
            return new Region(gx, gz, List.copyOf(sites));
        });
        this.recentRegion = region;
        return region;
    }

    public enum Zone implements StringRepresentable {
        BAMBOO_VALLEY(Biomes.BAMBOO_JUNGLE), CLOUD_PINE_HIGHLANDS(Biomes.WINDSWEPT_FOREST),
        FROSTSTONE_PEAKS(Biomes.FROZEN_PEAKS), GREEN_RIVER(Biomes.RIVER), TIDAL_SHORE(Biomes.BEACH),
        FORBIDDEN_LAND(Biomes.BASALT_DELTAS), SHALLOW_SEA(Biomes.OCEAN), ENDLESS_SEA(Biomes.DEEP_OCEAN),
        FROSTPINE_VALLEY(Biomes.SNOWY_TAIGA), FROZEN_RIVER(Biomes.FROZEN_RIVER),
        OCHRE_DUNES(Biomes.DESERT), SUNBAKED_MESA(Biomes.BADLANDS),
        FORBIDDEN_CRIMSON_FOREST(Biomes.CRIMSON_FOREST), FORBIDDEN_WARPED_FOREST(Biomes.WARPED_FOREST),
        FORBIDDEN_SOUL_SAND_VALLEY(Biomes.SOUL_SAND_VALLEY), FORBIDDEN_NETHER_WASTES(Biomes.NETHER_WASTES);

        static final List<Zone> FORBIDDEN_ZONES = List.of(FORBIDDEN_LAND, FORBIDDEN_CRIMSON_FOREST,
                FORBIDDEN_WARPED_FOREST, FORBIDDEN_SOUL_SAND_VALLEY, FORBIDDEN_NETHER_WASTES);
        public static final Codec<Zone> CODEC = Codec.withAlternative(StringRepresentable.fromEnum(Zone::values),
                Codec.stringResolver(zone -> "blazing_forbidden_land", name ->
                        name.equals("blazing_forbidden_land") ? FORBIDDEN_LAND : null));
        private final String serializedName = this.name().toLowerCase(Locale.ROOT);
        private final ResourceKey<Biome> defaultBiome;

        Zone(ResourceKey<Biome> defaultBiome) {
            this.defaultBiome = defaultBiome;
        }

        public ResourceKey<Biome> defaultBiome() {
            return this.defaultBiome;
        }

        public boolean isForbidden() {
            return FORBIDDEN_ZONES.contains(this);
        }

        @Override
        public @NonNull String getSerializedName() {
            return this.serializedName;
        }
    }

    public enum Theme {
        TEMPERATE(1), FROZEN(1), DESERT(1), FORBIDDEN(4.5);

        final double travelCost;

        Theme(double travelCost) {
            this.travelCost = travelCost;
        }
    }

    /**
     * Solid surface Y. Islands have a continent of origin but no mainland domain.
     */
    public record Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme,
                         boolean island, boolean inlandLake) {
        public Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme, boolean island) {
            this(floor, zone, continent, domain, theme, island, false);
        }
    }

    /**
     * First water block above the planned bed, or the lake level where there is no water column.
     */
    public int inlandLakeWaterStart(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return INLAND_LAKE_LEVEL;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast >= 0 || land.mainland.lakeCoverage(dx, dz) < .5) return INLAND_LAKE_LEVEL;
        Column column = this.sample(x, z);
        return column.inlandLake ? Math.min(INLAND_LAKE_LEVEL, Mth.ceil(column.floor + .5)) : INLAND_LAKE_LEVEL;
    }

    private @Nullable Continent continentAt(int x, int z) {
        Site site = this.siteAt(x, z);
        if (site == null) return null;
        Continent last = this.recent;
        if (last != null && last.site.equals(site)) return last;
        Continent land = this.continents.asMap().computeIfAbsent(key(site.gridX, site.gridZ), ignored -> this.newContinent(site));
        this.recent = land;
        return land;
    }

    public Column sample(int x, int z) {
        Continent land = this.continentAt(x, z);
        double seabed = 17 + 4 * Math.sin(x / 211.0 + this.seaPhase) * Math.cos(z / 189.0 - this.seaPhase);
        if (land == null) return ocean(seabed);
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        double lakeCoverage = coast < LAKE_BANK_WIDTH ? land.mainland.lakeCoverage(dx, dz) : 0;
        if (coast < 0) {
            double width = land.shallowSeaWidth(dx, dz);
            boolean lake = lakeCoverage >= .5, shallow = coast >= -width || lake;
            double mainlandFloor = shelf(coast, width, seabed);
            if (lakeCoverage > 0) {
                double depth = 14 + 2 * Math.sin(dx / 190.0) * Math.cos(dz / 240.0);
                // A bank follows the shoreline. A second lip closes gaps at the coarse lake-mask boundary.
                double bank = Math.min(smooth(-coast / 96), smooth((lakeCoverage - .5) / .35));
                mainlandFloor = Mth.lerp(smooth(lakeCoverage * 2), mainlandFloor, LAKE_RIM - depth * bank);
            }
            for (Island island : land.islands.get()) {
                double ix = dx - island.x, iz = dz - island.z;
                double limit = island.radius + 2 * land.islandShelfWidth;
                if (Math.abs(ix) > limit || Math.abs(iz) > limit) continue;
                double distance = island.coast(ix, iz);
                if (distance <= -2 * land.islandShelfWidth) continue;
                double floor = distance < 0 ? Math.max(mainlandFloor, shelf(distance, land.islandShelfWidth, seabed))
                        : SEA - 0.5 + land.localRelief.island(dx, dz, distance);
                if (lake) floor = Math.max(floor, distance < 0 ? mainlandFloor : LAKE_RIM);
                Zone zone = distance < -land.islandShelfWidth && !shallow ? Zone.ENDLESS_SEA : distance < 0 ? Zone.SHALLOW_SEA
                        : distance < 12 ? Zone.TIDAL_SHORE : Zone.CLOUD_PINE_HIGHLANDS;
                return new Column(floor, zone, land.site, -1, null, distance >= 0, lake && distance < 0);
            }
            return shallow ? new Column(mainlandFloor, Zone.SHALLOW_SEA, land.site, -1, null, false, lake) : ocean(mainlandFloor);
        }
        double lakeBank = smooth(lakeCoverage * 2) * (1 - smooth(coast / LAKE_BANK_WIDTH));
        return land.column(dx, dz, coast, lakeBank);
    }

    /**
     * Finds the terrain envelope inside its Voronoi plate. Land and shelf disks fit entirely inside their plates.
     */
    public @Nullable Site siteAt(int x, int z) {
        int gx = this.placementCell(x), gz = this.placementCell(z);
        for (Site site : this.region(gx, gz).sites) if (site.contains(x, z)) return site;
        return null;
    }

    /**
     * Classifies mainland without sampling the height field or assigning domains.
     */
    public @Nullable Site mainlandAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        return land != null && land.coast(x - land.site.centerX, z - land.site.centerZ) >= 0 ? land.site : null;
    }

    /**
     * Lists mainland centers in the command's square search area.
     */
    public List<Site> nearbySites(int x, int z) {
        int gx = this.placementCell(x), gz = this.placementCell(z);
        ArrayList<Site> sites = new ArrayList<>();
        for (int dz = -CONTINENT_SEARCH_RADIUS; dz <= CONTINENT_SEARCH_RADIUS; dz++)
            for (int dx = -CONTINENT_SEARCH_RADIUS; dx <= CONTINENT_SEARCH_RADIUS; dx++) {
                Site site = this.siteInWorld(gx + dx, gz + dz);
                if (site != null) sites.add(site);
            }
        return List.copyOf(sites);
    }

    /**
     * Finds the closest mainland center, optionally excluding the current one.
     */
    public @Nullable Site nearestSite(int x, int z, @Nullable Site excluded) {
        return this.plates.nearest(x, z, excluded);
    }

    public byte[] drawAtlas(Site site) {
        return ContinentCartography.draw(this.continentForAtlas(site));
    }

    public List<Theme> atlasThemes(Site site) {
        return this.continentForAtlas(site).domains.get().themes();
    }

    private Continent continentForAtlas(Site site) {
        if (!site.equals(this.site(site.gridX, site.gridZ))) throw new IllegalArgumentException("Unknown continent");
        // A background survey must never hold the memoization locks used by chunk generation.
        return this.newContinent(site);
    }

    private Continent newContinent(Site site) {
        Random random = this.siteRandom(site.gridX, site.gridZ);
        if (site.gridX == 0 && site.gridZ == 0) this.drawOrigin(random);
        return new Continent(site, random, this.settings);
    }

    private static Column ocean(double floor) {
        return new Column(floor, Zone.ENDLESS_SEA, null, -1, null, false);
    }

    private static double shelf(double coast, double width, double seabed) {
        double depth = -coast / width;
        return depth < 1 ? SEA - 0.5 - 13 * smooth(depth) : SEA - 13.5 + (seabed - SEA + 13.5) * smooth(depth - 1);
    }

    public static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    // The tips of the curved spine lie a diameter apart. The circular envelope bounds the full shore.
    record Island(int x, int z, double radius, double cos, double sin,
                  double width, double bend, double twist, double waist) {
        double coast(double dx, double dz) {
            double u = dx * this.cos + dz * this.sin, v = dz * this.cos - dx * this.sin;
            double t = Math.clamp(u / this.radius, -1, 1);
            double spine = this.radius * (1 - t * t) * (this.bend + this.twist * t);
            double thickness = this.width * (1 - this.waist * Math.exp(-9 * t * t));
            return Math.min(this.radius - Math.hypot(u, v),
                    thickness * (this.radius - Math.hypot(u, (v - spine) / thickness)));
        }
    }

    static final class Continent {
        final Site site;
        final double size, phase, angleX, angleZ;
        final int islandShelfWidth;
        private final int shelfWidth;
        private final double shelfVariation;
        final MainlandShape mainland;
        final CultivationRealmRelief localRelief;
        final Supplier<List<Island>> islands;
        final Supplier<DomainGrid> domains;

        Continent(Site site, Random random, CultivationRealmSettings settings) {
            this.site = site;
            this.size = site.landScale;
            this.shelfWidth = settings.shallowSeaWidth();
            this.shelfVariation = Math.min(90, this.shelfWidth * 90.0 / 285);
            this.islandShelfWidth = settings.islandShallowSeaWidth();
            this.phase = random.nextDouble() * Math.TAU;
            double angle = random.nextDouble() * Math.TAU;
            this.angleX = Math.cos(angle);
            this.angleZ = Math.sin(angle);
            this.mainland = new MainlandShape(random, this.size);
            long islandSeed = random.nextLong(), domainSeed = random.nextLong();
            this.localRelief = new CultivationRealmRelief(random.nextLong());
            this.islands = Suppliers.memoize(() -> this.placeIslands(new Random(islandSeed)));
            this.domains = Suppliers.memoize(() -> new DomainGrid(this, new Random(domainSeed)));
        }

        private List<Island> placeIslands(Random random) {
            ArrayList<Island> result = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                double direction = this.phase + Math.TAU * (i + random.nextDouble() * 0.65) / 24;
                double cx = Math.cos(direction), cz = Math.sin(direction);
                double radius = random.nextInt(32, 1025) * 0.5;
                double shoreline = this.mainland.outerShore(cx, cz);
                double gap = i % 3 == 0 ? random.nextInt(1400, 3000) : random.nextInt(280, 660);
                double angle = random.nextDouble() * Math.TAU;
                for (double distance = shoreline + radius + gap;
                     distance <= shoreline + ISLAND_BELT - radius - 2 * this.islandShelfWidth; distance += 256) {
                    int ix = (int) Math.round(distance * cx), iz = (int) Math.round(distance * cz);
                    if (!this.mainland.openWater(ix, iz, radius + 64)) continue;
                    if (result.stream().anyMatch(other ->
                            Math.hypot(ix - other.x, iz - other.z) < radius + other.radius + 4 * this.islandShelfWidth))
                        continue;
                    result.add(new Island(ix, iz, radius, Math.cos(angle), Math.sin(angle),
                            random.nextDouble(0.23, 0.88), random.nextDouble(-0.56, 0.56),
                            random.nextDouble(-0.8, 0.8), random.nextDouble(0, 0.64)));
                    break;
                }
            }
            return List.copyOf(result);
        }

        double coast(double x, double z) {
            return this.mainland.coast(x, z);
        }

        double shallowSeaWidth(int dx, int dz) {
            return this.shelfWidth + this.shelfVariation * Math.sin(dx / 420.0 + this.phase) * Math.cos(dz / 510.0);
        }

        double maxShallowSeaWidth() {
            return this.shelfWidth + this.shelfVariation;
        }

        double river(double x, double z) {
            double u = x * this.angleX + z * this.angleZ, v = z * this.angleX - x * this.angleZ;
            double channel = Math.max(-4100 * this.size, u);
            double lateral = v - this.size * (1450 + 930 * Math.sin(channel / (2450 * this.size) + this.phase) + 320 * Math.sin(channel / (780 * this.size)));
            return u < channel ? Math.copySign(Math.hypot(channel - u, lateral), lateral) : lateral;
        }

        double ridge(double x, double z) {
            double u = x * this.angleX + z * this.angleZ, v = z * this.angleX - x * this.angleZ;
            double distance = Math.abs(u / this.size - 1550 * Math.sin(v / (2700 * this.size) + this.phase) - 400 * Math.sin(v / (810 * this.size)));
            double crest = 76 + 64 * smooth(Math.abs(Math.sin(v / 520 + this.phase)));
            return crest * smooth(1 - distance / 1160);
        }

        DomainGrid.Sample domainAt(int dx, int dz, double coast, double river) {
            // Small bends soften the coarse borders while keeping river crossings on their banks.
            double warp = 90 * smooth(river / 240) * smooth(coast / 480);
            int gx = dx + (int) (warp * Math.sin(dz / 437.0 + this.phase));
            int gz = dz + (int) (warp * Math.sin(dx / 383.0 - this.phase));
            return this.domains.get().sample(gx, gz);
        }

        Column column(int dx, int dz, double coast, double lakeBank) {
            double river = Math.abs(this.river(dx, dz));
            DomainGrid.Sample domain = this.domainAt(dx, dz, coast, river);
            double upland = this.localRelief.land(dx, dz, this.ridge(dx, dz), domain.relief(), domain.desertWeight());
            double bank = smooth((river - 12) / this.localRelief.riverBankWidth(dx, dz));
            double relief = (SEA - 0.5) + smooth(coast / 115) * upland;
            double bed = SEA - 5.5 + 5 * smooth(river / 19);
            double floor = bed + (relief - bed) * bank;
            floor += Math.max(0, LAKE_RIM - floor) * lakeBank;
            Zone zone;
            if (river < 20 && floor < SEA) zone = domain.theme() == Theme.FROZEN ? Zone.FROZEN_RIVER : Zone.GREEN_RIVER;
            else if (coast < 24) zone = Zone.TIDAL_SHORE;
            else if (domain.theme() == Theme.FORBIDDEN) zone = this.domains.get().forbiddenZone(domain.id());
            else {
                double climateHeight = floor + this.localRelief.climateEdge(dx, dz);
                if (domain.theme() == Theme.DESERT) zone = climateHeight > 112 ? Zone.SUNBAKED_MESA : Zone.OCHRE_DUNES;
                else if (domain.theme() == Theme.FROZEN)
                    zone = climateHeight > 135 ? Zone.FROSTSTONE_PEAKS : Zone.FROSTPINE_VALLEY;
                else if (climateHeight > 160) zone = Zone.FROSTSTONE_PEAKS;
                else if (climateHeight > 90) zone = Zone.CLOUD_PINE_HIGHLANDS;
                else zone = Zone.BAMBOO_VALLEY;
            }
            return new Column(floor, zone, this.site, domain.id(), domain.theme(), false);
        }
    }
}
