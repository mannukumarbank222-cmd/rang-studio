package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RouterTest {
    private static CommandParser.Cmd b(String s) { return Router.before(s); }

    @Test public void videoRequests() {
        CommandParser.Cmd c = b("भारत के इतिहास पर एक छोटा वीडियो बनाओ");
        assertNotNull(c);
        assertEquals("video", c.type);
        assertEquals("short", c.b);
        assertTrue(c.a, c.a.contains("भारत"));
        c = b("make a long video about solar system");
        assertEquals("video", c.type);
        assertEquals("long", c.b);
        assertEquals("solar system", c.a);
        assertEquals("", b("वीडियो बनाओ").a);
        // playing a video is NOT making one
        assertNull(b("YouTube पर गाने का वीडियो चलाओ"));
    }

    @Test public void notificationsAndReply() {
        assertEquals("notifications", b("मेरे नए मैसेज पढ़कर सुनाओ").type);
        assertEquals("notifications", b("किसका मैसेज आया है").type);
        CommandParser.Cmd r = b("पापा को जवाब दो कि मैं आ रहा हूँ");
        assertEquals("reply", r.type);
        assertEquals("पापा", r.a);
        assertEquals("मैं आ रहा हूँ", r.b);
        assertNull(b("पापा को मैसेज भेजो कि खाना खा लिया"));
        assertNull(b("पापा को मैसेज करके बताओ कि मैं आ रहा हूँ"));
        assertNull(b("मेरे सवाल का जवाब दो"));
    }

    @Test public void dndAndButtons() {
        assertEquals("on", b("डीएनडी चालू करो").a);
        assertEquals("off", b("do not disturb band karo").a);
        assertEquals("screenshot", b("स्क्रीनशॉट लो").a);
        assertEquals("back", b("वापस जाओ").a);
        assertEquals("lock", b("फ़ोन लॉक करो").a);
        assertEquals("home", b("होम स्क्रीन पर जाओ").a);
    }

    @Test public void strongAgentGoals() {
        assertEquals("agent", b("गैलरी से आखिरी फ़ोटो पापा को व्हाट्सएप पर भेजो").type);
        assertEquals("agent", b("सेटिंग्स में डार्क मोड चालू करो").type);
        assertNull(b("टॉर्च जलाओ"));
        assertNull(b("सोनू को कॉल करो"));
        assertNull(b("सब्सक्राइब का मतलब क्या है"));
        assertNull(b("वीडियो कैसे बनाते हैं"));
        assertNull(b("होम स्क्रीन का वॉलपेपर बदलो"));
    }

    @Test public void weakAgentGoalsOnlyAfterParser() {
        assertTrue(Router.agentGoal("इंस्टाग्राम खोलकर रील्स देखो"));
        assertFalse(Router.agentGoal("खाना कैसे बनाते हैं"));
        assertFalse(Router.agentGoal("नमस्ते"));
    }

    @Test public void youtubeQueryCleanup() {
        assertEquals("मोदी का भाषण", Router.cleanQuery("खोलकर मोदी का भाषण सर्च करके"));
        assertEquals("arijit songs", Router.cleanQuery("arijit songs"));
    }

    @Test public void settingsToggleWithHyphenatedWifi() {
        CommandParser.Cmd c = CommandParser.parse("सेटिंग्स में वाई-फ़ाई चालू करो");
        assertNotNull(c);
        assertEquals("settings", c.type);
        assertEquals("wifi", c.a);
        assertEquals("on", c.b);
    }
}
