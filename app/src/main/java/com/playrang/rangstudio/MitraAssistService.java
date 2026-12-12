package com.playrang.rangstudio;

import android.content.Intent;
import android.service.voice.VoiceInteractionService;

/**
 * v5.0: lets the user pick Mitra as the phone's default digital assistant (Settings › Apps › Default apps ›
 * Digital assistant). Then long-pressing Home / the power button (phone-dependent) opens Mitra's assistant sheet.
 * Holds no state and does no background listening of its own.
 */
public class MitraAssistService extends VoiceInteractionService {
    @Override
    public void onLaunchVoiceAssistFromKeyguard() {
        try {
            startActivity(new Intent(this, VoiceActivity.class).putExtra(VoiceActivity.EXTRA_ASSIST, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } catch (Exception ignored) { }
    }
}
