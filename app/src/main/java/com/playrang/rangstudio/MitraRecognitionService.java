package com.playrang.rangstudio;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * v5.0: Android requires a digital-assistant app to name a speech recognition service. When Mitra is the default
 * assistant, Android also routes other apps' voice typing here, so this simply passes every request on to the phone's
 * real recognizer (Google's when installed). Mitra adds nothing and keeps nothing. The base class checks that the
 * calling app holds the microphone permission before anything starts.
 */
public class MitraRecognitionService extends RecognitionService {
    private SpeechRecognizer d;

    @Override
    protected void onStartListening(Intent intent, final Callback cb) {
        ComponentName cn = Ear.cloudComponent(this);
        try {
            if (d != null) { try { d.destroy(); } catch (Exception ignored) { } }
            d = cn != null ? SpeechRecognizer.createSpeechRecognizer(this, cn) : null;
            if (d == null) { cb.error(SpeechRecognizer.ERROR_CLIENT); return; }
            d.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { try { cb.readyForSpeech(p); } catch (RemoteException ignored) { } }
                public void onBeginningOfSpeech() { try { cb.beginningOfSpeech(); } catch (RemoteException ignored) { } }
                public void onRmsChanged(float v) { try { cb.rmsChanged(v); } catch (RemoteException ignored) { } }
                public void onBufferReceived(byte[] b) { try { cb.bufferReceived(b); } catch (RemoteException ignored) { } }
                public void onEndOfSpeech() { try { cb.endOfSpeech(); } catch (RemoteException ignored) { } }
                public void onError(int e) { try { cb.error(e); } catch (RemoteException ignored) { } }
                public void onResults(Bundle r) { try { cb.results(r); } catch (RemoteException ignored) { } }
                public void onPartialResults(Bundle r) { try { cb.partialResults(r); } catch (RemoteException ignored) { } }
                public void onEvent(int t, Bundle p) { }
            });
            d.startListening(intent);
        } catch (Exception e) {
            try { cb.error(SpeechRecognizer.ERROR_CLIENT); } catch (RemoteException ignored) { }
        }
    }

    @Override protected void onCancel(Callback cb) { try { if (d != null) d.cancel(); } catch (Exception ignored) { } }

    @Override protected void onStopListening(Callback cb) { try { if (d != null) d.stopListening(); } catch (Exception ignored) { } }

    @Override
    public void onDestroy() {
        if (d != null) { try { d.destroy(); } catch (Exception ignored) { } d = null; }
        super.onDestroy();
    }
}
