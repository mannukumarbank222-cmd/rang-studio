package com.playrang.rangstudio;

/**
 * Pure-Java decisions for {@link Ear}: what to do after a SpeechRecognizer error, and the Hindi message to show and
 * speak when listening really failed. v5.0: no failure path is silent any more.
 */
final class EarPolicy {
    private EarPolicy() {}

    // android.speech.SpeechRecognizer error codes (copied so this class stays Android-free and testable)
    static final int NETWORK_TIMEOUT = 1, NETWORK = 2, AUDIO = 3, SERVER = 4, CLIENT = 5, SPEECH_TIMEOUT = 6, NO_MATCH = 7,
            BUSY = 8, PERMISSIONS = 9, TOO_MANY = 10, SERVER_DISCONNECTED = 11, LANG_NOT_SUPPORTED = 12, LANG_UNAVAILABLE = 13,
            CANNOT_CHECK = 14, CANNOT_LISTEN_TO_DOWNLOAD = 15;

    // decisions
    static final int USE_PARTIAL = 1;      // deliver what we already heard as the final text
    static final int RETRY = 2;            // recreate the recognizer and start again (same kind)
    static final int RETRY_CLOUD = 3;      // the on-device recognizer refused: retry with the normal (online) one
    static final int RETRY_ON_DEVICE = 4;  // the online one has no network: retry offline on the phone
    static final int FAIL = 5;             // tell the user (see reason())
    static final int IGNORE = 6;           // stale error after we already finished

    // fail reasons
    static final int R_SILENCE = 1, R_NETWORK = 2, R_MIC_BUSY = 3, R_PERMISSION = 4, R_NO_RECOGNIZER = 5, R_OTHER = 6;

    /**
     * @param hasPartial  something was already heard (live text)
     * @param onDevice    the failing recognizer was the on-device one
     * @param canOnDevice an on-device recognizer is available to fall back to
     * @param retries     retries already used in this listening turn
     */
    static int decide(int error, boolean active, boolean hasPartial, boolean onDevice, boolean canOnDevice, int retries) {
        if (!active) return IGNORE;
        switch (error) {
            case NO_MATCH: case SPEECH_TIMEOUT:
                return hasPartial ? USE_PARTIAL : FAIL;
            case LANG_NOT_SUPPORTED: case LANG_UNAVAILABLE: case CANNOT_CHECK: case CANNOT_LISTEN_TO_DOWNLOAD:
                if (hasPartial) return USE_PARTIAL;
                return onDevice ? RETRY_CLOUD : (retries < 1 ? RETRY : FAIL);
            case NETWORK: case NETWORK_TIMEOUT: case SERVER: case SERVER_DISCONNECTED: case TOO_MANY:
                if (hasPartial) return USE_PARTIAL;
                if (!onDevice && canOnDevice && retries < 2) return RETRY_ON_DEVICE;
                return FAIL;
            case BUSY: case AUDIO:
                if (hasPartial) return USE_PARTIAL;
                return retries < 2 ? RETRY : FAIL;
            case CLIENT:
                // often a late echo of our own cancel()/stop(): keep what we heard
                if (hasPartial) return USE_PARTIAL;
                if (onDevice) return RETRY_CLOUD;
                return retries < 1 ? RETRY : FAIL;
            case PERMISSIONS:
                return FAIL;
            default:
                if (hasPartial) return USE_PARTIAL;
                if (onDevice) return RETRY_CLOUD;
                return retries < 1 ? RETRY : FAIL;
        }
    }

    static int reason(int error) {
        switch (error) {
            case NO_MATCH: case SPEECH_TIMEOUT: return R_SILENCE;
            case NETWORK: case NETWORK_TIMEOUT: case SERVER: case SERVER_DISCONNECTED: case TOO_MANY: return R_NETWORK;
            case AUDIO: case BUSY: return R_MIC_BUSY;
            case PERMISSIONS: return R_PERMISSION;
            default: return R_OTHER;
        }
    }

    /** Short Hindi line that is both shown and spoken. */
    static String message(int reason) {
        switch (reason) {
            case R_SILENCE: return "मुझे कुछ सुनाई नहीं दिया। फ़ोन थोड़ा पास रखकर फिर से बोलिए।";
            case R_NETWORK: return "इंटरनेट धीमा या बंद है, इसलिए आवाज़ नहीं पहचान पाया। इंटरनेट जाँचकर फिर बोलिए, या लिखकर पूछिए।";
            case R_MIC_BUSY: return "माइक अभी कोई और ऐप इस्तेमाल कर रहा है। उसे बंद करके फिर से बोलिए।";
            case R_PERMISSION: return "माइक की अनुमति नहीं है। सेटिंग्स में मित्र अस्त्र को माइक की अनुमति दीजिए, तब बोलकर पूछ पाएँगे।";
            case R_NO_RECOGNIZER: return "इस फ़ोन में आवाज़ पहचानने वाली सेवा नहीं मिली। Play Store से Google ऐप या ‘Speech Services by Google’ अपडेट कीजिए, तब तक लिखकर पूछिए।";
            default: return "आवाज़ पहचानने में दिक्कत आई। एक बार फिर से बोलिए।";
        }
    }

    /** Whether a final text is worth sending (not just noise like "." or "हम्म"). */
    static boolean meaningful(String t) {
        if (t == null) return false;
        String s = t.replaceAll("[\\p{Punct}।\\s]", "");
        return s.length() >= 2;
    }
}
