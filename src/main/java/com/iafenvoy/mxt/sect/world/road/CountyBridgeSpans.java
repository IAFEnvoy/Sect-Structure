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
    private static final int MIN_DRY_SPAN = 8;

    private CountyBridgeSpans() {
    }

    record Span(int firstWet, int lastWet, int firstBank, int lastBank, int deck, boolean dry) {
        boolean raised() {
            return this.firstBank >= 0;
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
            if (first == 0 || last == rows.size() - 1 || last - first + 1 > maxLength
                    || rows.get(first).center().distSqr(rows.get(last).center()) > maxLength * maxLength) return null;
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

    static List<Span> withDrySpans(List<SectStairway.Row> rows, List<Span> crossings, int maxLength) {
        if (maxLength < MIN_DRY_SPAN + 1) return crossings;
        List<Span> spans = new ArrayList<>();
        int crossing = 0;
        for (int from = 0; from < rows.size() - 1; from++) {
            Span next = crossing < crossings.size() ? crossings.get(crossing) : null;
            int limit = next == null ? rows.size() - 1 : next.raised() ? next.firstBank() : next.firstWet();
            if (from >= limit) {
                spans.add(crossings.get(crossing++));
                from = next.raised() ? next.lastBank() : next.lastWet();
                continue;
            }
            Span gorge = drySpan(rows, from, Math.min(limit - (next == null ? 0 : 1), from + maxLength), maxLength);
            if (gorge != null) {
                spans.add(gorge);
                from = gorge.lastBank();
            }
        }
        spans.addAll(crossings.subList(crossing, crossings.size()));
        return spans;
    }

    private static @Nullable Span drySpan(List<SectStairway.Row> rows, int from, int limit, int maxLength) {
        if (limit - from <= MIN_DRY_SPAN) return null;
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
            if (land.high() >= deck) {
                return to - from > MIN_DRY_SPAN && deck - lowestTop >= MIN_RISE
                        && land.low() >= deck - ABUTMENT_FILL && land.high() <= deck + SectStairway.COUNTY_SURFACE_CUT
                        && approach.center().distSqr(row.center()) <= maxLength * maxLength
                        ? new Span(from + 1, to - 1, from, to, deck, true) : null;
            }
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

    private static @Nullable Span raised(List<SectStairway.Row> rows, int first, int last, int water, int bed, int previous,
                                         int maxLength, int ceiling) {
        for (int deck = Math.min(ceiling, bed + MAX_PIER_HEIGHT); deck >= water + MIN_RISE; deck--) {
            int from = bank(rows, first, -1, deck, Math.max(previous, last - maxLength));
            if (from < 0) continue;
            int to = bank(rows, last, 1, deck, Math.min(rows.size() - 1, from + maxLength));
            if (to < 0 || rows.get(from).center().distSqr(rows.get(to).center()) > maxLength * maxLength) continue;
            boolean clear = true;
            for (int i = first; i <= last && clear; i++) clear = rows.get(i).land().high() <= deck + ABUTMENT_CUT;
            if (clear) return new Span(first, last, from, to, deck, false);
        }
        return null;
    }

    private static int bank(List<SectStairway.Row> rows, int wet, int step, int deck, int limit) {
        Direction heading = rows.get(wet).heading();
        for (int i = wet + step; step * (limit - i) >= 0; i += step) {
            SectStairway.Row row = rows.get(i);
            SectStairway.Land land = row.land();
            if (row.heading() != heading || land.wet() || land.high() > deck + ABUTMENT_CUT
                    || deck - land.bed() > MAX_PIER_HEIGHT) break;
            if (land.low() >= deck - ABUTMENT_FILL) return i;
        }
        return -1;
    }
}
