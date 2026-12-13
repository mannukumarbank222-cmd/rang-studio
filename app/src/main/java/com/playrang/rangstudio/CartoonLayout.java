package com.playrang.rangstudio;

import java.util.Locale;

/**
 * v5.1 on-device cartoon scenes — the pure-Java half (unit tested): which background a scene gets, day/night, which
 * body a character gets, colours from the character sheet, where characters stand, and the animation curves (blink,
 * mouth from narration loudness, idle bob, walk). {@link CartoonRenderer} draws it with Canvas.
 */
final class CartoonLayout {
    private CartoonLayout() {}

    static final String[] KINDS = {"haveli", "house", "room", "village", "forest", "city", "river", "school", "temple", "palace", "market", "road", "park"};

    private static final String[][] WORDS = {
            {"haveli", "हवेली", "mansion", "manor", "castle", "fort", "किला", "ruin", "खंडहर", "haunted", "भूतिया"},
            {"palace", "महल", "king", "राजा", "रानी", "queen", "court", "दरबार"},
            {"temple", "मंदिर", "mandir", "shrine", "pooja", "पूजा", "आरती", "god", "भगवान"},
            {"school", "स्कूल", "विद्यालय", "class", "कक्षा", "teacher", "शिक्षक", "student", "छात्र", "पढ़ाई"},
            {"room", "कमरा", "कमरे", "bedroom", "kitchen", "रसोई", "inside", "indoor", "hall", "अंदर", "living"},
            {"river", "नदी", "lake", "तालाब", "झील", "pond", "sea", "समुद्र", "ocean", "boat", "नाव", "ghat", "घाट", "water", "पानी"},
            {"forest", "जंगल", "forest", "jungle", "वन", "tree", "पेड़", "woods", "lion", "शेर", "tiger", "बाघ"},
            {"market", "बाज़ार", "बाजार", "market", "bazaar", "shop", "दुकान", "मेला", "fair"},
            {"city", "शहर", "city", "town", "street", "building", "मुंबई", "दिल्ली", "office", "ऑफिस", "traffic", "metro"},
            {"village", "गाँव", "गांव", "village", "farm", "खेत", "field", "किसान", "farmer", "hut", "झोपड़ी", "well", "कुआँ"},
            {"house", "घर", "house", "home", "courtyard", "आँगन", "door", "दरवाज़ा"},
            {"road", "सड़क", "road", "path", "रास्ता", "journey", "यात्रा", "highway"},
    };

