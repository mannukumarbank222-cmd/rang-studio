package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CartoonLayoutTest {
    @Test public void backgroundsByKeyword() {
        assertEquals("haveli", CartoonLayout.bgKind("पुरानी हवेली का रहस्य"));
        assertEquals("haveli", CartoonLayout.bgKind("a crumbling mansion gate"));
        assertEquals("village", CartoonLayout.bgKind("गाँव के खेत में"));
        assertEquals("forest", CartoonLayout.bgKind("deep jungle"));
        assertEquals("city", CartoonLayout.bgKind("busy city street"));
        assertEquals("room", CartoonLayout.bgKind("room"));
        assertEquals("river", CartoonLayout.bgKind("नदी किनारे"));
        assertEquals("school", CartoonLayout.bgKind("school"));
        assertEquals("temple", CartoonLayout.bgKind("मंदिर में आरती"));
        assertEquals("park", CartoonLayout.bgKind("something else"));
        assertTrue(CartoonLayout.isNight("रात को"));
        assertTrue(CartoonLayout.isNight("at night"));
        assertFalse(CartoonLayout.isNight("sunny morning"));
    }

    @Test public void bodiesAndColoursFromSheet() {
        StoryPlan.Character boy = new StoryPlan.Character("raju", "राजू", "Raju", "male", 10, "", "yellow kurta and blue shorts");
        StoryPlan.Character dadi = new StoryPlan.Character("dadi", "दादी", "Dadi", "female", 70, "", "white saree with a red border");
        StoryPlan.Character w = new StoryPlan.Character("priya", "प्रिया", "Priya", "female", 28, "", "Mustard yellow kurta, teal trousers");
        assertEquals("boy", CartoonLayout.body(boy));
        assertEquals("oldwoman", CartoonLayout.body(dadi));
        assertEquals("woman", CartoonLayout.body(w));
        assertEquals(0xFFF9C80E, CartoonLayout.color(boy.clothes, 0, 0));
        assertEquals(0xFF1E63C6, CartoonLayout.color(boy.clothes, 1, 0));
        assertEquals(0xFFF5F5F5, CartoonLayout.color(dadi.clothes, 0, 0));
        assertEquals(0xFFD32F2F, CartoonLayout.color(dadi.clothes, 1, 0));
        assertEquals(0xFFD4A017, CartoonLayout.color(w.clothes, 0, 0));      // mustard kurta, not "yellow" as a 2nd garment
        assertEquals(0xFF00897B, CartoonLayout.color(w.clothes, 1, 0));      // teal trousers
        assertEquals(0xFFF5F5F5, CartoonLayout.color("cream dhoti, white kurta", 0, 0)); // the kurta is the top
        assertEquals(0xFF123456, CartoonLayout.color("#123456 shirt", 0, 0));
        assertEquals(7, CartoonLayout.color("", 0, 7));
    }

    @Test public void charactersFitInsideTheFrame() {
        for (boolean vertical : new boolean[]{true, false}) {
            int w = vertical ? 720 : 1280, h = vertical ? 1280 : 720;
            for (int n = 1; n <= 3; n++) {
                float[][] p = CartoonLayout.place(n, w, h, vertical);
                assertEquals(n, p.length);
                for (int i = 0; i < n; i++) {
                    float half = p[i][2] * 0.55f / 2;
                    assertTrue(p[i][0] - half >= 0 && p[i][0] + half <= w);
                    assertTrue(p[i][1] - p[i][2] >= 0);                 // head inside
                    assertTrue(p[i][1] < h * (vertical ? 0.72f : 0.85f)); // feet above the subtitles
                    if (i > 0) assertTrue(p[i][0] - p[i - 1][0] >= p[i][2] * 0.5f); // no overlap
                }
            }
        }
        // a very narrow frame shrinks the characters instead of overlapping them
        float[][] tight = CartoonLayout.place(3, 300, 1280, true);
        assertTrue(tight[1][0] - tight[0][0] >= tight[0][2] * 0.55f - 0.01f);
    }

    @Test public void animationCurves() {
        int closed = 0;
        for (int i = 0; i < 1000; i++) if (CartoonLayout.eyeOpen(i / 100.0, 42) < 0.3f) closed++;
        assertTrue("blinks a few times in 10 s, briefly", closed > 2 && closed < 60);
        float[] env = {0, 0, 1, 1, 0};
        assertEquals(0f, CartoonLayout.mouth(env, -1), 0f);
        assertTrue(CartoonLayout.mouth(env, 2.5 / StoryPlan.ENV_HZ) > 0.5f);
        assertEquals(0f, CartoonLayout.mouth(env, 10), 0f);
        assertEquals(0f, CartoonLayout.mouth(null, 1), 0f);
        assertTrue(Math.abs(CartoonLayout.bob(1.3, true, 1)) <= 0.0121f);
        float[] wk = CartoonLayout.walk(0.1, true, 0);
        assertTrue(wk[0] < 0);
        assertEquals(0f, CartoonLayout.walk(2.0, true, 0)[0], 0f);
        assertEquals(0f, CartoonLayout.walk(0.1, false, 0)[0], 0f);
        assertEquals(1, CartoonLayout.faceDir(100, 720));
        assertEquals(-1, CartoonLayout.faceDir(600, 720));
    }
}
