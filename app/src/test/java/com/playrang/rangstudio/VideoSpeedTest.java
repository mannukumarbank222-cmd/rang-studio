package com.playrang.rangstudio;

import static org.junit.Assert.*;

import java.util.List;

import org.junit.Test;

/** v6.0 faster video maker: planner batches, timing report, combined progress, silence for a failed voice line. */
public class VideoSpeedTest {
    @Test public void batchesCoverEveryScene() {
        List<int[]> b = VideoPlan.batches(46, 12);
        assertEquals(4, b.size());
        assertArrayEquals(new int[]{0, 12}, b.get(0));
        assertArrayEquals(new int[]{36, 10}, b.get(3));
        int sum = 0;
        for (int[] x : b) sum += x[1];
        assertEquals(46, sum);
        assertEquals(1, VideoPlan.batches(7, 12).size());
        assertTrue(VideoPlan.batches(0, 12).isEmpty());
    }

    @Test public void clockAndTiming() {
        assertEquals("0:00", VideoPlan.clock(0));
        assertEquals("2:05", VideoPlan.clock(125000));
        assertEquals("0:09", VideoPlan.clock(9400));
        String t = VideoPlan.timing(new String[]{"कहानी", "आवाज़", "चित्र"}, new long[]{12000, 0, 61000}, 151000);
        assertEquals("⏱️ कुल 2:31 — कहानी 0:12 • चित्र 1:01", t);
        assertEquals("⏱️ कुल 0:05", VideoPlan.timing(new String[]{"a"}, new long[]{0}, 5000));
    }

    @Test public void combinedProgressMovesWithBothParts() {
        assertEquals(8, VideoPlan.combinedPct(0, 10, 0, 7));
        assertEquals(58, VideoPlan.combinedPct(10, 10, 7, 7));
        int mid = VideoPlan.combinedPct(10, 10, 0, 7);
        assertTrue(mid > 8 && mid < 58);
        assertTrue(VideoPlan.combinedPct(10, 10, 3, 7) > mid);
        assertEquals(58, VideoPlan.combinedPct(0, 0, 0, 0));
    }

    @Test public void silenceKeepsSubtitleReadable() {
        assertEquals(1.2, VideoPlan.silenceFor(null), 1e-9);
        assertEquals(1.2, VideoPlan.silenceFor("हाँ"), 1e-9);
        assertEquals(6.5, VideoPlan.silenceFor(new String(new char[100]).replace('\0', 'क')), 1e-9);
        assertEquals(12, VideoPlan.silenceFor(new String(new char[1000]).replace('\0', 'क')), 1e-9);
    }
}
