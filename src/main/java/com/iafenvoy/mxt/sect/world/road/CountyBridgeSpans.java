package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

final class CountyBridgeSpans {
    private static final int MIN_RISE = 8, MAX_PIER_HEIGHT = SectGroundPiece.FOUNDATION_DEPTH - 2;
    private static final int ABUTMENT_FILL = 4, ABUTMENT_CUT = 3;
    static final int MIN_DRY_SPAN = 4, DRY_STEP_SPACING = 2;
    private static final int MIN_DRY_BRIDGE_DROP = 5, MAX_DRY_BRIDGE_RUN_PER_DROP = 3;
    static final int STEP_SPACING = 5;
    private static final int MAX_DECK_RISE = 8;

    private CountyBridgeSpans() {
    }

    record Span(int firstWet, int lastWet, int firstBank, int lastBank, int deck, int farDeck, boolean dry) {
        Span(int firstWet, int lastWet, int firstBank, int lastBank, int deck, boolean dry) {
            this(firstWet, lastWet, firstBank, lastBank, deck, deck, dry);
        }

        boolean raised() {
            return this.firstBank >= 0;
        }

        int height(int row) {
            return this.deck + (int) Math.round((this.farDeck - this.deck) * (double) (row - this.firstBank) / (this.lastBank - this.firstBank));
        }
    }

    static @Nullable List<Span> crossings(List<SectStairway.Row> rows, boolean raisedBridges, int maxLength, SectTerrain.Ground terrain) {
        List<Span> spans = new ArrayList<>();
        for (int first = 0; first < rows.size(); first++) {
            if (!rows.get(first).land().wet()) continue;
            int last = first, water = rows.get(first).land().water(), bed = rows.get(first).land().bed();
            Direction heading = rows.get(first).heading();
            while (last + 1 < rows.size() && rows.get(last + 1).land().wet()) {
                SectStairway.Row next = rows.get(++last);
                if (next.heading() != heading) return null;
                water = Math.max(water, next.land().water());
                bed = Math.min(bed, next.land().bed());
            }
            if (first == 0 || last == rows.size() - 1 || last - first + 1 > maxLength || rows.get(first).center().distSqr(rows.get(last).center()) > maxLength * maxLength)
                return null;
            for (int row = first; row <= last; row++) {
                BlockPos center = rows.get(row).center();
                if (!terrain.allowsCountyBridge(center.getX(), center.getZ())) return null;
            }
            int previous = spans.isEmpty() ? 0 : Math.max(spans.getLast().lastWet() + 1, spans.getLast().lastBank() + 1);
            Span raised = raisedBridges ? raised(rows, first, last, water, bed, previous, maxLength, Integer.MAX_VALUE) : null;
            spans.add(raised == null ? new Span(first, last, -1, -1, 0, false) : raised);
            first = last;
        }
        return spans;
    }

    static List<Span> withDrySpans(List<SectStairway.Row> rows, List<Span> crossings, int maxLength, CountyCliffWalks.Ledge @Nullable [] ledges) {
        if (maxLength < MIN_DRY_SPAN) return crossings;
        List<Span> spans = new ArrayList<>();
        int crossing = 0;
        for (int from = 0; from < rows.size() - 1; from++) {
            Span next = crossing < crossings.size() ? crossings.get(crossing) : null;
            int limit = next == null ? rows.size() - 1 : next.raised() ? next.firstBank() : next.firstWet();
            if (from >= limit) {
                spans.add(crossings.get(crossing++));
                assert next != null;
                from = next.raised() ? next.lastBank() : next.lastWet();
                continue;
            }
            int end = Math.min(limit - (next == null ? 0 : 1), from + maxLength);
            Span gorge = drySpan(rows, from, end, maxLength);
            if (gorge == null) gorge = slopedGorge(rows, from, end, maxLength, ledges);
            if (gorge != null) {
                spans.add(gorge);
                from = gorge.lastBank();
            }
        }
        spans.addAll(crossings.subList(crossing, crossings.size()));
        return spans;
    }

