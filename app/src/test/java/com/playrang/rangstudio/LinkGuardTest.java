package com.playrang.rangstudio;

import static org.junit.Assert.*;
import org.junit.Test;

public class LinkGuardTest {
    private static int lvl(String s) { return LinkGuard.checkText(s).level; }

    @Test public void officialSitesAreSafe() {
        assertEquals(LinkGuard.SAFE, lvl("https://www.onlinesbi.sbi/"));
        assertEquals(LinkGuard.SAFE, lvl("https://www.amazon.in/dp/B0C123"));
        assertEquals(LinkGuard.SAFE, lvl("https://www.youtube.com/watch?v=abc"));
        assertEquals(LinkGuard.SAFE, lvl("https://www.hdfcbank.com/personal"));
        assertEquals(LinkGuard.SAFE, lvl("https://www.irctc.co.in"));
        assertEquals(LinkGuard.SAFE, lvl("कल मिलते हैं, खाना खा लिया?"));
    }

    @Test public void fakeBankLinksAreDanger() {
        assertEquals(LinkGuard.DANGER, lvl("http://sbi-kyc-update.xyz/login"));
        assertEquals(LinkGuard.DANGER, lvl("https://hdfc-netbanking.secure-login.top"));
        assertEquals(LinkGuard.DANGER, lvl("https://paytm-cashback.in/claim"));
        assertEquals(LinkGuard.DANGER, lvl("http://192.168.4.20/sbi/login.php"));
        assertEquals(LinkGuard.DANGER, lvl("https://www.google.com@evil-site.ru/x"));
        assertEquals(LinkGuard.DANGER, lvl("https://xn--pypal-4ve.com"));
        assertEquals(LinkGuard.DANGER, lvl("https://free-app.site/download/bonus.apk"));
    }

    @Test public void shortenerAndBadTldCaution() {
        assertTrue(lvl("https://bit.ly/3abcXYZ") >= LinkGuard.CAUTION);
        assertTrue(lvl("https://my-shop.xyz") >= LinkGuard.CAUTION);
    }

    @Test public void fraudSms() {
        String sms = "प्रिय ग्राहक आपका SBI खाता बंद हो जाएगा, तुरंत KYC अपडेट करें: http://sbi-kyc.co/upd";
        assertEquals(LinkGuard.DANGER, lvl(sms));
        assertEquals(LinkGuard.DANGER, lvl("Dear customer your electricity will be disconnected tonight. call 98xxxx. urgent"));
        assertTrue(LinkGuard.verdict(LinkGuard.checkText(sms)).contains("1930"));
    }

    @Test public void extractsAndHosts() {
        assertEquals(2, LinkGuard.extractUrls("देखो www.flipkart.com और https://bit.ly/x।").size());
        assertEquals("evil-site.ru", LinkGuard.hostOf("https://www.google.com@evil-site.ru/x"));
        assertEquals("amazon.in", LinkGuard.hostOf("https://AMAZON.in:443/a?b"));
        assertTrue(LinkGuard.extractUrls("mail me at ram@gmail.com").isEmpty());
    }
}
