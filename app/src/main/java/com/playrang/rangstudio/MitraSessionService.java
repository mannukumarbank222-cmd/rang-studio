package com.playrang.rangstudio;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;

/** v5.0: the assist gesture (long-press Home / power) → Mitra's bottom-sheet assistant ({@link VoiceActivity}). */
public class MitraSessionService extends VoiceInteractionSessionService {
    @Override
    public VoiceInteractionSession onNewSession(Bundle args) { return new Session(this); }

    static final class Session extends VoiceInteractionSession {
        Session(Context c) { super(c); }

        @Override
        public void onShow(Bundle args, int showFlags) {
            super.onShow(args, showFlags);
            Intent i = new Intent(getContext(), VoiceActivity.class).putExtra(VoiceActivity.EXTRA_ASSIST, true);
            try {
                if (Build.VERSION.SDK_INT >= 29) startAssistantActivity(i);
                else getContext().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (Exception e) {
                try { getContext().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
            }
            // our UI is the activity: close the (empty) session window so it never blocks touches
            new Handler(Looper.getMainLooper()).postDelayed(this::hide, 400);
        }
    }
}
