package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** v5.1: "X को ₹N भेजो" → UPI intent after confirmation; agent browser path, "जारी रखो", PIN screens, screen summary. */
public class PayAndAgentTest {
    private static void pay(String said, String who, String amt) {
        CommandParser.Cmd c = CommandParser.parse(said);
        assertTrue(said + " → " + (c == null ? null : c.type), c != null && "pay".equals(c.type));
        assertEquals(who, c.a);
        assertEquals(amt, c.b);
    }

    @Test public void paymentCommands() {
        pay("राजू को ₹500 भेजो", "राजू", "500");
        pay("राजू को 500 रुपये भेज दो", "राजू", "500");
        pay("मम्मी को 1,000 रुपए भेजो", "मम्मी", "1000");
        pay("Raju ko 100 rs bhejo", "Raju", "100");
        pay("send 200 rupees to raju@ybl", "raju@ybl", "200");
        pay("पापा को ₹250 का पेमेंट करो", "पापा", "250");
        pay("sonu ko 300 rupaye de do", "sonu", "300");
        pay("राजू को पैसे भेजो", "राजू", "");
        assertEquals("call_contact", CommandParser.parse("राजू को कॉल करो").type);
        assertEquals("upi", CommandParser.parse("पैसे भेजने हैं").type);
        CommandParser.Cmd m = CommandParser.parse("राजू को मैसेज भेजो कि 500 रुपये भेज दो");
        assertFalse("pay".equals(m == null ? null : m.type));     // a message about money is not a payment
        CommandParser.Cmd q = CommandParser.parse("500 रुपये कैसे भेजें");
        assertFalse(q != null && "pay".equals(q.type));
    }

    @Test public void upiIntent() {
        assertEquals("500.00", UpiPay.amount("500"));
        assertEquals("1250.50", UpiPay.amount("1,250.5"));
        assertEquals("", UpiPay.amount("0"));
        assertEquals("", UpiPay.amount("abc"));
        assertEquals("", UpiPay.amount("900000"));
        assertEquals("raju12@ybl", UpiPay.findVpa("उनकी आईडी Raju12@ybl है"));
        assertEquals("raju.k@okaxis", UpiPay.findVpa("raju.k at the rate okaxis"));
        assertNull(UpiPay.findVpa("मुझे नहीं पता"));
        assertTrue(UpiPay.validVpa("9876543210@paytm"));
        assertFalse(UpiPay.validVpa("raju@"));
        assertEquals("upi://pay?pa=raju12%40ybl&pn=%E0%A4%B0%E0%A4%BE%E0%A4%9C%E0%A5%82&am=500.00&cu=INR&tn=Mitra%20se",
                UpiPay.uriString("raju12@ybl", "राजू", "500.00", "Mitra se"));
        assertEquals("upi://pay?pa=a%40b&cu=INR", UpiPay.uriString("a@b", "a@b", "", ""));
    }

    @Test public void browserPathAndContinue() {
        assertEquals("https://irctc.co.in", AgentPlan.siteUrl("irctc.co.in पर कल की ट्रेन देखो"));
        assertEquals("https://www.amazon.in/deals", AgentPlan.siteUrl("https://www.amazon.in/deals खोलकर सबसे सस्ता फ़ोन बताओ"));
        assertNull(AgentPlan.siteUrl("राजू को कॉल करो"));
        assertNull(AgentPlan.siteUrl("raju@ybl को भेजो"));
        assertTrue(Router.agentGoal("irctc.co.in पर कल की पटना की ट्रेन देखो"));
        assertFalse(Router.agentGoal("flipkart.com खोलो"));
        assertTrue(AgentPlan.isContinue("जारी रखो"));
        assertTrue(AgentPlan.isContinue("continue"));
        assertFalse(AgentPlan.isContinue("यूट्यूब पर गाना चलाओ और जारी रखो फिर कुछ और भी करो"));
        AgentPlan.Step st = AgentPlan.parse("{\"action\":\"open_website\",\"url\":\"irctc.co.in\",\"say\":\"खोल रहा हूँ\"}");
        assertEquals("open_url", st.action);
        assertEquals("irctc.co.in", st.url);
    }

    private static AgentPlan.Node node(int id, String text, boolean click, int t, int b) {
        AgentPlan.Node n = new AgentPlan.Node(id, "android.widget.TextView", text, "", click);
        n.l = 0; n.r = 700; n.t = t; n.b = b;
        return n;
    }

    @Test public void screenSummaryAndPin() {
        List<AgentPlan.Node> ns = new ArrayList<>();
        ns.add(node(0, "Search", true, 20, 120));
        ns.add(node(1, "Item A", true, 400, 480));
        ns.add(node(2, "Item A", true, 405, 482));                 // duplicate → dropped
        ns.add(node(3, "", false, 600, 650));                      // empty decoration → dropped
        ns.add(node(4, "Home", true, 1500, 1600));
        String d = AgentPlan.describe("com.android.chrome", ns, 4000);
        assertTrue(d, d.contains("[0] Item \"Search\" click @top"));
        assertTrue(d.contains("[4] Item \"Home\" click @bottom"));
        assertEquals(1, d.split("Item A", -1).length - 1);
        assertFalse(d.contains("[3]"));
        assertTrue(d.contains("web page with few readable elements"));
        assertTrue(AgentPlan.wantScreenshot("com.android.chrome", ns, 0, false));
        assertFalse(AgentPlan.isPinScreen("com.phonepe.app", ns));
        ns.add(node(5, "ENTER UPI PIN", false, 300, 360));
        assertTrue(AgentPlan.isPinScreen("com.phonepe.app", ns));
        assertTrue(AgentPlan.isPinScreen("org.npci.upiapp", new ArrayList<AgentPlan.Node>()));
    }
}
