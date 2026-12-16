package com.playrang.rangstudio;

import static org.junit.Assert.*;
import org.junit.Test;

public class SecurityCommandTest {
    private static void is(String in, String type, String a) {
        CommandParser.Cmd c = CommandParser.parse(in);
        assertNotNull("not understood: " + in, c);
        assertEquals(in, type, c.type);
        if (a != null) assertEquals(in, a, c.a);
    }
    private static void notSec(String in) {
        CommandParser.Cmd c = CommandParser.parse(in);
        if (c != null) assertFalse(in + " -> " + c.type, c.type.equals("security") || c.type.equals("link_check"));
    }

    @Test public void securityCommands() {
        is("फोन की सुरक्षा जांचो", "security", "phone");
        is("मेरा फोन सुरक्षित है", "security", "phone");
        is("phone security check karo", "security", "phone");
        is("जासूसी ऐप चेक करो", "security", "apps");
        is("mere phone me virus hai kya scan karo", "security", "apps");
        is("ऐप्स की परमिशन की सुरक्षा जांच करो", "security", "apps");
        is("wifi surakshit hai check karo", "security", "wifi");
        is("फर्जी मैसेज जांच करो", "security", "link");
    }

    @Test public void linkCheck() {
        is("यह लिंक असली है? http://sbi-kyc.xyz/login", "link_check", null);
        is("check this link bit.ly/abc fake hai kya", "link_check", null);
    }

    @Test public void othersUntouched() {
        notSec("wifi चालू करो");
        notSec("youtube खोलो");
        notSec("बच्चों की सुरक्षा पर कहानी सुनाओ");
        notSec("google.com खोलो");
        notSec("पासवर्ड सुरक्षित कैसे रखें");
    }
}
