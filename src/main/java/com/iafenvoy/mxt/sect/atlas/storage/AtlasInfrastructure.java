package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

public final class AtlasInfrastructure extends SavedData {
    public record Village(BlockPos position, AtlasFootprint bounds) {
        private static final Codec<Village> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("position").forGetter(Village::position),
                AtlasFootprint.CODEC.fieldOf("bounds").forGetter(Village::bounds)
        ).apply(i, Village::new));
    }

    public record Reading(long root, Optional<BlockPos> county, List<AtlasRoad> roads,
                          Optional<AtlasFootprint> footprint, Optional<Village> village) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("root").forGetter(Reading::root), BlockPos.CODEC.optionalFieldOf("county").forGetter(Reading::county),
                AtlasRoad.CODEC.listOf().fieldOf("roads").forGetter(Reading::roads),
                AtlasFootprint.CODEC.optionalFieldOf("footprint").forGetter(Reading::footprint),
                Village.CODEC.optionalFieldOf("village").forGetter(Reading::village)
        ).apply(i, Reading::new));

        public Optional<AtlasMarker> marker(AtlasNameRules names, long seed, Identifier dimension) {
            return this.county.map(pos -> AtlasMarker.county(pos, this.root, names.county(seed, dimension, ChunkPos.unpack(this.root)), false, this.footprint));
        }

        public Optional<AtlasMarker> villageMarker(AtlasNameRules names, long seed, Identifier dimension) {
            return this.village.map(value -> AtlasMarker.village(this.root, value.position(), value.bounds(),
                    names.village(seed, dimension, ChunkPos.unpack(this.root))));
        }
    }

    private static final Codec<AtlasInfrastructure> CODEC = Reading.CODEC.listOf().xmap(AtlasInfrastructure::new, data -> List.copyOf(data.readings.values()));
    private final Map<Long, Reading> readings = new TreeMap<>();

    private AtlasInfrastructure() {
        this(List.of());
    }

    private AtlasInfrastructure(List<Reading> readings) {
        readings.forEach(reading -> this.readings.put(reading.root(), reading));
    }

    public static SavedDataType<AtlasInfrastructure> type(ContinentId id, String suffix) {
        return type(id, suffix, "infrastructure_v3");
    }

    public static SavedDataType<AtlasInfrastructure> legacyType(ContinentId id, String suffix) {
        return type(id, suffix, "infrastructure");
    }

    private static SavedDataType<AtlasInfrastructure> type(ContinentId id, String suffix, String prefix) {
        return new SavedDataType<>(Sect.id("atlas/" + prefix + "_" + id.x() + "_" + id.z() + suffix), AtlasInfrastructure::new, CODEC);
    }

    public Iterable<Reading> readings() {
        return this.readings.values();
    }

    public boolean record(Reading reading) {
        if (reading.equals(this.readings.put(reading.root(), reading))) return false;
        this.setDirty();
        return true;
    }

    public static Optional<Reading> read(LevelChunk chunk, RegistryAccess registries, StructureTemplateManager templates) {
        Optional<BlockPos> county = Optional.empty();
        Optional<AtlasFootprint> footprint = Optional.empty();
        Optional<Village> village = Optional.empty();
        List<AtlasRoad> roads = new ArrayList<>();
        var structures = registries.lookupOrThrow(Registries.STRUCTURE);
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid()) continue;
            if (structures.wrapAsHolder(start.getStructure()).is(StructureTags.VILLAGE)) {
                BoundingBox bounds = BoundingBox.encapsulatingBoxes(start.getPieces().stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow();
                village = Optional.of(new Village(start.getPieces().getFirst().getBoundingBox().getCenter(), AtlasFootprint.of(bounds)));
            }
            if (start.getStructure() instanceof CityStructure) {
                for (StructurePiece piece : start.getPieces()) {
                    if (piece instanceof SectStairway stairs) addStairway(roads, stairs);
                    if (!(piece instanceof PoolElementStructurePiece template) || !(template.getElement() instanceof SinglePoolElement element))
                        continue;
                    List<JigsawBlockInfo> sockets = templates.getOrCreate(element.getTemplateLocation()).getJigsaws(template.getPosition(), template.getRotation());
                    Optional<JigsawBlockInfo> center = sockets.stream().filter(socket -> socket.name().equals(Sect.id("city_center"))).findFirst();
                    if (center.isPresent()) {
                        county = Optional.of(center.get().info().pos());
                        footprint = Optional.of(AtlasFootprint.of(piece.getBoundingBox()));
                        for (JigsawBlockInfo gate : sockets) {
                            if (!gate.name().equals(Sect.id("city_gate_exit"))) continue;
                            Direction across = JigsawBlock.getFrontFacing(gate.info().state()).getClockWise();
                            roads.add(AtlasRoad.of(BoundingBox.fromCorners(center.get().info().pos().relative(across, 3),
                                    gate.info().pos().relative(across, -3))));
                        }
                    } else if (sockets.stream().anyMatch(socket -> socket.name().equals(Sect.id("city_road_end")))) {
                        roads.add(AtlasRoad.of(piece.getBoundingBox()));
                    }
                }
            }
        }
        return county.isEmpty() && village.isEmpty() && roads.isEmpty() ? Optional.empty() : Optional.of(new Reading(chunk.getPos().pack(), county,
                roads.stream().distinct().sorted(Comparator.comparingInt(AtlasRoad::minX).thenComparingInt(AtlasRoad::minZ)
                        .thenComparingInt(AtlasRoad::maxX).thenComparingInt(AtlasRoad::maxZ)).toList(), footprint, village));
    }

    private static void addStairway(List<AtlasRoad> roads, SectStairway stairs) {
        Map<Integer, NavigableSet<Integer>> rows = new TreeMap<>();
        stairs.forEachTread(pos -> rows.computeIfAbsent(pos.getZ(), _ -> new TreeSet<>()).add(pos.getX()));
        rows.forEach((z, xs) -> {
            int first = xs.getFirst(), last = first;
            for (int x : xs.tailSet(first, false)) {
                if (x != last + 1) {
                    roads.add(new AtlasRoad(first, z, last, z));
                    first = x;
                }
                last = x;
            }
            roads.add(new AtlasRoad(first, z, last, z));
        });
    }
}