    private static @Nullable Span slopedGorge(List<SectStairway.Row> rows, int from, int limit, int maxLength, CountyCliffWalks.Ledge @Nullable [] ledges) {
        if (limit - from < MIN_DRY_SPAN) return null;
        SectStairway.Row start = rows.get(from);
        int first = abutment(start, ledges == null ? null : ledges[from]);
        if (first == Integer.MIN_VALUE || rows.get(from + 1).land().mean() >= first) return null;
        int lowest = first;
        for (int to = from + 1; to <= limit; to++) {
            SectStairway.Row finish = rows.get(to);
            if (finish.heading() != start.heading() || finish.land().wet()) return null;
            int last = abutment(finish, ledges == null ? null : ledges[to]);
            if (to - from >= MIN_DRY_SPAN && last != Integer.MIN_VALUE && last > rows.get(to - 1).land().mean()
                    && steepDryGorge(Math.min(first, last) - lowest, start.center().distSqr(finish.center()))
                    && dryGrade(to - from, last - first) && start.center().distSqr(finish.center()) <= maxLength * maxLength) {
                Span span = new Span(from + 1, to - 1, from, to, first, last, true);
                if (fitsDeck(rows, span, 0)) return span;
            }
            if (finish.land().mean() >= first + maxLength / DRY_STEP_SPACING) break;
            lowest = Math.min(lowest, finish.land().mean());
        }
        return null;
    }

    private static int abutment(SectStairway.Row row, CountyCliffWalks.@Nullable Ledge ledge) {
        SectStairway.Land land = row.land();
        if (land.wet()) return Integer.MIN_VALUE;
        if (ledge != null && ledge.lower() <= ledge.upper()) return ledge.preferred();
        return land.high() - land.low() <= ABUTMENT_FILL + SectStairway.COUNTY_SURFACE_CUT ? Math.max(land.mean(), land.high() - SectStairway.COUNTY_SURFACE_CUT) : Integer.MIN_VALUE;
    }

    private static boolean gentle(int from, int to, int rise) {
        int change = Math.abs(rise);
        return change <= MAX_DECK_RISE && change * STEP_SPACING <= to - from - 2;
    }

    static boolean dryGrade(int length, int rise) {
        return Math.abs(rise) * DRY_STEP_SPACING <= length - 2;
    }

    private static boolean fitsDeck(List<SectStairway.Row> rows, Span span, int clearance) {
        for (int i = span.firstBank() + 1; i < span.lastBank(); i++) {
            SectStairway.Land land = rows.get(i).land();
            int height = span.height(i);
            if (height - land.bed() > MAX_PIER_HEIGHT || land.high() - height > SectStairway.COUNTY_SURFACE_CUT || land.wet() && height - land.water() < clearance)
                return false;
        }
        return true;
    }

    static List<Span> slopedCrossings(List<SectStairway.Row> rows, List<Span> spans, int maxLength, boolean higherOnly) {
        List<Span> result = new ArrayList<>(spans.size());
        int previous = 0;
        for (int i = 0; i < spans.size(); i++) {
            Span span = spans.get(i);
            int next = i + 1 < spans.size() ? spans.get(i + 1).firstWet() - 1 : rows.size() - 1;
            if (i + 1 < spans.size() && spans.get(i + 1).raised()) next = spans.get(i + 1).firstBank() - 1;
            Span sloped = null;
            if (!span.dry()) {
                if (higherOnly) sloped = acrossUpperBanks(rows, span, previous, next, maxLength);
                if (sloped == null) sloped = slopedCrossing(rows, span, previous, next, maxLength, higherOnly);
            }
            Span placed = sloped == null ? span : sloped;
            result.add(placed);
            previous = Math.max(placed.lastWet(), placed.lastBank()) + 1;
        }
        return result;
    }

    private static @Nullable Span acrossUpperBanks(List<SectStairway.Row> rows, Span channel, int previous, int next, int maxLength) {
        int first = channel.firstWet(), last = channel.lastWet();
        int water = rows.subList(first, last + 1).stream().mapToInt(row -> row.land().water()).max().orElseThrow();
        List<Bank> near = upperBanks(rows, first, -1, Math.max(previous, last - maxLength), water);
        List<Bank> far = upperBanks(rows, last, 1, Math.min(next, first + maxLength), water);
        Span selected = null;
        int bestLow = water + MIN_RISE, bestHigh = Integer.MIN_VALUE;
        int bestLength = Integer.MAX_VALUE;
        for (Bank from : near) {
            for (Bank to : far) {
                int low = Math.min(from.height(), to.height()), high = Math.max(from.height(), to.height());
                int length = to.row() - from.row();
                if (low < bestLow || low == bestLow && (high < bestHigh || high == bestHigh && length >= bestLength))
                    continue;
                if (length > maxLength || !gentle(from.row(), to.row(), high - low)
                        || rows.get(from.row()).center().distSqr(rows.get(to.row()).center()) > maxLength * maxLength)
                    continue;
                Span candidate = new Span(first, last, from.row(), to.row(), from.height(), to.height(), false);
                if (!fitsDeck(rows, candidate, MIN_RISE)) continue;
                selected = candidate;
                bestLow = low;
                bestHigh = high;
                bestLength = length;
            }
        }
        return selected;
    }

