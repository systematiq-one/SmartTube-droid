package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * How long the sound takes from the phone to the car's speakers. The player times the picture by
 * what Android reports (AudioTrack.getTimestamp), and that ends where Android Auto picks the sound
 * up. Sending it and the car's own buffer come on top, and nothing reports them to apps.
 */
final class CarSoundDelay {
    /** Measured with Android Auto's Desktop Head Unit: 0.31 s. Every car is a bit different. */
    private static final int DEFAULT_MS = 300;
    /** Set in 1.1.0's Settings > Car screen, which is gone: a value picked there still counts */
    private static final String PREFS = "car";
    private static final String KEY = "sound_delay_ms";
    private static volatile int sDelayMs = -1;

    private CarSoundDelay() {
    }

    static int getMs(Context context) {
        if (sDelayMs < 0) {
            sDelayMs = getPrefs(context).getInt(KEY, DEFAULT_MS);
        }

        return sDelayMs;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
