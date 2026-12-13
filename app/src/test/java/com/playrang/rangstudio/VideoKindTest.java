package com.playrang.rangstudio;

import static org.junit.Assert.*;

import org.junit.Test;

/** v6.1: video kinds — voice routing, aspect choice, offline plans. */
public class VideoKindTest {
    private static VideoKind route(String said) {
        CommandParser.Cmd c = Router.before(said);
        assertNotNull(said, c);
        assertEquals(said, "video", c.type);
        return VideoKind.detect(said);
    }

    @Test public void routesEveryKind() {
        assertSame(VideoKind.BHAJAN, route("भजन वीडियो बनाओ"));
        assertSame(VideoKind.BHAJAN, route("हनुमान जी की आरती का वीडियो बनाओ"));
        assertSame(VideoKind.WISH, route("जन्मदिन का वीडियो बनाओ"));
        assertSame(VideoKind.WISH, route("सोनू के बर्थडे का वीडियो बना दो"));
        assertSame(VideoKind.WISH, route("दिवाली की शुभकामना वीडियो बनाओ"));
        assertSame(VideoKind.CARTOON, route("शेर और चूहे का कार्टून वीडियो बनाओ"));
        assertSame(VideoKind.KIDS, route("बच्चों की नैतिक कहानी वाला वीडियो बनाओ"));
        assertSame(VideoKind.SHAYARI, route("दोस्ती पर शायरी वीडियो बनाओ"));
        assertSame(VideoKind.NEWS, route("बजट पर न्यूज़ वाला वीडियो बनाओ"));
        assertSame(VideoKind.FACTS, route("अंतरिक्ष के रोचक तथ्य पर वीडियो बनाओ"));
        assertSame(VideoKind.MOTIVATION, route("मोटिवेशनल वीडियो बनाओ"));
        assertSame(VideoKind.AD, route("मेरी दुकान का विज्ञापन वीडियो बनाओ"));
        assertSame(VideoKind.SLIDESHOW, route("मेरी फोटो से स्लाइडशो वीडियो बनाओ"));
        assertSame(VideoKind.AUTO, route("पुरानी हवेली का रहस्य पर वीडियो बनाओ"));
        assertSame(VideoKind.AUTO, VideoKind.detect("हिम्मत की कहानी"));
        assertSame(VideoKind.AUTO, VideoKind.detect(""));
    }

    @Test public void slideshowWithoutTheWordVideo() {
        CommandParser.Cmd c = Router.before("मेरी फोटो से स्लाइडशो बनाओ");
        assertNotNull(c);
        assertEquals("video", c.type);
    }

    @Test public void aspect() {
        assertTrue(VideoKind.verticalFor("", VideoKind.BHAJAN));
        assertFalse(VideoKind.verticalFor("", VideoKind.NEWS));
        assertFalse(VideoKind.verticalFor("long", VideoKind.WISH));
        assertTrue(VideoKind.verticalFor("short", VideoKind.NEWS));
        assertEquals("long", Router.before("यूट्यूब के लिए 16:9 भजन वीडियो बनाओ").b);
    }

    @Test public void byIdAndPlannerTopic() {
        for (VideoKind k : VideoKind.ALL) assertSame(k, VideoKind.byId(k.id));
        assertSame(VideoKind.AUTO, VideoKind.byId("nope"));
        assertEquals("ताजमहल", VideoKind.AUTO.plannerTopic("ताजमहल"));
        assertTrue(VideoKind.BHAJAN.plannerTopic("शिव").contains("DEVOTIONAL"));
    }

    @Test public void offlinePlansRender() {
        for (VideoKind k : VideoKind.ALL) {
            StoryPlan.Story st = k.offline("दिवाली", 5);
            assertFalse(k.id, st.scenes.isEmpty());
            for (VideoPlan.Scene s : st.scenes) {
                assertFalse(k.id, s.lines.isEmpty());
                assertFalse(k.id, s.text.isEmpty());
                assertFalse(k.id, s.setting.isEmpty());
            }
            if (k.noCast) assertTrue(k.id, st.chars.isEmpty());
            if (k.storyMode("दिवाली")) assertTrue(k.id, st.story() && st.chars.size() >= 2);
        }
        assertEquals(5, VideoKind.SLIDESHOW.offline("गोवा ट्रिप", 5).scenes.size());
        assertEquals("मेरी यादें", VideoKind.SLIDESHOW.topicFor("मेरी फोटो से"));
        assertEquals("गोवा ट्रिप", VideoKind.SLIDESHOW.topicFor("गोवा ट्रिप की फोटो से"));
        assertEquals("शिव भजन", VideoKind.BHAJAN.topicFor("शिव भजन"));
        assertEquals("गोवा ट्रिप", VideoKind.SLIDESHOW.offline("गोवा ट्रिप", 5).scenes.get(0).text);
        StoryPlan.Story kids = VideoKind.KIDS.offline("ईमानदार लकड़हारा", 0);
        assertTrue(kids.scenes.get(kids.scenes.size() - 1).text.contains("सीख:"));
    }

    @Test public void specs() {
        VideoPlan.Spec w = VideoPlan.spec(false, 0, false);
        assertEquals(1280, w.w); assertEquals(720, w.h); assertTrue(w.shortLen); assertEquals(45, w.targetSec);
        VideoPlan.Spec t = VideoPlan.spec(true, 3, false);
        assertEquals(720, t.w); assertEquals(180, t.targetSec); assertFalse(t.shortLen);
        VideoPlan.Spec q = VideoPlan.spec(false, 0, true);
        assertEquals(3, q.scenes); assertEquals(1280, q.w);
        assertEquals(120, VideoPlan.spec(false, 1).targetSec);
    }
}
