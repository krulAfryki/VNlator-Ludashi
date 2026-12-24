package com.winlator.cmod.core;

/** Counts the time a game is actually in front of the player; time in the background is not play time. */
public final class PlayClock {
    private long since = -1;

    public void start(long now) {
        since = now;
    }

    /** The time not yet reported. The clock goes on when [keepRunning], else it stands until the next start. */
    public long take(long now, boolean keepRunning) {
        if (since < 0) return 0;
        long played = Math.max(0, now - since);
        since = keepRunning ? now : -1;
        return played;
    }
}
