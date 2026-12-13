package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Opt-in wall-clock splits on the actual planner thread. No file I/O, logging or replay during planning.
 */
public final class MountainProfile {
    private static final ScopedValue<MountainProfile> CURRENT = ScopedValue.newInstance();
    private final List<Split> splits = new ArrayList<>();
    private ChunkPos root;
    private int attempt;
    private long previous;

    private MountainProfile() {
    }

    public static List<Split> capture(Runnable survey) {
        MountainProfile profile = new MountainProfile();
        ScopedValue.where(CURRENT, profile).run(survey);
        return List.copyOf(profile.splits);
    }

    static void begin(ChunkPos root, int attempt) {
        if (!CURRENT.isBound()) return;
        MountainProfile profile = CURRENT.get();
        profile.root = root;
        profile.attempt = attempt;
        profile.previous = System.nanoTime();
    }

    static void split(int phase, String part) {
        if (!CURRENT.isBound()) return;
        MountainProfile profile = CURRENT.get();
        long now = System.nanoTime();
        profile.splits.add(new Split(profile.root, profile.attempt, phase, part, now - profile.previous));
        profile.previous = now;
    }

    public record Split(ChunkPos root, int attempt, int phase, String part, long nanos) {
    }
}
