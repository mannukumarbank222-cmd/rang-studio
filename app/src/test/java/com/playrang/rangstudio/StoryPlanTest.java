package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;

public class StoryPlanTest {
    // shape of a real free-AI reply (2026-12-13), including the repeated "scenes" key some models emit
    static final String REPLY = "```json\n{\"title\":\"हवेली का रहस्य\",\"kind\":\"story\",\"style\":\"Indian cartoon illustration, Pixar-like 3D animation style\","
            + "\"characters\":[{\"id\":\"meera\",\"name\":\"मीरा\",\"en\":\"Meera\",\"gender\":\"female\",\"age\":22,\"look\":\"slim, long black hair in a braid\","
            + "\"clothes\":\"Mustard yellow kurta, teal trousers\"},{\"id\":\"baba\",\"name\":\"बाबा\",\"en\":\"Baba\",\"gender\":\"male\",\"age\":68,"
            + "\"look\":\"white beard\",\"clothes\":\"cream dhoti, white kurta\"}],"
            + "\"scenes\":[{\"setting\":\"haveli\",\"image\":\"draft\"}],"
            + "\"scenes\":[{\"setting\":\"haveli\",\"time\":\"night\",\"chars\":[\"meera\"],\"action\":\"walk\",\"image\":\"Meera walks to a crumbling mansion gate at night\","
            + "\"search\":\"old mansion gate night\",\"lines\":[{\"who\":\"narrator\",\"text\":\"रात को मीरा हवेली पहुँची।\"},{\"who\":\"Meera\",\"text\":\"यहाँ कौन है?\"}]},"
            + "{\"setting\":\"room\",\"time\":\"night\",\"chars\":[\"meera\",\"baba\"],\"action\":\"surprised\",\"image\":\"पुराना कमरा\",\"lines\":["
            + "{\"who\":\"baba\",\"text\":\"डरो मत बेटी।\"},{\"who\":\"stranger\",\"text\":\"कौन?\"}]}]}\n```";

    private static StoryPlan.Story parsed() {
        StoryPlan.Story st = new StoryPlan.Story();
        assertEquals(2, StoryPlan.parseInto(REPLY, st));
        StoryPlan.normalize(st, "पुरानी हवेली का रहस्य");
        return st;
    }

    @Test public void parsesStoryWithCharactersAndLines() {
        StoryPlan.Story st = parsed();
        assertEquals("हवेली का रहस्य", st.title);
        assertTrue(st.story());
        assertEquals(2, st.chars.size());
        StoryPlan.Character m = st.find("meera");
        assertNotNull(m);
        assertEquals("मीरा", m.name);
        assertEquals("adult", m.type);
        assertEquals("old", st.find("baba").type);
        VideoPlan.Scene s0 = st.scenes.get(0);
        assertEquals(2, s0.lines.size());
        assertEquals("narrator", s0.lines.get(0).who);
        assertEquals("meera", s0.lines.get(1).who);           // "Meera" matched by English name
        assertEquals("haveli", s0.setting);
        assertEquals("night", s0.time);
        assertTrue(s0.text.contains("यहाँ कौन है?"));
        VideoPlan.Scene s1 = st.scenes.get(1);
        assertEquals("narrator", s1.lines.get(1).who);          // unknown speaker → narrator voice
        assertFalse(s1.prompt.contains("पुराना"));               // Hindi never reaches the image prompt
        assertFalse(s1.prompt.isEmpty());                        // a default English prompt instead
    }

    @Test public void imagePromptRepeatsCharacterSheet() {
        StoryPlan.Story st = parsed();
        String p0 = StoryPlan.imagePrompt(st, st.scenes.get(0), true);
        String p1 = StoryPlan.imagePrompt(st, st.scenes.get(1), true);
        String sheet = st.find("meera").sheet();
        assertTrue(sheet, sheet.contains("22-year-old Indian woman") && sheet.contains("wearing Mustard yellow kurta, teal trousers"));
        assertTrue(p0.contains(sheet));
        assertTrue(p1.contains(sheet));                           // same words in every scene → consistent character
        assertTrue(p1.contains(st.find("baba").sheet()));
        assertTrue(p0.startsWith("Indian cartoon illustration"));
        assertTrue(p0.contains("No text"));
        assertTrue(p0.contains("Vertical 9:16"));
        assertTrue(p0.length() <= 900);
        for (char c : p1.toCharArray()) assertTrue("ascii only: " + p1, c < 128);
        // the same main character → the same seed
        assertEquals(StoryPlan.seedFor(st, st.scenes.get(0)), StoryPlan.seedFor(st, st.scenes.get(1)));
        assertEquals(st.find("meera").seed(), StoryPlan.seedFor(st, st.scenes.get(0)));
    }

