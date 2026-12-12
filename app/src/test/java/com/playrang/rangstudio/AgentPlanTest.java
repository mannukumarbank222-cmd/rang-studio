package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AgentPlanTest {
    private static AgentPlan.Node node(int id, String cls, String text, String desc, String viewId, boolean click) {
        AgentPlan.Node n = new AgentPlan.Node(id, cls, text, desc, click);
        n.viewId = viewId;
        return n;
    }

    @Test public void parsesPlainJson() {
        AgentPlan.Step s = AgentPlan.parse("{\"action\":\"tap\",\"id\":12,\"say\":\"सर्च दबा रहा हूँ\"}");
        assertEquals("tap", s.action);
        assertEquals(12, s.id);
        assertEquals("सर्च दबा रहा हूँ", s.say);
    }

    @Test public void parsesFencedAndChatty() {
        AgentPlan.Step s = AgentPlan.parse("Sure! Next step:\n```json\n{\"action\": \"type\", \"id\": \"4\", \"text\": \"भजन\"}\n```");
        assertEquals("type", s.action);
        assertEquals(4, s.id);
        assertEquals("भजन", s.text);
    }

    @Test public void normalisesSynonyms() {
        assertEquals("tap", AgentPlan.parse("{\"action\":\"click\",\"element\":3}").action);
        assertEquals(3, AgentPlan.parse("{\"action\":\"click\",\"element\":3}").id);
        assertEquals("open_app", AgentPlan.parse("{\"action\":\"open\",\"app\":\"YouTube\"}").action);
        assertEquals("YouTube", AgentPlan.parse("{\"action\":\"launch\",\"app\":\"YouTube\"}").app);
        assertEquals("done", AgentPlan.parse("{\"action\":\"finish\",\"say\":\"हो गया\"}").action);
        assertEquals("scroll", AgentPlan.parse("{'action':'swipe','dir':'up'}").action);
        assertEquals("up", AgentPlan.parse("{'action':'swipe','dir':'up'}").dir);
        assertEquals("tap_xy", AgentPlan.parse("{\"action\":\"tap_xy\",\"x\":500,\"y\":120}").action);
        assertEquals(500, AgentPlan.parse("{\"action\":\"tap_xy\",\"x\":500,\"y\":120}").x);
    }

    @Test public void invalidReplies() {
        assertFalse(AgentPlan.parse("मैं यह नहीं कर सकता").valid());
        assertFalse(AgentPlan.parse(null).valid());
        assertFalse(AgentPlan.parse("{\"foo\":1}").valid());
    }

    @Test public void describesScreen() {
        AgentPlan.Node a = node(0, "android.widget.EditText", "", "Search", "com.google.android.youtube:id/search_edit_text", true);
        a.editable = true;
        AgentPlan.Node b = node(1, "android.widget.Switch", "Wi-Fi", "", "", true);
        b.checkable = true;
        b.checked = true;
        String d = AgentPlan.describe("com.android.settings", Arrays.asList(a, b), 4000);
        assertTrue(d, d.contains("App: com.android.settings"));
        assertTrue(d, d.contains("[0] Input \"Search\" click edit"));
        assertTrue(d, d.contains("[1] Switch \"Wi-Fi\" click on"));
        String turn = AgentPlan.userTurn("वाई-फ़ाई चालू करो", new ArrayList<String>(), d, 1);
        assertTrue(turn.contains("GOAL: वाई-फ़ाई चालू करो"));
        assertTrue(turn.contains("nothing yet"));
    }

    @Test public void describeIsCapped() {
        List<AgentPlan.Node> l = new ArrayList<>();
        for (int i = 0; i < 200; i++) l.add(node(i, "android.widget.TextView", "item number " + i, "", "", true));
        String d = AgentPlan.describe("x", l, 1500);
        assertTrue(d.length() < 1700);
        assertTrue(d.contains("more below"));
    }

    @Test public void riskChecks() {
        assertEquals(AgentPlan.SEND, AgentPlan.risk(node(0, "android.widget.ImageButton", "", "Send", "com.whatsapp:id/send", true), "tap", ""));
        assertEquals(AgentPlan.SEND, AgentPlan.risk(node(0, "android.widget.Button", "भेजें", "", "", true), "tap", ""));
        assertEquals(AgentPlan.PAY, AgentPlan.risk(node(0, "android.widget.Button", "Pay ₹499", "", "", true), "tap", ""));
        assertEquals(AgentPlan.PAY, AgentPlan.risk(node(0, "android.widget.Button", "Place Order", "", "", true), "tap", ""));
        assertEquals(AgentPlan.DELETE, AgentPlan.risk(node(0, "android.widget.Button", "Delete", "", "", true), "tap", ""));
        assertEquals(AgentPlan.SAFE, AgentPlan.risk(node(0, "android.widget.Button", "Search", "", "", true), "tap", ""));
        assertEquals(AgentPlan.SAFE, AgentPlan.risk(node(0, "android.widget.TextView", "Display", "", "", true), "tap", ""));
        AgentPlan.Node pw = node(0, "android.widget.EditText", "", "", "", true);
        pw.password = true;
        assertEquals(AgentPlan.SECRET, AgentPlan.risk(pw, "type", "1234"));
        assertEquals(AgentPlan.SECRET, AgentPlan.risk(node(0, "android.widget.EditText", "Enter OTP", "", "", true), "type", "1234"));
        assertEquals(AgentPlan.SAFE, AgentPlan.risk(node(0, "android.widget.EditText", "Message", "", "", true), "type", "hi"));
        assertTrue(AgentPlan.question(AgentPlan.SEND, "").contains("भेज दूँ"));
    }

    @Test public void recipes() {
        List<AgentPlan.Node> wa = Arrays.asList(
                node(0, "android.widget.EditText", "खाना खा लिया", "", "com.whatsapp:id/entry", true),
                node(1, "android.widget.ImageButton", "", "Send", "com.whatsapp:id/send", true));
        wa.get(0).editable = true;
        assertEquals(1, AgentPlan.findSend(wa));
        AgentPlan.Node sw = node(2, "android.widget.Switch", "", "", "android:id/switch_widget", true);
        sw.checkable = true;
        AgentPlan.Node label = node(1, "android.widget.TextView", "Use Wi-Fi", "", "", false);
        assertEquals(2, AgentPlan.findSwitch(Arrays.asList(label, sw), "wi-fi"));
    }

    @Test public void yesNo() {
        assertEquals(1, AgentPlan.yesNo("हाँ भेज दो"));
        assertEquals(1, AgentPlan.yesNo("Haan"));
        assertEquals(1, AgentPlan.yesNo("ok send"));
        assertEquals(1, AgentPlan.yesNo("भेज दो ना"));
        assertEquals(-1, AgentPlan.yesNo("नहीं, मत भेजो"));
        assertEquals(-1, AgentPlan.yesNo("rehne do"));
        assertEquals(0, AgentPlan.yesNo("कौन सा वाला"));
    }
}
