package com.playrang.rangstudio;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

/** v6.1: live task progress — phrasing and status-question detection. */
public class TaskProgressTest {
    @Before public void reset() { TaskProgress.clear(); }

    @Test public void durations() {
        assertEquals("20 सेकंड", TaskProgress.duration(20000));
        assertEquals("1 मिनट 20 सेकंड", TaskProgress.duration(80000));
        assertEquals("2 मिनट", TaskProgress.duration(120000));
        assertEquals("लगभग 30 सेकंड", TaskProgress.etaText(28));
        assertEquals("लगभग 2 मिनट", TaskProgress.etaText(100));
        assertEquals("", TaskProgress.etaText(-1));
    }

    @Test public void countLines() {
        assertEquals("8 में से 5 चित्र बन गए", TaskProgress.countLine(5, 8, "चित्र", "बन गए"));
        assertEquals("सभी 14 आवाज़ें तैयार", TaskProgress.countLine(14, 14, "आवाज़ें", "तैयार"));
        assertEquals("8 चित्र अभी बाकी हैं", TaskProgress.countLine(0, 8, "चित्र", "बन गए"));
        assertEquals("", TaskProgress.countLine(1, 0, "चित्र", "बन गए"));
    }

    @Test public void describesRunningVideo() {
        long t0 = 1_000_000L;
        String id = TaskProgress.start("video", "ताजमहल", t0, false);
        TaskProgress.stage(id, "चित्र", 3, 6);
        TaskProgress.counts(id, 5, 8, "चित्र", "बन गए", 14, 14, "आवाज़ें", "तैयार");
        TaskProgress.progress(id, 62, 120, "…", t0 + 80000);
        String d = TaskProgress.describe(TaskProgress.get(id), t0 + 80000);
        assertTrue(d, d.contains("वीडियो “ताजमहल” बन रहा है"));
        assertTrue(d, d.contains("चरण 3/6: चित्र"));
        assertTrue(d, d.contains("8 में से 5 चित्र बन गए"));
        assertTrue(d, d.contains("सभी 14 आवाज़ें तैयार"));
        assertTrue(d, d.contains("62% पूरा"));
        assertTrue(d, d.contains("1 मिनट 20 सेकंड बीते"));
        assertTrue(d, d.contains("लगभग 2 मिनट बाकी"));
        // 60 s later the estimate has shrunk by 60 s
        assertTrue(TaskProgress.describe(TaskProgress.get(id), t0 + 140000).contains("लगभग 1 मिनट बाकी"));
    }

    @Test public void etaFromPercentWhenUnknown() {
        String id = TaskProgress.start("video", "x", 0, false);
        TaskProgress.progress(id, 50, -1, null, 60000);
        assertEquals(60, TaskProgress.etaLeft(TaskProgress.get(id), 60000), 0.5);
    }

    @Test public void answersFromRegistry() {
        long t0 = 5_000_000L;
        assertTrue(TaskProgress.answer("मेरा काम कितना हुआ?", t0).contains("कोई लंबा काम नहीं"));
        assertTrue(TaskProgress.answer("वीडियो कहाँ तक पहुँचा?", t0).contains("कोई वीडियो नहीं बन रहा"));
        String id = TaskProgress.start("video", "भजन", t0, false);
        TaskProgress.stage(id, "चित्र", 3, 6);
        TaskProgress.counts(id, 2, 7, "चित्र", "बन गए", 0, 0, "", "");
        TaskProgress.progress(id, 40, 90, null, t0);
        String a = TaskProgress.answer("वीडियो कहाँ तक पहुँचा?", t0 + 1000);
        assertTrue(a, a.contains("7 में से 2 चित्र बन गए"));
        String b = TaskProgress.answer("कितनी देर और लगेगी", t0 + 1000);
        assertTrue(b, b.startsWith("लगभग 2 मिनट और लगेंगे"));
        TaskProgress.finish(id, TaskProgress.DONE, "गैलरी › Movies › Mitra में है।", t0 + 125000);
        String c = TaskProgress.answer("वीडियो बन गया क्या", t0 + 130000);
        assertTrue(c, c.contains("बन गया — 2 मिनट 5 सेकंड लगे"));
        assertTrue(TaskProgress.aiLine(t0).isEmpty());
    }

    @Test public void queuedAndFailed() {
        String id = TaskProgress.start("video", "a", 0, true);
        assertTrue(TaskProgress.describe(TaskProgress.get(id), 0).contains("कतार"));
        TaskProgress.begin(id, 10);
        assertFalse(TaskProgress.aiLine(20).isEmpty());
        TaskProgress.finish(id, TaskProgress.FAILED, "इंटरनेट नहीं", 30);
        assertTrue(TaskProgress.describe(TaskProgress.get(id), 40).contains("नहीं बन पाया: इंटरनेट नहीं"));
        assertFalse(TaskProgress.anyActive());
    }

    @Test public void statusQuestions() {
        String[] yes = {"मेरा काम कितना हुआ?", "वीडियो कहाँ तक पहुँचा?", "वीडियो कहां तक पहुंचा", "वीडियो बन गया क्या", "कितनी देर और लगेगी",
                "कितना बाकी है", "video kitna hua", "status batao", "वीडियो का स्टेटस बताओ", "काम हो गया?", "progress kya hai video ka",
                "वीडियो कब तक बनेगा", "kitna time lagega"};
        String[] no = {"भजन वीडियो बनाओ", "ताजमहल पर वीडियो बनाओ", "आज मौसम कैसा है", "मुझे एक चुटकुला सुनाओ", "वीडियो बना दो", "मेरा एक काम करो",
                "कितने बजे हैं", "यूट्यूब पर भजन चलाओ", "वीडियो कैसे बनाते हैं", ""};
        for (String s : yes) assertTrue(s, TaskProgress.isStatusQuestion(s));
        for (String s : no) assertFalse(s, TaskProgress.isStatusQuestion(s));
    }

    @Test public void speakableStripsEmoji() {
        assertEquals("वीडियो बन रहा है, 50% पूरा", TaskProgress.speakable("🎬 वीडियो बन रहा है • 50% पूरा"));
        assertEquals("ताजमहल तैयार", TaskProgress.speakable("✅ “ताजमहल” तैयार"));
    }
}
