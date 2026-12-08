package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.structure.enclosure.SectEnclosure;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

public final class SectStreetLayout {
    private static final int MAX_LEVELING = 5, HALF_WIDTH = 3, MAX_JOINT_HALF_WIDTH = 4;
    private static final Identifier PLAZA_DETAIL = Sect.id("plaza_detail");

    private SectStreetLayout() {
    }

    public static Optional<StructurePiecesBuilder> fit(Structure.GenerationContext context, List<StructurePiece> layout, boolean district, SectTerrain.Ground terrain) {
        return fit(context, layout, district, terrain, List.of(), Set.of());
    }

    public static Optional<StructurePiecesBuilder> fit(Structure.GenerationContext context, List<StructurePiece> layout, boolean district, SectTerrain.Ground terrain, List<BoundingBox> reserved, Set<Direction> throughRoads) {
        return fit(context, layout, district, terrain, reserved, throughRoads, false);
    }

    public static Optional<StructurePiecesBuilder> fitRetreat(Structure.GenerationContext context, List<StructurePiece> core, SectTerrain.Ground terrain) {
        return fit(context, core, false, terrain, List.of(), Set.of(), true);
    }

    private static Optional<StructurePiecesBuilder> fit(Structure.GenerationContext context, List<StructurePiece> layout, boolean district,
                                                        SectTerrain.Ground terrain, List<BoundingBox> reserved, Set<Direction> throughRoads,
                                                        boolean retreat) {
        if (layout.isEmpty() || !(layout.getFirst() instanceof PoolElementStructurePiece root)) return Optional.empty();
        Map<PoolElementStructurePiece, List<Port>> ports = new LinkedHashMap<>();
        Map<BlockPos, Port> byPosition = new HashMap<>();
        for (StructurePiece piece : layout) {
            if (piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof SinglePoolElement element) {
                StructureTemplate template = context.structureTemplateManager().getOrCreate(element.getTemplateLocation());
                List<Port> list = template.getJigsaws(pool.getPosition(), pool.getRotation()).stream()
                        .map(socket -> new Port(pool, socket, JigsawBlock.getFrontFacing(socket.info().state())))
                        .filter(port -> port.facing().getAxis().isHorizontal() || port.socket().name().equals(PLAZA_DETAIL) || port.socket().target().equals(PLAZA_DETAIL))
                        .toList();
                ports.put(pool, list);
                list.forEach(port -> byPosition.put(port.position(), port));
            } else return Optional.empty();
        }

        Map<PoolElementStructurePiece, Integer> shifts = new HashMap<>();
        Set<PoolElementStructurePiece> omitted = new HashSet<>();
        for (PoolElementStructurePiece piece : ports.keySet()) {
            BoundingBox box = piece.getBoundingBox();
            if (piece != root && reserved.stream().anyMatch(bounds -> bounds.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())))
                omitted.add(piece);
        }
        for (PoolElementStructurePiece piece : ports.keySet()) {
            if (isOpenStreet(piece) || shifts.containsKey(piece) || omitted.contains(piece)) continue;
            List<PoolElementStructurePiece> group = List.copyOf(connected(piece, ports, byPosition, omitted, true));
            if (district && group.contains(root)) {
                group.forEach(member -> shifts.put(member, 0));
                continue;
            }
            OptionalInt streetShift = district && group.size() == 1 ? campusStreetShift(ports.get(piece), byPosition, omitted, terrain) : OptionalInt.empty();
            OptionalInt shift = terraceShift(context, group, terrain, streetShift, retreat);
            if (shift.isEmpty()) {
                if (district || group.stream().allMatch(SectStreetLayout::isSideLot)) {
                    omitted.addAll(group);
                    continue;
                }
                return Optional.empty();
            }
            group.forEach(member -> shifts.put(member, shift.getAsInt()));
        }

        List<PoolElementStructurePiece> required = district ? List.of() : ports.keySet().stream()
                .filter(SectStreetLayout::isMainBuilding).toList();
        Map<PoolElementStructurePiece, Roadbed> roadbeds = new HashMap<>();
        Map<PoolElementStructurePiece, StructurePiece> fittedStreets;
        int removed;
        int openPorts;
        do {
            Set<PoolElementStructurePiece> reachable = connected(root, ports, byPosition, omitted, false);
            if (!reachable.containsAll(required)) return Optional.empty();
            for (PoolElementStructurePiece piece : ports.keySet()) {
                if (!reachable.contains(piece)) omitted.add(piece);
            }
            removed = omitted.size();
            openPorts = byPosition.size();
            Optional<Map<PoolElementStructurePiece, StructurePiece>> fitted = fitStreets(context, layout, terrain, ports,
                    byPosition, shifts, omitted, reserved, roadbeds, root, required);
            if (fitted.isEmpty()) return Optional.empty();
            fittedStreets = fitted.get();
        } while (omitted.size() > removed || byPosition.size() < openPorts);