    private record Bank(int row, int height) {
    }

    private static List<Bank> upperBanks(List<SectStairway.Row> rows, int wet, int step, int limit, int water) {
        Direction heading = rows.get(wet).heading();
        List<Bank> banks = new ArrayList<>();
        for (int i = wet + step; step * (limit - i) >= 2; i += step) {
            SectStairway.Row row = rows.get(i), shoulder = rows.get(i + 2 * step);
            if (row.heading() != heading || row.land().wet()) break;
            int height = abutment(row, null);
            if (height < water + MIN_RISE || shoulder.heading() != heading || shoulder.land().wet()
                    || shoulder.land().mean() > row.land().mean() + 1)
                continue;
            if (banks.isEmpty() || banks.getLast().height() != height)
                banks.add(new Bank(i, height));
        }
        return banks;
    }

    private static @Nullable Span slopedCrossing(List<SectStairway.Row> rows, Span span, int previous, int next, int maxLength, boolean higherOnly) {
        int first = span.firstWet(), last = span.lastWet(), highWater = Integer.MIN_VALUE, bed = Integer.MAX_VALUE;
        for (int i = first; i <= last; i++) {
            highWater = Math.max(highWater, rows.get(i).land().water());
            bed = Math.min(bed, rows.get(i).land().bed());
        }
        int minimum = higherOnly && span.raised() ? span.deck() : highWater + MIN_RISE;
        for (int lower = bed + MAX_PIER_HEIGHT - 1; lower >= minimum; lower--)
            for (int change = MAX_DECK_RISE; change >= 1; change--)
                for (int side = 0; side < 2; side++) {
                    int higher = lower + change;
                    if (higher > bed + MAX_PIER_HEIGHT) continue;
                    int nearDeck = side == 0 ? higher : lower, farDeck = side == 0 ? lower : higher;
                    int from = bank(rows, first, -1, nearDeck, Math.max(previous, last - maxLength));
                    if (from < 0) continue;
                    int to = bank(rows, last, 1, farDeck, Math.min(next, from + maxLength));
                    if (to < 0 || !gentle(from, to, change) || rows.get(from).center().distSqr(rows.get(to).center()) > maxLength * maxLength)
                        continue;
                    // Prefer a slope over a flat deck when it actually reaches higher ground.
                    if (higherOnly && span.raised() && (Math.abs(rows.get(from).land().mean() - nearDeck) > 2
                            || Math.abs(rows.get(to).land().mean() - farDeck) > 2
                            || Math.max(rows.get(from).land().mean(), rows.get(to).land().mean()) < span.deck() + 3))
                        continue;
                    Span candidate = new Span(first, last, from, to, nearDeck, farDeck, false);
                    if (fitsDeck(rows, candidate, MIN_RISE)) return candidate;
                }
        return null;
    }

    static boolean steepDryGorge(int drop, double spanSquared) {
        double maxRun = (double) drop * MAX_DRY_BRIDGE_RUN_PER_DROP;
        return drop >= MIN_DRY_BRIDGE_DROP && spanSquared <= maxRun * maxRun;
    }

    static void replaceDryFill(List<SectStairway.Row> rows, int[] heights, boolean[] bridge,
                               CountyCliffWalks.Ledge @Nullable [] ledges, int maxLength, SectTerrain.Ground terrain) {
        // A profile held up by fill can still be a viable timber span even without two level approaches.
        for (int first = 1; first + 1 < rows.size(); first++) {
            int last = first;
            int drop = 0;
            while (last + 1 < rows.size()) {
                int clearance = dryFillClearance(rows.get(last), heights[last], bridge[last], terrain);
                if (clearance < 2) break;
                drop = Math.max(drop, clearance);
                last++;
            }
            if (last == first) continue;
            int from = first - 1, to = last;
            double spanSquared = rows.get(from).center().distSqr(rows.get(to).center());
            if (last - first >= MIN_DRY_SPAN - 1 && to - from <= maxLength && spanSquared <= maxLength * maxLength
                    && steepDryGorge(drop, spanSquared)
                    && !rows.get(from).land().wet() && !rows.get(to).land().wet()) {
                for (int i = first; i < last; i++) {
                    bridge[i] = true;
                    if (ledges != null) ledges[i] = null;
                }
            }
            first = last - 1;
        }
    }