    @Test public void factsGetAPresenterAndRealisticStyle() {
        StoryPlan.Story st = new StoryPlan.Story();
        StoryPlan.parseInto("{\"title\":\"चंद्रयान\",\"kind\":\"facts\",\"scenes\":[{\"lines\":[{\"who\":\"narrator\",\"text\":\"चंद्रयान-3 चाँद पर उतरा।\"}],"
                + "\"image\":\"Vikram lander on the moon surface\",\"search\":\"chandrayaan lander moon\"}]}", st);
        StoryPlan.normalize(st, "चंद्रयान-3");
        assertFalse(st.story());
        assertEquals(StoryPlan.STYLE_FACTS, st.style);
        assertEquals(1, st.chars.size());                         // presenter
        assertEquals(1, st.scenes.get(0).chars.size());
        assertEquals("chandrayaan lander moon", StoryPlan.keywords(st.scenes.get(0), ""));
        assertFalse(StoryPlan.imagePrompt(st, st.scenes.get(0), false).contains("Characters:")); // no cartoon presenter in a photo prompt
    }

    @Test public void oldSimpleShapeStillWorks() {
        StoryPlan.Story st = new StoryPlan.Story();
        assertEquals(2, StoryPlan.parseInto("{\"title\":\"x\",\"scenes\":[{\"text\":\"एक\",\"visual\":\"a tree\"},{\"text\":\"दो\",\"visual\":\"पेड़\"}]}", st));
        assertEquals("a tree", st.scenes.get(0).prompt);
        assertEquals("", st.scenes.get(1).prompt);
        assertEquals(0, StoryPlan.parseInto("sorry, I can't", new StoryPlan.Story()));
    }

    @Test public void offlineStoryAlwaysHasCharacters() {
        StoryPlan.Story st = StoryPlan.offline("पुरानी हवेली का रहस्य", true);
        assertTrue(st.scenes.size() >= 5);
        for (VideoPlan.Scene s : st.scenes) {
            assertTrue(StoryPlan.sceneChars(st, s).size() >= 1);
            assertFalse(s.lines.isEmpty());
            assertFalse(s.setting.isEmpty());
        }
        assertTrue(st.scenes.get(3).setting.equals("haveli"));
        java.util.Set<String> prompts = new HashSet<>();
        for (VideoPlan.Scene s : st.scenes) prompts.add(StoryPlan.imagePrompt(st, s, true));
        assertEquals(st.scenes.size(), prompts.size());          // no two scenes get the same AI picture
        StoryPlan.Story f = StoryPlan.offline("योग के फायदे", false);
        assertEquals(1, f.chars.size());
        assertEquals("meera", f.scenes.get(0).lines.get(0).who);
        assertTrue(StoryPlan.looksLikeStory("पुरानी हवेली का रहस्य"));
        assertFalse(StoryPlan.looksLikeStory("चंद्रयान-3 क्या है"));
    }

