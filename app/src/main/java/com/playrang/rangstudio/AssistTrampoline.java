package com.playrang.rangstudio;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * v5.0: exported entry for the system "assist" / "voice command" intents (e.g. when Mitra is picked as the assist app,
 * or a headset button). It only opens Mitra's assistant sheet; it never takes a command from the calling app.
 */
public class AssistTrampoline extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent(this, VoiceActivity.class).putExtra(VoiceActivity.EXTRA_ASSIST, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } catch (Exception ignored) { }
        finish();
        overridePendingTransition(0, 0);
    }
}
