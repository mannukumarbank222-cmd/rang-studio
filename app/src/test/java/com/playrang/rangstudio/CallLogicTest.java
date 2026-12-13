package com.playrang.rangstudio;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** v6.1 📞 call mode: clock, hang-up phrases, summary line. */
public class CallLogicTest {
    @Test public void clock() {
        assertEquals("0:00", CallLogic.clock(0));
        assertEquals("0:20", CallLogic.clock(20500));
        assertEquals("12:05", CallLogic.clock(725000));
        assertEquals("1:02:03", CallLogic.clock(3723000));
    }

    @Test public void hangup() {
        for (String s : new String[]{"बस", "बाय", "कॉल काटो", "फ़ोन रखो", "ठीक है फोन रख दो", "hang up", "ok bye"}) assertTrue(s, CallLogic.isHangup(s));
        for (String s : new String[]{"टॉर्च बंद करो", "मेरा काम कितना हुआ", "सोनू को कॉल करो", ""}) assertFalse(s, CallLogic.isHangup(s));
    }

    @Test public void summary() {
        assertEquals("📞 कॉल · 0:08 — कोई बात नहीं हुई।", CallLogic.summary(8000, new ArrayList<String[]>()));
        List<String[]> t = new ArrayList<>();
        t.add(new String[]{"मेरा काम कितना हुआ?", "🎬 वीडियो “ताजमहल” बन रहा है — 8 में से 5 चित्र बन गए।"});
        String s = CallLogic.summary(20000, t);
        assertTrue(s, s.startsWith("📞 कॉल · 0:20 — आपने पूछा “मेरा काम कितना हुआ?”, मैंने बताया “वीडियो ताजमहल बन रहा है"));
        t.add(new String[]{"धन्यवाद", "स्वागत है"});
        assertTrue(CallLogic.summary(20000, t).endsWith("(+1 और बातें)।"));
        String longQ = CallLogic.shorten("एक बहुत लंबा सवाल जो पचास अक्षरों से कहीं ज़्यादा लंबा है और कटना चाहिए ठीक से", 30);
        assertTrue(longQ, longQ.endsWith("…") && longQ.length() <= 31);
    }
}
