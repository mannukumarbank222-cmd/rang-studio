package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class VideoPlanTest {
    @Test public void specs() {
        VideoPlan.Spec s = VideoPlan.spec(true, 0);
        assertEquals(720, s.w);
        assertEquals(1280, s.h);
        assertEquals(60, s.maxSec);
        VideoPlan.Spec l = VideoPlan.spec(false, 10);
        assertEquals(1280, l.w);
        assertEquals(720, l.h);
        assertEquals(600, l.targetSec);
        assertEquals(120, VideoPlan.spec(false, 1).targetSec); // clamped to 2 min
        assertTrue(l.scenes >= 40);
    }

    @Test public void parsesScript() {
        String reply = "```json\n{\"title\":\"चंद्रयान-3\",\"scenes\":[{\"text\":\"भारत ने इतिहास रचा।\",\"visual\":\"rocket launch\"},"
                + "{\"narration\":\"चाँद के दक्षिणी ध्रुव पर उतरा।\",\"image\":\"moon surface\"}]}\n```";
        List<VideoPlan.Scene> sc = VideoPlan.parseScenes(reply);
        assertEquals(2, sc.size());
        assertEquals("चंद्रयान-3", VideoPlan.parseTitle(reply));
        assertEquals("moon surface", sc.get(1).visual);
        assertEquals(2, VideoPlan.parseScenes("[\"एक\", \"दो\"]").size());
        assertEquals(0, VideoPlan.parseScenes("sorry").size());
    }

    @Test public void userScriptSplitting() {
        String script = "यह पहला वाक्य है जो काफ़ी लंबा है और इसमें बहुत सारी बातें हैं। यह दूसरा वाक्य है जिसमें और जानकारी है। "
                + "तीसरा वाक्य कहानी को आगे बढ़ाता है। चौथा वाक्य अंत की ओर ले जाता है। पाँचवाँ वाक्य समाप्त करता है और धन्यवाद कहता है।";
        assertTrue(VideoPlan.looksLikeScript(script));
        List<VideoPlan.Scene> sc = VideoPlan.scenesFromText(script, 110, "");
        assertTrue(sc.size() >= 2);
        for (VideoPlan.Scene s : sc) assertTrue(s.text.length() <= 160);
        assertTrue(!VideoPlan.looksLikeScript("चंद्रयान 3"));
    }

    private static List<VideoPlan.Scene> scenes(double... narr) {
        List<VideoPlan.Scene> l = new ArrayList<>();
        for (double n : narr) { VideoPlan.Scene s = new VideoPlan.Scene("x", "y"); s.narr = n; l.add(s); }
        return l;
    }

    @Test public void shortIsKeptBetween15And60() {
        List<VideoPlan.Scene> l = scenes(10, 10, 10, 10, 10, 10, 10, 10);
        VideoPlan.fit(l, VideoPlan.spec(true, 0));
        assertTrue(VideoPlan.total(l) <= 60.0001);
        assertTrue(l.size() < 8);
        List<VideoPlan.Scene> s = scenes(2, 2);
        VideoPlan.fit(s, VideoPlan.spec(true, 0));
        assertEquals(15.0, VideoPlan.total(s), 0.001);
        List<VideoPlan.Scene> big = scenes(90);
        VideoPlan.fit(big, VideoPlan.spec(true, 0));
        assertEquals(60.0, VideoPlan.total(big), 0.001);
    }

    @Test public void longIsCappedAt10Minutes() {
        double[] n = new double[80];
        java.util.Arrays.fill(n, 12);
        List<VideoPlan.Scene> l = scenes(n);
        VideoPlan.fit(l, VideoPlan.spec(false, 10));
        assertTrue(VideoPlan.total(l) <= 600.0001);
    }

    @Test public void timeline() {
        List<VideoPlan.Scene> l = scenes(4, 4);
        VideoPlan.fit(l, VideoPlan.spec(false, 2));
        double[] st = new double[1];
        assertEquals(0, VideoPlan.sceneAt(l, 0.1, st));
        assertEquals(1, VideoPlan.sceneAt(l, l.get(0).dur + 0.01, st));
        assertEquals(l.get(0).dur, st[0], 1e-9);
        assertEquals(1, VideoPlan.sceneAt(l, 9999, st)); // past the end → last scene
        assertEquals(240, VideoPlan.frames(10, 24));
        assertEquals(0f, VideoPlan.fadeIn(0.5, 5, true), 0f);
        assertTrue(VideoPlan.fadeIn(4.9, 5, true) > 0.7f);
        assertEquals(0f, VideoPlan.fadeIn(4.9, 5, false), 0f);
    }

    @Test public void subtitles() {
        List<String> c = VideoPlan.chunks("भारत ने चंद्रयान तीन को चाँद के दक्षिणी ध्रुव के पास सफलतापूर्वक उतारा। यह बड़ी कामयाबी है।", 26);
        assertTrue(c.size() >= 3);
        for (String s : c) assertTrue(s, s.length() <= 26 || !s.contains(" "));
        assertEquals(0, VideoPlan.chunkAt(c, 0.0, 6));
        assertEquals(c.size() - 1, VideoPlan.chunkAt(c, 100, 6));
        int mid = VideoPlan.chunkAt(c, VideoPlan.LEAD + 3, 6);
        assertTrue(mid > 0 && mid < c.size());
        assertEquals(-1, VideoPlan.chunkAt(new ArrayList<String>(), 1, 1));
    }

    @Test public void kenBurnsAlwaysCovers() {
        for (int i = 0; i < 8; i++) for (double p = 0; p <= 1.0; p += 0.1) {
            float[] k = VideoPlan.kenBurns(i, p);
            assertTrue(k[0] >= 1.0f);
            assertTrue(Math.abs(k[1]) <= k[0] - 1.0f + 1e-6);
            assertTrue(Math.abs(k[2]) <= k[0] - 1.0f + 1e-6);
        }
        assertTrue(VideoPlan.kenBurns(0, 1)[0] > VideoPlan.kenBurns(0, 0)[0]); // zoom in
        assertTrue(VideoPlan.kenBurns(1, 1)[0] < VideoPlan.kenBurns(1, 0)[0]); // zoom out
    }

    @Test public void fileNames() {
        String f = VideoPlan.fileName("चंद्रयान: 3 / कहानी?");
        assertTrue(f, f.startsWith("Mitra_") && f.endsWith(".mp4"));
        assertTrue(!f.contains("/") && !f.contains(":") && !f.contains("?"));
    }
}