    /** Background kind for a scene from its setting / prompt / Hindi text; "park" (open sky, trees) when nothing matches. */
    static String bgKind(String text) {
        String t = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String k : KINDS) if (t.trim().equals(k)) return k;
        for (String[] w : WORDS) for (String x : w) if (word(t, x)) return w[0];
        return "park";
    }

    /** Latin words match at a word start ("street" is not "tree"); Devanagari as a substring (inflections). */
    static boolean word(String t, String x) {
        if (!x.matches("[a-z].*")) return t.contains(x);
        int i = t.indexOf(x);
        while (i >= 0) {
            if (i == 0 || !Character.isLetter(t.charAt(i - 1))) return true;
            i = t.indexOf(x, i + 1);
        }
        return false;
    }

    private static final String[] NIGHT = {"night", "रात", "midnight", "moon", "चाँद", "dark", "अँधेरा", "अंधेरा", "अंधेरी", "ghost", "भूत", "रहस्य", "evening", "शाम", "haunted"};

    static boolean isNight(String text) {
        String t = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String x : NIGHT) if (word(t, x)) return true;
        return false;
    }

    /** man, woman, boy, girl, oldman, oldwoman */
    static String body(StoryPlan.Character c) {
        if (c == null) return "man";
        boolean f = c.female();
        if ("child".equals(c.type)) return f ? "girl" : "boy";
        if ("old".equals(c.type)) return f ? "oldwoman" : "oldman";
        return f ? "woman" : "man";
    }

    private static final String[][] COLORS = {
            {"saffron", "FF9933"}, {"orange", "F57C00"}, {"yellow", "F9C80E"}, {"golden", "E0A526"}, {"gold", "E0A526"}, {"mustard", "D4A017"},
            {"red", "D32F2F"}, {"maroon", "800020"}, {"crimson", "B71C1C"}, {"pink", "EC6FA5"}, {"magenta", "C2185B"}, {"purple", "7B1FA2"},
            {"violet", "8E24AA"}, {"blue", "1E63C6"}, {"navy", "1A237E"}, {"sky", "4FC3F7"}, {"teal", "00897B"}, {"turquoise", "26C6DA"},
            {"green", "2E7D32"}, {"olive", "808000"}, {"brown", "795548"}, {"khaki", "BDB76B"}, {"beige", "D7C4A3"}, {"cream", "F3E5AB"},
            {"white", "F5F5F5"}, {"grey", "8E8E8E"}, {"gray", "8E8E8E"}, {"black", "2B2B2B"}};

    private static final String[] TOP_W = {"kurta", "kurti", "shirt", "saree", "sari", "frock", "top", "blouse", "jacket", "dress", "sweater", "coat",
            "tunic", "vest", "uniform", "sherwani", "choli", "hoodie", "t-shirt", "tshirt"};
    private static final String[] BOTTOM_W = {"pant", "trouser", "jeans", "shorts", "dhoti", "pyjama", "pajama", "salwar", "skirt", "lehenga",
            "leggings", "churidar", "lungi", "border"};

    private static int firstColor(String seg) {
        int bestAt = Integer.MAX_VALUE;
        String best = null;
        for (String[] c : COLORS) {
            int at = seg.indexOf(c[0]);
            if (at >= 0 && at < bestAt) { bestAt = at; best = c[1]; }
        }
        java.util.regex.Matcher hm = java.util.regex.Pattern.compile("#([0-9a-f]{6})").matcher(seg);
        if (hm.find() && hm.start() < bestAt) return 0xFF000000 | Integer.parseInt(hm.group(1), 16);
        return best == null ? 0 : 0xFF000000 | Integer.parseInt(best, 16);
    }

    /**
     * Clothes colour from the character sheet: idx 0 = the top garment (kurta, shirt, saree, frock…), idx 1 = the
     * bottom / second garment (jeans, dhoti, shorts, border…). "Mustard yellow kurta, teal trousers" → mustard, teal.
     */
    static int color(String clothes, int idx, int fallback) {
        String t = clothes == null ? "" : clothes.toLowerCase(Locale.ROOT);
        String[] segs = t.split(",|;| and | with | & |/");
        int top = 0, bottom = 0;
        java.util.List<Integer> any = new java.util.ArrayList<>();
        for (String seg : segs) {
            int c = firstColor(seg);
            if (c == 0) continue;
            any.add(c);
            boolean isTop = false, isBottom = false;
            for (String w : TOP_W) if (seg.contains(w)) isTop = true;
            for (String w : BOTTOM_W) if (seg.contains(w)) isBottom = true;
            if (isTop && top == 0) top = c;
            else if (isBottom && bottom == 0) bottom = c;
        }
        if (idx == 0) {
            if (top != 0) return top;
            for (int c : any) if (c != bottom) return c;
            return fallback;
        }
        if (bottom != 0) return bottom;
        for (int c : any) if (c != top) return c;
        return fallback;
    }

    /** A skin tone per character (stable, warm Indian range). */
    static int skin(StoryPlan.Character c) {
        int[] tones = {0xFFE0AC7E, 0xFFC68A5E, 0xFFD69B6E, 0xFFB57A50, 0xFFEDBB8E};
        int h = c == null ? 0 : Math.abs((c.enName + c.id).hashCode());
        return tones[h % tones.length];
    }

    /**
     * Where n characters stand: {centreX, feetY, height} in pixels each. Characters share the lower part of the frame,
     * evenly spaced and fully inside it; children are drawn smaller by the renderer itself.
     */
    static float[][] place(int n, int w, int h, boolean vertical) {
        n = Math.max(1, Math.min(3, n));
        float[][] out = new float[n][3];
        float feet = vertical ? h * 0.68f : h * 0.80f;
        float height = vertical ? h * (n == 1 ? 0.42f : n == 2 ? 0.40f : 0.34f) : h * (n == 1 ? 0.62f : 0.56f);
        // the widest character (arms) is ~0.55 of its height: never let them overlap or leave the frame
        float maxW = height * 0.55f;
        float margin = w * 0.06f + maxW / 2;
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? w * 0.5f : margin + (w - 2 * margin) * i / (n - 1f);
            if (n == 2) x = w * (i == 0 ? 0.30f : 0.70f);
            out[i][0] = x;
            out[i][1] = feet;
            out[i][2] = height;
        }
        float minGap = n > 1 ? out[1][0] - out[0][0] : w;
        if (n > 1 && minGap < maxW) { // too tight (narrow frame): shrink
            float k = minGap / maxW;
            for (float[] o : out) o[2] *= k;
        }
        return out;
    }

    /** Eye openness 0..1: a quick blink every ~3-4.5 s, different per character. */
    static float eyeOpen(double t, int seed) {
        double period = 3.0 + (Math.abs(seed) % 15) / 10.0;
        double phase = (t + (Math.abs(seed) % 97) / 31.0) % period;
        double d = 0.16;
        if (phase > d) return 1f;
        double x = phase / d;           // 0..1
        return (float) Math.abs(1 - 2 * x); // 1 → 0 → 1
    }

    /** Mouth opening 0..1 at tNarr from the loudness envelope (smoothed over ±1 sample), 0 when not speaking. */
    static float mouth(float[] env, double tNarr) {
        if (env == null || env.length == 0 || tNarr < 0) return 0f;
        int i = (int) (tNarr * StoryPlan.ENV_HZ);
        if (i >= env.length) return 0f;
        float a = env[Math.max(0, i - 1)], b = env[i], c = env[Math.min(env.length - 1, i + 1)];
        return Math.min(1f, (a + 2 * b + c) / 4f * 1.3f);
    }

    /** Vertical idle bob in units of character height (speaking characters move a bit more). */
    static float bob(double t, boolean speaking, int seed) {
        double f = speaking ? 1.9 : 0.9;
        return (float) (Math.sin(t * Math.PI * 2 * f / 2 + seed) * (speaking ? 0.012 : 0.006));
    }

    /** Walk-in: during the first second of a "walk" scene characters walk in from the side. @return {xOffsetFraction of width, legPhase} */
    static float[] walk(double tScene, boolean walking, int idx) {
        if (!walking) return new float[]{0f, 0f};
        double d = 1.4;
        if (tScene >= d) return new float[]{0f, 0f};
        double p = tScene / d;
        double ease = 1 - (1 - p) * (1 - p);
        float dir = idx % 2 == 0 ? -1 : 1;
        return new float[]{(float) (dir * 0.22 * (1 - ease)), (float) Math.sin(tScene * Math.PI * 2 * 2.2)};
    }

    /** Which way a character looks: towards the frame centre (or the speaker). -1 left, 1 right. */
    static int faceDir(float x, int w) { return x < w / 2f ? 1 : -1; }
}