    private static int dryFillClearance(SectStairway.Row row, int height, boolean bridge, SectTerrain.Ground terrain) {
        SectStairway.Land land = row.land();
        if (bridge || land.wet() || height - land.bed() > MAX_PIER_HEIGHT || land.high() - height > SectStairway.COUNTY_SURFACE_CUT)
            return 0;
        BlockPos center = row.center();
        return height - Math.max(land.mean(), terrain.at(center.getX(), center.getZ()));
    }

    private static @Nullable Span drySpan(List<SectStairway.Row> rows, int from, int limit, int maxLength) {
        if (limit - from < MIN_DRY_SPAN) return null;
        SectStairway.Row approach = rows.get(from);
        SectStairway.Land bank = approach.land();
        int deck = bank.low();
        if (bank.wet() || bank.high() > deck + SectStairway.COUNTY_SURFACE_CUT || rows.get(from + 1).land().high() >= deck)
            return null;
        int bed = deck, lowestTop = deck;
        for (int to = from + 1; to <= limit; to++) {
            SectStairway.Row row = rows.get(to);
            SectStairway.Land land = row.land();
            if (row.heading() != approach.heading() || land.wet()) return null;
            if (land.high() >= deck)
                return to - from >= MIN_DRY_SPAN && steepDryGorge(deck - lowestTop, approach.center().distSqr(row.center()))
                        && land.low() >= deck - ABUTMENT_FILL && land.high() <= deck + SectStairway.COUNTY_SURFACE_CUT
                        && approach.center().distSqr(row.center()) <= maxLength * maxLength
                        ? new Span(from + 1, to - 1, from, to, deck, true) : null;
            bed = Math.min(bed, land.bed());
            lowestTop = Math.min(lowestTop, land.high());
            if (deck - bed > MAX_PIER_HEIGHT) return null;
        }
        return null;
    }

    static List<Span> lowerDecks(List<SectStairway.Row> rows, List<Span> spans, int maxLength, int drop) {
        List<Span> lowered = new ArrayList<>(spans.size());
        int previous = 0;
        for (Span span : spans) {
            Span replacement = span;
            if (span.raised() && !span.dry()) {
                List<SectStairway.Row> channel = rows.subList(span.firstWet(), span.lastWet() + 1);
                int water = channel.stream().mapToInt(row -> row.land().water()).max().orElseThrow();
                int bed = channel.stream().mapToInt(row -> row.land().bed()).min().orElseThrow();
                int ceiling = span.deck() - drop;
                Span shorter = raised(rows, span.firstWet(), span.lastWet(), water, bed, previous, maxLength, ceiling);
                if (shorter != null && shorter.firstBank() >= span.firstBank() && shorter.lastBank() <= span.lastBank())
                    replacement = shorter;
            }
            lowered.add(replacement);
            previous = Math.max(replacement.lastWet() + 1, replacement.lastBank() + 1);
        }
        return lowered;
    }

    private static @Nullable Span raised(List<SectStairway.Row> rows, int first, int last, int water, int bed, int previous, int maxLength, int ceiling) {
        for (int deck = Math.min(ceiling, bed + MAX_PIER_HEIGHT); deck >= water + MIN_RISE; deck--) {
            int from = bank(rows, first, -1, deck, Math.max(previous, last - maxLength));
            if (from < 0) continue;
            int to = bank(rows, last, 1, deck, Math.min(rows.size() - 1, from + maxLength));
            if (to < 0 || rows.get(from).center().distSqr(rows.get(to).center()) > maxLength * maxLength) continue;
            Span candidate = new Span(first, last, from, to, deck, false);
            if (fitsDeck(rows, candidate, MIN_RISE)) return candidate;
        }
        return null;
    }

    private static int bank(List<SectStairway.Row> rows, int wet, int step, int deck, int limit) {
        Direction heading = rows.get(wet).heading();
        for (int i = wet + step; step * (limit - i) >= 0; i += step) {
            SectStairway.Row row = rows.get(i);
            SectStairway.Land land = row.land();
            if (row.heading() != heading || land.wet() || land.high() > deck + ABUTMENT_CUT || deck - land.bed() > MAX_PIER_HEIGHT)
                break;
            if (land.low() >= deck - ABUTMENT_FILL) return i;
        }
        return -1;
    }
}