        if (!district && !retreat && ports.get(root).stream().map(port -> port.neighbor(byPosition)).flatMap(Optional::stream)
                .noneMatch(peer -> peer.owner().getElement() instanceof SectStreetElement
                        && !omitted.contains(peer.owner()))) {
            return Optional.empty();
        }

        StructurePiecesBuilder result = new StructurePiecesBuilder();
        List<StructurePiece> placed = new ArrayList<>();
        List<SectEnclosure.Opening> openings = new ArrayList<>();
        for (StructurePiece piece : layout) {
            if (!(piece instanceof PoolElementStructurePiece template) || omitted.contains(template)) continue;
            int originalY = template.getPosition().getY();
            StructurePiece street = fittedStreets.get(piece);
            if (street != null) {
                if (!(street instanceof PoolElementStructurePiece graded)) {
                    // A switchback has its own landings instead of the replaced template's side outlets.
                    result.addPiece(street);
                    placed.add(street);
                    continue;
                }
                template = joinBridgeRailings(context, graded, ports.get(piece), byPosition, fittedStreets);
                result.addPiece(template);
            } else {
                int shift = shifts.getOrDefault(piece, 0);
                piece.move(0, shift, 0);
                if (isPlazaDetail(template)) {
                    // The plaza has already prepared the shared platform at this elevation.
                    result.addPiece(template);
                    continue;
                }
                BoundingBox bounds = piece.getBoundingBox();
                result.addPiece(new SectGroundPiece(bounds, false, Direction.Axis.Z));
                result.addPiece(piece);
                if (district)
                    result.addPiece(new SectTerraceEdge(bounds, bounds.minY() + LargeSectStructure.DECK_HEIGHT));
                else
                    result.addPiece(SectTerraceEdge.building(bounds, originalY + shift + LargeSectStructure.DECK_HEIGHT));
            }
            placed.add(template);
            if (template.getElement() instanceof SectStreetElement) continue;
            for (Port port : ports.get(piece)) {
                if (piece == root && throughRoads.contains(port.facing())) {
                    continue;
                }
                if (port.isOptionalExit() && port.neighbor(byPosition).filter(peer -> !omitted.contains(peer.owner())).isEmpty()) {
                    BlockPos opening = port.position().above(template.getPosition().getY() - originalY);
                    openings.add(new SectEnclosure.Opening(template, opening, port.facing()));
                }
            }
        }
        SectEnclosure.fit(context.structureTemplateManager(), placed, openings, reserved).forEach(result::addPiece);
        return Optional.of(result);
    }

    private static PoolElementStructurePiece joinBridgeRailings(Structure.GenerationContext context, PoolElementStructurePiece piece, List<Port> ports, Map<BlockPos, Port> byPosition, Map<PoolElementStructurePiece, StructurePiece> fittedStreets) {
        SectStreetElement street = (SectStreetElement) piece.getElement();
        BlockPos origin = piece.getPosition();
        Map<BlockPos, Integer> connections = new HashMap<>();
        for (Port port : ports) {
            Port neighbor = port.neighbor(byPosition).orElse(null);
            if (neighbor == null || !(fittedStreets.get(neighbor.owner()) instanceof PoolElementStructurePiece other) || !(other.getElement() instanceof SectStreetElement peer) || !(street.isWaterway() || peer.isWaterway()))
                continue;
            Direction facing = port.facing();
            Direction across = facing.getClockWise();
            for (int offset = -MAX_JOINT_HALF_WIDTH; offset <= MAX_JOINT_HALF_WIDTH; offset++) {
                BlockPos column = port.position().relative(across, offset);
                Optional<BlockPos> post = street.railingAt(origin, column);
                if (post.isPresent() && peer.railingAt(other.getPosition(), column.relative(facing)).filter(post.get().relative(facing)::equals).isPresent())
                    connections.merge(post.get(), SectRailings.connection(facing), (a, b) -> a | b);
            }
        }
        if (connections.isEmpty()) return piece;
        SectStreetElement joined = street.withRailingConnections(origin, connections);
        return gradedPiece(context, piece, joined, origin);
    }

    public static OptionalInt terraceShift(Structure.GenerationContext context, List<PoolElementStructurePiece> group, SectTerrain.Ground terrain) {
        return terraceShift(context, group, terrain, OptionalInt.empty(), false);
    }

    private static OptionalInt terraceShift(Structure.GenerationContext context, List<PoolElementStructurePiece> group,
                                            SectTerrain.Ground terrain, OptionalInt preferredShift, boolean retreat) {
        List<PoolElementStructurePiece> platforms = group.stream().filter(piece -> !isPlazaDetail(piece)).toList();
        SectTerraces.Range range = retreat ? SectTerraces.retreatRange(platforms, terrain) : SectTerraces.groupRange(platforms, terrain);
        int minimum = group.stream().mapToInt(member -> context.heightAccessor().getMinY() - member.getBoundingBox().minY()).max().orElseThrow();
        int maximum = group.stream().mapToInt(member -> context.heightAccessor().getMaxY() - member.getBoundingBox().maxY()).min().orElseThrow();
        int low = Math.max(range.min(), minimum);
        int high = Math.min(range.max(), maximum);
        return low > high ? OptionalInt.empty() : OptionalInt.of(Math.clamp(preferredShift.orElseGet(range::preferredHeight), low, high));
    }

    private static OptionalInt campusStreetShift(List<Port> ports, Map<BlockPos, Port> byPosition, Set<PoolElementStructurePiece> omitted, SectTerrain.Ground terrain) {
        for (Port port : ports) {
            Port street = port.neighbor(byPosition).orElse(null);
            if (street == null || omitted.contains(street.owner()) || !isCampusStreet(street.owner())) continue;
            Direction facing = street.facing();
            if (facing.getAxis() == street.owner().getRotation().rotate(Direction.NORTH).getAxis()) continue;
            BoundingBox bounds = street.owner().getBoundingBox();
            int width = facing.getAxis() == Direction.Axis.X ? bounds.getXSpan() : bounds.getZSpan();
            BlockPos intersection = street.position().relative(facing.getOpposite(), width / 2);
            return OptionalInt.of(terrain.roadHeight(intersection.getX(), intersection.getZ()) - port.position().getY());
        }
        return OptionalInt.empty();
    }

    private static Optional<Map<PoolElementStructurePiece, StructurePiece>> fitStreets(Structure.GenerationContext context,
                                                                                       List<StructurePiece> layout, SectTerrain.Ground terrain, Map<PoolElementStructurePiece, List<Port>> ports,
                                                                                       Map<BlockPos, Port> byPosition, Map<PoolElementStructurePiece, Integer> shifts, Set<PoolElementStructurePiece> omitted,
                                                                                       List<BoundingBox> reserved, Map<PoolElementStructurePiece, Roadbed> roadbeds, PoolElementStructurePiece root,
                                                                                       List<PoolElementStructurePiece> required) {
        Map<PoolElementStructurePiece, StructurePiece> streets = new LinkedHashMap<>();
        List<StructurePiece> occupied = layout.stream().filter(piece -> !omitted.contains(piece)).toList();
        for (Map.Entry<PoolElementStructurePiece, List<Port>> entry : ports.entrySet()) {
            PoolElementStructurePiece piece = entry.getKey();
            if (!(piece.getElement() instanceof SectStreetElement street) || omitted.contains(piece)) continue;
            List<End> ends = ends(piece, entry.getValue(), byPosition, shifts, omitted, terrain);
            Roadbed bed = roadbeds.computeIfAbsent(piece, key -> roadbed(context, key, street, terrain));
            Optional<BridgeRun> bridge = planBridge(context, bed, terrain, ends);
            int openPorts = byPosition.size();
            if (bridge.isPresent())
                // The crossing has already been fitted. Keep side exits only on level, dry landings.
                for (int i = 0; i < entry.getValue().size(); i++) {
                    End end = ends.get(i);
                    if (!bridge.get().permits(end)) {
                        byPosition.remove(entry.getValue().get(i).position());
                        ends.set(i, new End(end.position(), end.facing(), false));
                    }
                }
            List<End> gradeEnds = ends;
            if (bridge.isEmpty() && isCampusStreet(piece)) {
                // A closed side doorway has no landing height to match.
                gradeEnds = new ArrayList<>();
                for (int i = 0; i < ends.size(); i++) {
                    End end = ends.get(i);
                    if (end.connected() || !entry.getValue().get(i).isOptionalExit()) gradeEnds.add(end);
                }
            }
            Optional<StructurePiece> fitted = grade(context, occupied, piece, street, terrain, gradeEnds, shifts.getOrDefault(piece, 0), bed, bridge).map(StructurePiece.class::cast);
            if (fitted.isEmpty() && street.grade) {
                ArrayList<BoundingBox> obstacles = new ArrayList<>(reserved);
                occupied.stream().filter(other -> other != piece).map(StructurePiece::getBoundingBox).forEach(obstacles::add);
                streets.values().stream().map(StructurePiece::getBoundingBox).forEach(obstacles::add);
                fitted = SectStairway.detour(context, obstacles, ends, terrain).map(StructurePiece.class::cast);
            }
            if (fitted.isPresent()) streets.put(piece, fitted.get());
            else omitted.add(piece);
            // Later roads can only remove connections. Bail out once a required building is cut off.
            if (!required.isEmpty() && (fitted.isEmpty() || byPosition.size() < openPorts)
                    && !connected(root, ports, byPosition, omitted, false).containsAll(required)) {
                return Optional.empty();
            }
        }
        return Optional.of(streets);
    }

    private static Set<PoolElementStructurePiece> connected(PoolElementStructurePiece first, Map<PoolElementStructurePiece, List<Port>> ports, Map<BlockPos, Port> byPosition, Set<PoolElementStructurePiece> omitted, boolean terraceOnly) {
        ArrayDeque<PoolElementStructurePiece> queue = new ArrayDeque<>();
        Set<PoolElementStructurePiece> visited = new HashSet<>();
        queue.add(first);
        visited.add(first);
        while (!queue.isEmpty())
            for (Port port : ports.get(queue.removeFirst())) {
                PoolElementStructurePiece next = port.neighbor(byPosition).map(Port::owner).orElse(null);
                if (next != null && !omitted.contains(next) && (!terraceOnly || !isOpenStreet(next)) && visited.add(next))
                    queue.add(next);
            }
        return visited;
    }

    private static boolean isOpenStreet(PoolElementStructurePiece piece) {
        return piece.getElement() instanceof SectStreetElement street && street.grade;
    }

    private static boolean isCampusStreet(PoolElementStructurePiece piece) {
        return templateName(piece).startsWith("campus_street_");
    }

    private static boolean isSideLot(PoolElementStructurePiece piece) {
        String name = templateName(piece);
        return name.startsWith("library_") || name.startsWith("alchemy_house_")
                || name.startsWith("training_yard_") || name.startsWith("herb_garden_")
                || name.startsWith("lodging_") || name.startsWith("terminator_");
    }

    private static String templateName(PoolElementStructurePiece piece) {
        String path = ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static boolean isMainBuilding(PoolElementStructurePiece piece) {
        return !(piece.getElement() instanceof SectStreetElement) && !isSideLot(piece);
    }

    private static boolean isPlazaDetail(PoolElementStructurePiece piece) {
        Identifier id = ((SinglePoolElement) piece.getElement()).getTemplateLocation();
        return id.getNamespace().equals(Sect.MOD_ID) && id.getPath().startsWith("plazas/details/");
    }

    private static List<End> ends(PoolElementStructurePiece piece, List<Port> ports, Map<BlockPos, Port> byPosition, Map<PoolElementStructurePiece, Integer> shifts, Set<PoolElementStructurePiece> omitted, SectTerrain.Ground terrain) {
        List<End> ends = new ArrayList<>();
        for (Port port : ports) {
            BlockPos pos = port.position();
            Optional<Port> adjacent = port.neighbor(byPosition).filter(peer -> !omitted.contains(peer.owner()));
            int height = adjacent.map(peer -> isOpenStreet(peer.owner())
                            ? jointHeight(pos, peer.position(), port.facing(), terrain)
                            : peer.position().getY() + shifts.getOrDefault(peer.owner(), 0))
                    .orElseGet(() -> terrain.roadHeight(pos.getX(), pos.getZ()));
            ends.add(new End(pos.atY(height), port.facing(), adjacent.isPresent()));
        }

        if (templateName(piece).startsWith("approach_") && ends.size() == 1) {
            End entry = ends.getFirst();
            Direction opposite = entry.facing().getOpposite();
            BoundingBox box = piece.getBoundingBox();
            int length = opposite.getAxis() == Direction.Axis.X ? box.getXSpan() : box.getZSpan();
            BlockPos exit = entry.position().relative(opposite, length - 1);
            ends.add(new End(exit.atY(terrain.roadHeight(exit.getX(), exit.getZ())), opposite, false));
        }
        return ends;
    }

    private static int jointHeight(BlockPos here, BlockPos next, Direction facing, SectTerrain.Ground terrain) {
        Direction across = facing.getClockWise();
        int water = Math.max(SectTerrain.waterSurface(here, across, HALF_WIDTH, terrain), SectTerrain.waterSurface(next, across, HALF_WIDTH, terrain));
        int land = Math.floorDiv(terrain.at(here.getX(), here.getZ()) + terrain.at(next.getX(), next.getZ()), 2);
        return water == Integer.MIN_VALUE ? land : Math.max(land, water + 1 + SectTerrain.BOAT_HEADROOM);
    }

    public static Optional<PoolElementStructurePiece> grade(Structure.GenerationContext context, List<StructurePiece> layout, PoolElementStructurePiece piece, SectStreetElement street, SectTerrain.Ground terrain, List<End> ends, int fixedShift) {
        Roadbed bed = roadbed(context, piece, street, terrain);
        Optional<BridgeRun> bridge = planBridge(context, bed, terrain, ends);
        if (bridge.isPresent() && ends.stream().anyMatch(end -> !bridge.get().permits(end))) return Optional.empty();
        return grade(context, layout, piece, street, terrain, ends, fixedShift, bed, bridge);
    }

    private static Optional<PoolElementStructurePiece> grade(Structure.GenerationContext context, List<StructurePiece> layout, PoolElementStructurePiece piece, SectStreetElement street, SectTerrain.Ground terrain, List<End> ends, int fixedShift, Roadbed bed, Optional<BridgeRun> bridge) {
        if (bed.crossing() && bridge.isEmpty()) return Optional.empty();
        if (bridge.isPresent()) bed = bridge.get().bed();
        BlockPos original = piece.getPosition();
        BoundingBox bounds = bed.bounds();
        int width = bounds.getXSpan();
        int depth = bounds.getZSpan();
        int deck = original.getY() + LargeSectStructure.DECK_HEIGHT + fixedShift;
        BlockPos center = bounds.getCenter();

        // A road intersection is the crossing of its actual connector axes.
        int x = ends.stream().filter(end -> end.facing().getAxis() == Direction.Axis.Z).mapToInt(end -> end.position().getX()).findFirst().orElse(center.getX());
        int z = ends.stream().filter(end -> end.facing().getAxis() == Direction.Axis.X).mapToInt(end -> end.position().getZ()).findFirst().orElse(center.getZ());
        center = new BlockPos(x, deck, z);
        List<Arm> arms = new ArrayList<>();
        if (bridge.isPresent()) {
            int[] heights = bridge.get().heights();
            deck = heights[heights.length / 2];
        } else if (street.grade) {
            int minimum = context.heightAccessor().getMinY() + LargeSectStructure.DECK_HEIGHT;
            int maximum = context.heightAccessor().getMaxY() - (bounds.maxY() - deck);
            for (End end : ends) {
                Arm arm = Arm.from(center, end);
                int rise = arm.length() / 2;
                minimum = Math.max(minimum, end.position().getY() - rise);
                maximum = Math.min(maximum, end.position().getY() + rise);
                arms.add(arm);
            }
            if (minimum > maximum) return Optional.empty();
            int naturalDeck = Math.clamp(terrain.roadHeight(x, z), minimum, maximum);
            deck = preferConnectedDeck(bed, arms, center.atY(naturalDeck), minimum, maximum, terrain);
            center = center.atY(deck);
        }

        boolean waterway = bridge.isPresent();
        byte[] profile = new byte[width * depth];
        for (int i = 0; i < profile.length; i++) {
            int columnX = bounds.minX() + i % width;
            int columnZ = bounds.minZ() + i / width;
            int row = bed.row(columnX, columnZ);
            int height = bridge.isPresent() ? bridge.get().heights()[row] : roadHeight(arms, center, columnX, columnZ);
            if (Math.abs(height - deck) > SectStreetElement.MAX_SHIFT) return Optional.empty();
            int column = height - deck + SectStreetElement.MAX_SHIFT;
            if (bed.foundation()[i]) {
                int relief = height - terrain.at(columnX, columnZ);
                boolean span = bed.wet(row);
                if (relief > SectTerraces.MAX_FILL + 1 || relief < -SectTerrain.MAX_ROAD_CUT) return Optional.empty();
                if (span && height < bed.waterLevels()[row] + 1 + SectTerrain.BOAT_HEADROOM) return Optional.empty();
                column |= SectStreetElement.FILL;
                if (span) column |= SectStreetElement.SPAN;
                boolean bridgeEdge = (span || waterway && bed.nearWater(row)) && bed.sideEdge(columnX, columnZ);
                boolean fencedEnd = waterway && ends.stream().anyMatch(end -> !end.connected() && end.covers(columnX, columnZ, MAX_JOINT_HALF_WIDTH));
                if (fencedEnd || (span && bridgeEdge) || (!atOpening(ends, columnX, columnZ) && (bridgeEdge || hasDrop(bounds, bed.foundation(), layout, terrain, columnX, columnZ, height))))
                    column |= SectStreetElement.FENCE;
            }
            profile[i] = (byte) column;
        }

        BlockPos origin = original.atY(deck - LargeSectStructure.DECK_HEIGHT);
        int centerLine = bed.axis() == Direction.Axis.X ? z : x;
        long bridgeSeed = context.seed() ^ context.chunkPos().pack() ^ ChunkPos.pack(centerLine, bed.axis().ordinal());
        // The road on each side of a jigsaw joint shares the same bridge center line.
        boolean stone = waterway && RandomSource.create(bridgeSeed).nextBoolean();
        SectStreetElement.BridgeDeck material = stone ? SectStreetElement.BridgeDeck.STONE : SectStreetElement.BridgeDeck.WOOD;
        SectStreetElement graded = street.withSurface(bounds, origin, profile, material, waterway);
        return Optional.of(gradedPiece(context, piece, graded, origin));
    }

    private static int preferConnectedDeck(Roadbed bed, List<Arm> arms, BlockPos natural, int minimum, int maximum,
                                           SectTerrain.Ground terrain) {
        IntSummaryStatistics entrances = arms.stream().map(Arm::end).filter(End::connected)
                .mapToInt(end -> end.position().getY()).summaryStatistics();
        if (entrances.getCount() < 2) return natural.getY();

        // Fill a short dip or cut a hump when the connected entrances allow a smoother grade.
        int target = Math.clamp(Math.clamp(natural.getY(), entrances.getMin(), entrances.getMax()), minimum, maximum);
        target = Math.clamp(target, natural.getY() - MAX_LEVELING, natural.getY() + MAX_LEVELING);
        int step = Integer.compare(natural.getY(), target);
        for (int deck = target; deck != natural.getY(); deck += step) {
            if (fitsDryDeck(bed, arms, natural.atY(deck), terrain)) return deck;
        }
        return natural.getY();
    }

    private static boolean fitsDryDeck(Roadbed bed, List<Arm> arms, BlockPos center, SectTerrain.Ground terrain) {
        BoundingBox bounds = bed.bounds();
        int width = bounds.getXSpan();
        for (int i = 0; i < bed.foundation().length; i++) {
            int x = bounds.minX() + i % width;
            int z = bounds.minZ() + i / width;
            int height = roadHeight(arms, center, x, z);
            if (Math.abs(height - center.getY()) > SectStreetElement.MAX_SHIFT) return false;
            if (bed.foundation()[i]) {
                int relief = height - terrain.at(x, z);
                if (relief > SectTerraces.MAX_FILL + 1 || relief < -SectTerrain.MAX_ROAD_CUT) return false;
            }
        }
        return true;
    }

    private static PoolElementStructurePiece gradedPiece(Structure.GenerationContext context, PoolElementStructurePiece original, SectStreetElement graded, BlockPos origin) {
        StructureTemplateManager manager = context.structureTemplateManager();
        PoolElementStructurePiece result = new PoolElementStructurePiece(manager, graded, origin, original.getGroundLevelDelta(), original.getRotation(), graded.getBoundingBox(manager, origin, original.getRotation()), JigsawStructure.DEFAULT_LIQUID_SETTINGS);
        result.setGenDepth(original.getGenDepth());
        original.getJunctions().forEach(result::addJunction);
        return result;
    }

    private static Roadbed roadbed(Structure.GenerationContext context, PoolElementStructurePiece piece, SectStreetElement street, SectTerrain.Ground terrain) {
        BoundingBox bounds = piece.getBoundingBox();
        int width = bounds.getXSpan();
        Direction.Axis axis = piece.getRotation().rotate(Direction.NORTH).getAxis();
        boolean[] foundation = new boolean[width * bounds.getZSpan()];
        int[] waterLevels = new int[axis == Direction.Axis.X ? width : bounds.getZSpan()];
        Arrays.fill(waterLevels, Integer.MIN_VALUE);
        Roadbed bed = new Roadbed(bounds, axis, foundation, waterLevels);
        BlockPos original = piece.getPosition();
        StructureTemplate template = context.structureTemplateManager().getOrCreate(street.getTemplateLocation());
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(piece.getRotation());
        for (Block material : List.of(Blocks.ANDESITE, Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS))
            for (StructureTemplate.StructureBlockInfo block : template.filterBlocks(original, settings, material)) {
                BlockPos pos = block.pos();
                if (pos.getY() == original.getY()) {
                    foundation[(pos.getZ() - bounds.minZ()) * width + pos.getX() - bounds.minX()] = true;
                    if (street.grade && terrain.waterDepth(pos.getX(), pos.getZ()) > 0) {
                        int row = bed.row(pos.getX(), pos.getZ());
                        waterLevels[row] = Math.max(waterLevels[row], terrain.at(pos.getX(), pos.getZ()));
                    }
                }
            }
        return bed;
    }

    private static Optional<BridgeRun> planBridge(Structure.GenerationContext context, Roadbed bed, SectTerrain.Ground terrain, List<End> ends) {
        if (!bed.crossing()) return Optional.empty();

        int length = bed.waterLevels().length;
        End first = ends.stream().filter(end -> end.facing().getAxis() == bed.axis() && bed.row(end.position().getX(), end.position().getZ()) == 0).findFirst().orElse(null);
        End last = ends.stream().filter(end -> end.facing().getAxis() == bed.axis() && bed.row(end.position().getX(), end.position().getZ()) == length - 1).findFirst().orElse(null);
        if (first == null || last == null || first.facing() != last.facing().getOpposite() || !first.position().relative(last.facing(), length - 1).atY(0).equals(last.position().atY(0)))
            return Optional.empty();
        for (int row = 0; row < length; row++) {
            BlockPos center = first.position().relative(last.facing(), row);
            if (!bed.supports(center.getX(), center.getZ())) return Optional.empty();
        }
        Roadbed bridgeBed = bed.narrowBridge(first.position(), ends);

        int minY = context.heightAccessor().getMinY() + LargeSectStructure.DECK_HEIGHT;
        int maxY = context.heightAccessor().getMaxY() - (bed.bounds().getYSpan() - 1 - LargeSectStructure.DECK_HEIGHT);
        int[] lower = new int[length];
        int[] upper = new int[length];
        boolean[] wet = new boolean[length];
        Arrays.fill(upper, maxY);
        for (int row = 0; row < length; row++) {
            wet[row] = bed.wet(row);
            lower[row] = wet[row] ? Math.max(minY, bed.waterLevels()[row] + 1 + SectTerrain.BOAT_HEADROOM) : minY;
        }
        int width = bridgeBed.bounds().getXSpan();
        for (int i = 0; i < bridgeBed.foundation().length; i++)
            if (bridgeBed.foundation()[i]) {
                int x = bridgeBed.bounds().minX() + i % width;
                int z = bridgeBed.bounds().minZ() + i / width;
                int row = bridgeBed.row(x, z);
                int surface = terrain.at(x, z);
                lower[row] = Math.max(lower[row], surface - SectTerrain.MAX_ROAD_CUT);
                upper[row] = Math.min(upper[row], surface + SectTerraces.MAX_FILL + 1);
            }
        int[] heights = SectTerrain.gradeDecks(lower, upper, wet, first.position().getY(), last.position().getY(), minY, maxY);
        return heights.length == 0 ? Optional.empty() : Optional.of(new BridgeRun(bridgeBed, heights));
    }

    private static int roadHeight(List<Arm> arms, BlockPos center, int x, int z) {
        Arm nearest = null;
        int range = Integer.MAX_VALUE;
        for (Arm arm : arms) {
            int distance = arm.distance(x - center.getX(), z - center.getZ());
            if (distance < range) {
                nearest = arm;
                range = distance;
            }
        }
        if (nearest == null) return center.getY();
        return nearest.height(center, x, z);
    }

    private static boolean atOpening(List<End> ends, int x, int z) {
        return ends.stream().anyMatch(end -> end.connected() && end.covers(x, z, HALF_WIDTH));
    }

    private static boolean hasDrop(BoundingBox bounds, boolean[] foundation, List<StructurePiece> layout, SectTerrain.Ground terrain, int x, int z, int height) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int outsideX = x + direction.getStepX();
            int outsideZ = z + direction.getStepZ();
            if (bounds.intersects(outsideX, outsideZ, outsideX, outsideZ)) {
                int neighbor = (outsideZ - bounds.minZ()) * bounds.getXSpan() + outsideX - bounds.minX();
                if (foundation[neighbor]) continue;
            } else if (layout.stream().anyMatch(piece -> piece.getBoundingBox().intersects(outsideX, outsideZ, outsideX, outsideZ)))
                continue;
            if (height - terrain.at(outsideX, outsideZ) >= SectRailings.DROP_FOR_FENCE)
                return true;
        }
        return false;
    }

    public record End(BlockPos position, Direction facing, boolean connected) {
        private boolean covers(int x, int z, int halfWidth) {
            return this.facing.getAxis() == Direction.Axis.X
                    ? x == this.position.getX() && Math.abs(z - this.position.getZ()) <= halfWidth
                    : z == this.position.getZ() && Math.abs(x - this.position.getX()) <= halfWidth;
        }
    }

    private record Roadbed(BoundingBox bounds, Direction.Axis axis, boolean[] foundation, int[] waterLevels) {
        int row(int x, int z) {
            return this.axis == Direction.Axis.X ? x - this.bounds.minX() : z - this.bounds.minZ();
        }

        boolean wet(int row) {
            return this.waterLevels[row] != Integer.MIN_VALUE;
        }

        boolean crossing() {
            return Arrays.stream(this.waterLevels).anyMatch(level -> level != Integer.MIN_VALUE);
        }

        boolean nearWater(int row) {
            return (row > 0 && this.wet(row - 1)) || (row + 1 < this.waterLevels.length && this.wet(row + 1));
        }

        boolean supports(int x, int z) {
            return this.bounds.intersects(x, z, x, z) && this.foundation[(z - this.bounds.minZ()) * this.bounds.getXSpan() + x - this.bounds.minX()];
        }

        boolean sideEdge(int x, int z) {
            return this.axis == Direction.Axis.X ? !this.supports(x, z - 1) || !this.supports(x, z + 1) : !this.supports(x - 1, z) || !this.supports(x + 1, z);
        }

        Roadbed narrowBridge(BlockPos center, List<End> ends) {
            int width = this.bounds.getXSpan();
            boolean[] narrowed = this.foundation.clone();
            Direction acrossAxis = this.axis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
            for (int i = 0; i < narrowed.length; i++) {
                int x = this.bounds.minX() + i % width;
                int z = this.bounds.minZ() + i / width;
                int across = this.axis == Direction.Axis.X ? z - center.getZ() : x - center.getX();
                if (Math.abs(across) > HALF_WIDTH) {
                    int row = this.row(x, z);
                    Direction side = across > 0 ? acrossAxis : acrossAxis.getOpposite();
                    narrowed[i] &= !this.wet(row) && ends.stream().anyMatch(end -> end.connected() && end.facing() == side
                            && Math.abs(row - this.row(end.position().getX(), end.position().getZ())) <= HALF_WIDTH);
                }
            }
            return new Roadbed(this.bounds, this.axis, narrowed, this.waterLevels);
        }
    }

    private record BridgeRun(Roadbed bed, int[] heights) {
        boolean permits(End end) {
            if (!end.connected() || end.facing().getAxis() == this.bed.axis()) return true;
            int row = this.bed.row(end.position().getX(), end.position().getZ());
            for (int i = Math.max(0, row - HALF_WIDTH); i <= Math.min(this.heights.length - 1, row + HALF_WIDTH); i++)
                if (this.bed.wet(i) || this.heights[i] != end.position().getY())
                    return false;
            return true;
        }
    }

    private record Arm(End end, int length, int landing) {
        static Arm from(BlockPos center, End end) {
            int distance = Math.abs(end.position().getX() - center.getX()) + Math.abs(end.position().getZ() - center.getZ());
            int landing = Math.min(distance, HALF_WIDTH);
            return new Arm(end, distance - landing, landing);
        }

        int distance(int x, int z) {
            int along = x * this.end.facing().getStepX() + z * this.end.facing().getStepZ();
            int across = x * this.end.facing().getStepZ() + z * this.end.facing().getStepX();
            return Math.abs(across) + Math.max(0, -along) + Math.max(0, along - this.length - this.landing);
        }

        int height(BlockPos center, int x, int z) {
            int along = (x - center.getX()) * this.end.facing().getStepX() + (z - center.getZ()) * this.end.facing().getStepZ();
            int progress = Math.clamp(along - this.landing, 0, this.length);
            int difference = this.end.position().getY() - center.getY();
            return center.getY() + (this.length == 0 ? 0 : difference * progress / this.length);
        }
    }

    private record Port(PoolElementStructurePiece owner, JigsawBlockInfo socket, Direction facing) {
        BlockPos position() {
            return this.socket.info().pos();
        }

        boolean isOptionalExit() {
            Identifier pool = this.socket.pool().identifier();
            if (!pool.getNamespace().equals(Sect.MOD_ID)) return false;
            return switch (pool.getPath()) {
                //FIXME::?
                case "streets", "garden_walk", "wing_walk", "wing", "district_streets", "district_wing",
                     "campus_streets", "campus_street_end", "steward_office", "dining_hall",
                     "terminators" -> true;
                default -> false;
            };
        }

        Optional<Port> neighbor(Map<BlockPos, Port> ports) {
            if (ports.get(this.position()) != this) return Optional.empty();
            Port peer = ports.get(this.position().relative(this.facing));
            return Optional.ofNullable(peer).filter(port -> JigsawBlock.canAttach(this.socket, port.socket()) || JigsawBlock.canAttach(port.socket(), this.socket));
        }
    }
}
