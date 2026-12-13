package com.iafenvoy.mxt.sect.gametest.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.*;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class JigsawGameTests {
    private static final Identifier PLAZA_DETAIL = Sect.id("plaza_detail");

    private JigsawGameTests() {
    }

    public static void smallVariants(GameTestHelper helper) {
        variants(helper, "small", Set.of("small_plaza", "gate", "hall", "garden_walk", "plaza_small_gardens", "plaza_inlays"));
    }

    public static void mediumVariants(GameTestHelper helper) {
        variants(helper, "medium", Set.of("medium_plaza", "avenue", "inner_hall", "sanctuary", "outer_court", "grand_gate",
                "approach", "plaza_wide_gardens", "plaza_inlays"));
    }

    private static void variants(GameTestHelper helper, String id, Set<String> required) {
        ServerLevel level = helper.getLevel();
        Set<String> names = new HashSet<>();
        // Sample the layout away from the large campus origins at the corners of the placement grid.
        ChunkPos origin = new ChunkPos(44, 44);
        int layouts = 0;
        int largest = 0;
        for (long seed = 0; seed < 192; seed++) {
            StructureStart start = generate(level, id, origin, seed);
            if (!start.isValid()) {
                continue;
            }
            layouts++;
            Set<String> families = templates(start.getPieces());
            helper.assertTrue(families.containsAll(required),
                    "Missing " + id + " main axis for seed " + seed + ": " + families);
            BoundingBox bounds = BoundingBox.encapsulatingBoxes(start.getPieces().stream()
                    .filter(piece -> !(piece instanceof SectTerraceEdge)).map(StructurePiece::getBoundingBox).toList()).orElseThrow();
            largest = Math.max(largest, Math.max(bounds.getXSpan(), bounds.getZSpan()));
            if (id.equals("small")) {
                helper.assertTrue(largest <= 109 && start.getPieces().stream().filter(piece ->
                                piece instanceof PoolElementStructurePiece plaza
                                        && plaza.getElement() instanceof SinglePoolElement element
                                        && family(element.getTemplateLocation()).equals("small_plaza")).count() == 1,
                        "Small sect must stay within 109 blocks and have one main plaza for seed " + seed);
            }
            checkReferences(helper, origin, start.getBoundingBox());
            checkJigsawConnections(helper, start.getPieces(), seed);
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof PoolElementStructurePiece jigsaw && jigsaw.getElement() instanceof SinglePoolElement element) {
                    String path = element.getTemplateLocation().getPath();
                    names.add(path.substring(path.lastIndexOf('/') + 1));
                }
            }
        }
        helper.assertTrue(layouts >= 24, "Too few " + id + " layouts far from villages: " + layouts);
        Sect.LOGGER.info("Tested {} {} layouts, longest side {} blocks", layouts, id, largest);
        for (String type : required) {
            int variants = switch (type) {
                case "small_plaza", "medium_plaza" -> 1;
                case "plaza_small_gardens" -> 9;
                case "plaza_wide_gardens", "plaza_inlays" -> 8;
                default -> 4;
            };
            for (int i = 1; i <= variants; i++) {
                helper.assertTrue(names.contains(type + "_" + i), "Missing weighted draw for " + type + "_" + i);
            }
        }
        Set<String> extras = new HashSet<>(Set.of("terminator", "library", "lodging", "herb_garden",
                "training_yard", "alchemy_house"));
        if (id.equals("medium")) {
            extras.addAll(Set.of("street_straight", "street_corner", "street_junction"));
        }
        for (String type : extras) {
            helper.assertTrue(names.stream().anyMatch(n -> n.startsWith(type + "_")),
                    "Expected " + type + " to connect in a " + id + " sect");
        }
        helper.succeed();
    }

    private static void checkJigsawConnections(GameTestHelper helper, List<StructurePiece> pieces, long seed) {
        Map<BlockPos, StructureTemplate.JigsawBlockInfo> sockets = new HashMap<>();
        List<StructureTemplate.JigsawBlockInfo> plazaRoads = new ArrayList<>();
        List<StructureTemplate.JigsawBlockInfo> plazaDetails = new ArrayList<>();
        List<StructureTemplate.JigsawBlockInfo> roadsideLots = new ArrayList<>();
        List<StructureTemplate.JigsawBlockInfo> gateConnections = new ArrayList<>();
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof PoolElementStructurePiece jigsaw) || !(jigsaw.getElement() instanceof SinglePoolElement element)) {
                continue;
            }
            String type = family(element.getTemplateLocation());
            List<StructureTemplate.JigsawBlockInfo> connectors = element.getShuffledJigsawBlocks(helper.getLevel().getStructureManager(),
                    jigsaw.getPosition(), jigsaw.getRotation(), RandomSource.create(seed));
            for (StructureTemplate.JigsawBlockInfo connector : connectors) {
                sockets.put(connector.info().pos(), connector);
                String pool = connector.pool().identifier().getPath();
                if (pool.equals("sect/gate") || pool.equals("sect/grand_gate") || pool.equals("roads/approach")) {
                    gateConnections.add(connector);
                }
                if (type.equals("gate") || type.equals("grand_gate")) {
                    Direction front = jigsaw.getRotation().rotate(Direction.SOUTH);
                    Direction expected = connector.name().equals(Sect.id("entry")) ? front.getOpposite() : front;
                    helper.assertTrue(JigsawBlock.getFrontFacing(connector.info().state()) == expected,
                            "Gate must connect to the sect from its back for seed " + seed);
                }
                if (type.endsWith("_plaza") && (pool.equals("roads/streets") || pool.equals("roads/wing_walk"))) {
                    plazaRoads.add(connector);
                }
                if (connector.target().equals(PLAZA_DETAIL)) {
                    plazaDetails.add(connector);
                }
                if (pool.equals("sect/wing")) {
                    roadsideLots.add(connector);
                }
            }
        }
        for (StructureTemplate.JigsawBlockInfo connector : plazaRoads) {
            helper.assertTrue(paired(connector, sockets), "Missing plaza road spur at " + connector.info().pos() + " for seed " + seed);
        }
        helper.assertTrue(plazaDetails.size() == 5 && plazaDetails.stream().allMatch(connector -> paired(connector, sockets)),
                "The four plaza corners and the center must each receive a detail for seed " + seed);
        for (StructureTemplate.JigsawBlockInfo connector : gateConnections) {
            helper.assertTrue(paired(connector, sockets), "Disconnected gate opening at " + connector.info().pos() + " for seed " + seed);
        }
        helper.assertTrue(plazaRoads.size() == 2
                        && JigsawBlock.getFrontFacing(plazaRoads.get(0).info().state())
                        == JigsawBlock.getFrontFacing(plazaRoads.get(1).info().state()).getOpposite()
                        && roadsideLots.stream().anyMatch(socket -> paired(socket, sockets)),
                "Missing plaza branches or roadside buildings for seed " + seed);
    }

    private static boolean paired(StructureTemplate.JigsawBlockInfo connector,
                                  Map<BlockPos, StructureTemplate.JigsawBlockInfo> sockets) {
        Direction direction = JigsawBlock.getFrontFacing(connector.info().state());
        StructureTemplate.JigsawBlockInfo neighbor = sockets.get(connector.info().pos().relative(direction));
        return neighbor != null && JigsawBlock.canAttach(connector, neighbor);
    }

    public static void villageSpacing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureSet villages = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getOrThrow(BuiltinStructureSets.VILLAGES).value();
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) villages.placement();
        ChunkPos chunk = placement.getPotentialStructureChunk(level.getSeed(), 0, 0);
        StructureStart village = generate(level, Identifier.withDefaultNamespace("village_plains"), chunk, level.getSeed());
        helper.assertTrue(village.isValid(), "The GameTest plains village should generate");
        BoundingBox villageBounds = village.getBoundingBox();
        BlockPos nextToVillage = villageBounds.getCenter().atY(0).east(villageBounds.getXSpan() / 2 + 20);
        helper.assertFalse(SectStructureSpacing.clear(context(level, chunk, level.getSeed()),
                        List.of(BoundingBox.fromCorners(nextToVillage, nextToVillage))),
                "A new structure should leave a buffer outside the village footprint");
        helper.assertFalse(generate(level, "small", chunk, level.getSeed()).isValid(),
                "Small sects must avoid the village start");
        helper.assertFalse(generate(level, "medium", chunk, level.getSeed()).isValid(),
                "Medium sects must avoid the village start");
        helper.succeed();
    }
}
