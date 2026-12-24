package com.winlator.cmod.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PlayClockTest {
    @Test public void timeInTheBackgroundDoesNotCount() {
        PlayClock clock = new PlayClock();
        assertEquals(0, clock.take(500, true));
        clock.start(1000);
        assertEquals(100, clock.take(1100, true));   // periodic save
        assertEquals(50, clock.take(1150, false));   // app left
        assertEquals(0, clock.take(100_000, false)); // exit from the background
        clock.start(200_000);
        assertEquals(5, clock.take(200_005, true));
    }
}
