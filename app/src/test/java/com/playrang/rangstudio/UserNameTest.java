package com.playrang.rangstudio;

import static org.junit.Assert.*;

import org.junit.Test;

/** v6.0 "मित्र अस्त्र": Google name → what the app calls the user, greetings, sign-in errors, name commands, wake word. */
public class UserNameTest {
    @Test public void firstNameFromGoogleDisplayName() {
        assertEquals("Mannu", UserName.firstName("Mannu Kumar"));
        assertEquals("Priya", UserName.firstName("Dr. Priya Sharma"));
        assertEquals("", UserName.firstName(null));
        assertEquals("", UserName.firstName("   "));
        assertEquals("राहुल", UserName.firstName("राहुल वर्मा"));
    }

    @Test public void romanNamesBecomeDevanagari() {
        assertEquals("मन्नू", UserName.toDevanagari("Mannu"));
        assertEquals("सोनू", UserName.toDevanagari("SONU"));
        assertEquals("राहुल", UserName.toDevanagari("rahul"));
        // rule-based (not in the known list)
        assertEquals("बब्लू", UserName.toDevanagari("Bablu"));
        assertEquals("दीपिका", UserName.toDevanagari("Deepika"));
        assertEquals("नीरज", UserName.toDevanagari("Neeraj"));
        assertEquals("मीना", UserName.toDevanagari("Meena"));
        // already Devanagari / other scripts: unchanged
        assertEquals("मन्नू", UserName.toDevanagari("मन्नू"));
        assertEquals("", UserName.toDevanagari(null));
    }

    @Test public void suggestPrefersGivenName() {
        assertEquals("मन्नू", UserName.suggest("Mannu Kumar", "Mannu"));
        assertEquals("मन्नू", UserName.suggest("Mannu Kumar", null));
        assertEquals("", UserName.suggest(null, null));
    }

    @Test public void addressAndGreetings() {
        assertEquals("मन्नू जी", UserName.address("मन्नू"));
        assertEquals("मन्नू जी", UserName.address("मन्नू जी"));
        assertEquals("", UserName.address(" "));
        assertTrue(UserName.greeting("मन्नू", true).startsWith("नमस्ते मन्नू जी!"));
        assertTrue(UserName.greeting("मन्नू", true).contains("मित्र अस्त्र"));
        assertEquals("नमस्ते मन्नू जी! बोलिए, क्या करूँ?", UserName.greeting("मन्नू", false));
        assertTrue(UserName.greeting("", true).contains("मैं मित्र अस्त्र हूँ"));
        assertTrue(UserName.greeting(null, false).length() < UserName.greeting(null, true).length());
        assertEquals("जी मन्नू जी, बोलिए", UserName.wakeReply("मन्नू"));
        assertEquals("जी, बोलिए", UserName.wakeReply(""));
        assertTrue(UserName.aiLine("मन्नू").contains("मन्नू जी"));
        assertEquals("", UserName.aiLine(null));
        assertTrue(UserName.ownNameReply("मन्नू").startsWith("मैं मित्र अस्त्र हूँ, मन्नू जी"));
    }

    @Test public void signInErrorsAreHindiWithCode() {
        assertTrue(UserName.signInError(10).endsWith("(कोड 10)"));
        assertTrue(UserName.signInError(12501).contains("रद्द"));
        assertTrue(UserName.signInError(7).contains("इंटरनेट"));
        assertTrue(UserName.signInError(99999).contains("(कोड 99999)"));
        assertTrue(UserName.retryWithoutToken(10));
        assertFalse(UserName.retryWithoutToken(12501));
    }

    @Test public void spokenNameCommands() {
        assertEquals("मन्नू", UserName.parseSetName("मेरा नाम मन्नू है"));
        assertEquals("मन्नू", UserName.parseSetName("मुझे मन्नू कहकर बुलाओ"));
        assertEquals("मन्नू", UserName.parseSetName("मुझे मन्नू जी कहकर बुलाओ"));
        assertEquals("Mannu", UserName.parseSetName("call me Mannu"));
        assertEquals("Mannu", UserName.parseSetName("my name is Mannu"));
        assertNull(UserName.parseSetName("मेरा नाम क्या है"));
        assertNull(UserName.parseSetName("मेरा नाम क्या है?"));
        assertNull(UserName.parseSetName("पापा को कॉल करो"));
        assertNull(UserName.parseSetName("मेरा नाम लेकर पापा को मैसेज भेजो कि मैं देर से आऊँगा"));
        assertTrue(UserName.isAskName("मेरा नाम क्या है?"));
        assertTrue(UserName.isAskName("what is my name"));
        assertFalse(UserName.isAskName("पापा का नंबर क्या है"));
        assertTrue(UserName.isAskOwnName("तुम्हारा नाम क्या है"));
        assertTrue(UserName.isAskOwnName("Who are you?"));
    }

    @Test public void wakeWordStillMitraAndAcceptsMitraAstra() {
        assertEquals("", WakeWord.split("मित्र"));
        assertEquals("", WakeWord.split("मित्र अस्त्र"));
        assertEquals("टाइम बताओ", WakeWord.split("मित्र अस्त्र, टाइम बताओ"));
        assertEquals("what's the time", WakeWord.split("Hey Mitra Astra what's the time"));
        assertEquals("सोनू को कॉल करो", WakeWord.split("मित्रास्त्र सोनू को कॉल करो"));
        assertEquals("सोनू को कॉल करो", WakeWord.split("मित्र, सोनू को कॉल करो"));
        assertNull(WakeWord.split("अस्त्र शस्त्र के बारे में बताओ"));
        assertNull(WakeWord.split("मेरा मित्र आया"));
    }
}