    @Test public void linesSubtitlesAndSpeakerNames() {
        StoryPlan.Story st = parsed();
        VideoPlan.Scene s = st.scenes.get(0);
        double narr = StoryPlan.layoutLines(s.lines, new double[]{2.0, 1.0});
        assertEquals(2.0 + StoryPlan.LINE_GAP + 1.0, narr, 1e-9);
        assertEquals(0, StoryPlan.lineAt(s.lines, 0.5));
        assertEquals(-1, StoryPlan.lineAt(s.lines, 2.1));        // the gap between speakers
        assertEquals(1, StoryPlan.lineAt(s.lines, 2.5));
        List<StoryPlan.Sub> subs = StoryPlan.subs(s, st, 30);
        assertEquals("", subs.get(0).who);                        // narrator: no name
        StoryPlan.Sub last = subs.get(subs.size() - 1);
        assertEquals("मीरा", last.who);
        assertEquals("मीरा: यहाँ कौन है?", last.shown());
        assertEquals(subs.size() - 1, StoryPlan.subAt(subs, 2.6));
        assertEquals(0, StoryPlan.subAt(subs, -0.2));
        for (StoryPlan.Sub x : subs) assertTrue(x.t1 >= x.t0);
    }

    @Test public void voicesDifferPerCharacter() {
        StoryPlan.Story st = parsed();
        float[] n = StoryPlan.voiceFor(null), m = StoryPlan.voiceFor(st.find("meera")), b = StoryPlan.voiceFor(st.find("baba"));
        assertEquals(1.0f, n[0], 0f);
        assertTrue(m[0] > n[0]);
        assertTrue(b[0] < n[0]);
        assertTrue(b[1] < n[1]);
        StoryPlan.Character kid = new StoryPlan.Character("raju", "राजू", "Raju", "male", 10, "", "");
        assertTrue(StoryPlan.voiceFor(kid)[0] > m[0] - 0.2f);
    }

    @Test public void aiPictureOrderAndRateLimit() {
        assertEquals("[0, 6, 3, 1, 4, 2, 5]", StoryPlan.spreadOrder(7).toString());
        List<Integer> o = StoryPlan.spreadOrder(10);
        assertEquals(10, new HashSet<>(o).size());
        assertEquals(1, StoryPlan.spreadOrder(1).size());
        assertEquals(0, StoryPlan.spreadOrder(0).size());
        assertEquals(41, StoryPlan.retryAfter("41", ""));
        assertEquals(37, StoryPlan.retryAfter(null, "{\"error\":{\"message\":\"Free limit reached: 1 image every 45 seconds per IP. Retry after 37s, or get…\"}}"));
        assertEquals(-1, StoryPlan.retryAfter("", "x"));
        String u = StoryPlan.pollinationsUrl("Raju in a village, no text", 576, 1024, 1234, false);
        assertTrue(u, u.startsWith("https://image.pollinations.ai/prompt/Raju%20in%20a%20village%2C%20no%20text?width=576&height=1024&seed=1234"));
        assertTrue(StoryPlan.pollinationsUrl("x", 1, 1, 1, true).startsWith("https://gen.pollinations.ai/image/"));
    }

    @Test public void englishOnlyAndKeywords() {
        assertEquals("", StoryPlan.englishOnly("पुरानी हवेली"));
        assertEquals("old haveli at night", StoryPlan.englishOnly("old haveli (पुरानी) at night"));
        VideoPlan.Scene s = new VideoPlan.Scene();
        s.prompt = "An old haunted haveli at night, wide shot";
        assertEquals("old haunted haveli", StoryPlan.keywords(s, ""));
    }

    @Test public void lipSyncEnvelope() {
        short[] pcm = new short[24000];
        for (int i = 12000; i < 24000; i++) pcm[i] = (short) (Math.sin(i * 0.2) * 12000);
        float[] e = StoryPlan.envelope(pcm, 24000);
        assertEquals(50, e.length);
        assertEquals(0f, e[5], 0f);       // silence → closed mouth
        assertTrue(e[40] > 0.5f);         // speech → open
        assertEquals(0, StoryPlan.envelope(null, 24000).length);
    }

    @Test public void sourcesSummary() {
        StoryPlan.Story st = parsed();
        st.scenes.get(0).source = StoryPlan.SRC_POLLI;
        st.scenes.get(1).source = StoryPlan.SRC_CARTOON;
        assertEquals("1 AI चित्र • 1 कार्टून दृश्य (किरदारों के साथ)", StoryPlan.sourceSummary(st.scenes));
        assertTrue(StoryPlan.sourcesText(st.scenes).startsWith("दृश्य 1: AI · Pollinations"));
    }
}
