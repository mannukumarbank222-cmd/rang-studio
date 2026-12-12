package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EarPolicyTest {
    @Test public void heardSomethingIsNeverLost() {
        for (int e : new int[]{EarPolicy.NO_MATCH, EarPolicy.SPEECH_TIMEOUT, EarPolicy.CLIENT, EarPolicy.NETWORK, EarPolicy.BUSY, EarPolicy.AUDIO, 99})
            assertEquals("error " + e, EarPolicy.USE_PARTIAL, EarPolicy.decide(e, true, true, false, true, 0));
    }

    @Test public void silenceIsReported() {
        assertEquals(EarPolicy.FAIL, EarPolicy.decide(EarPolicy.NO_MATCH, true, false, false, false, 0));
        assertEquals(EarPolicy.R_SILENCE, EarPolicy.reason(EarPolicy.NO_MATCH));
        assertTrue(EarPolicy.message(EarPolicy.R_SILENCE).contains("सुनाई नहीं"));
    }

    @Test public void retriesThenGivesUp() {
        assertEquals(EarPolicy.RETRY, EarPolicy.decide(EarPolicy.BUSY, true, false, false, false, 0));
        assertEquals(EarPolicy.RETRY, EarPolicy.decide(EarPolicy.BUSY, true, false, false, false, 1));
        assertEquals(EarPolicy.FAIL, EarPolicy.decide(EarPolicy.BUSY, true, false, false, false, 2));
        assertEquals(EarPolicy.RETRY, EarPolicy.decide(EarPolicy.CLIENT, true, false, false, false, 0));
        assertEquals(EarPolicy.FAIL, EarPolicy.decide(EarPolicy.CLIENT, true, false, false, false, 1));
    }

    @Test public void onDeviceAndNetworkFallbacks() {
        assertEquals(EarPolicy.RETRY_CLOUD, EarPolicy.decide(EarPolicy.LANG_UNAVAILABLE, true, false, true, true, 0));
        assertEquals(EarPolicy.RETRY_CLOUD, EarPolicy.decide(EarPolicy.CLIENT, true, false, true, true, 0));
        assertEquals(EarPolicy.RETRY_ON_DEVICE, EarPolicy.decide(EarPolicy.NETWORK, true, false, false, true, 0));
        assertEquals(EarPolicy.FAIL, EarPolicy.decide(EarPolicy.NETWORK, true, false, false, false, 0));
        assertEquals(EarPolicy.R_NETWORK, EarPolicy.reason(EarPolicy.NETWORK));
    }

    @Test public void staleErrorsIgnored() {
        assertEquals(EarPolicy.IGNORE, EarPolicy.decide(EarPolicy.CLIENT, false, false, false, false, 0));
    }

    @Test public void everyReasonHasHindiMessage() {
        for (int r = 1; r <= 6; r++) assertFalse(EarPolicy.message(r).isEmpty());
        assertFalse(EarPolicy.meaningful("."));
        assertFalse(EarPolicy.meaningful("  "));
        assertTrue(EarPolicy.meaningful("टॉर्च"));
    }
}
