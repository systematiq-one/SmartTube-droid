package com.liskovsoft.smartyoutubetv2.droid.car;

import android.annotation.SuppressLint;
import android.content.AsyncQueryHandler;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;

import androidx.core.content.ContextCompat;

/**
 * Whether the phone is connected to a car, also when the car shows another app than SanTube. What
 * androidx.car.app's CarConnection does, without the rest of that library.
 */
final class CarConnection extends AsyncQueryHandler {
    private static final String ACTION_UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED";
    private static final Uri STATE_URI = Uri.parse("content://androidx.car.app.connection");
    private static final String STATE_COLUMN = "CarConnectionState";
    private static final int STATE_NOT_CONNECTED = 0;
    private static boolean sIsStarted;
    private static volatile boolean sIsConnected; // also read by the player's thread
    private final Runnable mOnChange;

    @SuppressLint("HandlerLeak") // lives as long as the app
    private CarConnection(Context context, Runnable onChange) {
        super(context.getContentResolver());

        mOnChange = onChange;
    }

    /**
     * @param onChange run on the main thread
     */
    static void start(Context context, Runnable onChange) {
        if (sIsStarted) {
            return;
        }

        sIsStarted = true;

        CarConnection connection = new CarConnection(context.getApplicationContext(), onChange);

        // Exported: sent by Android Auto. It only says to look again
        ContextCompat.registerReceiver(context.getApplicationContext(), new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                connection.update();
            }
        }, new IntentFilter(ACTION_UPDATED), ContextCompat.RECEIVER_EXPORTED);

        connection.update();
    }

    static boolean isConnected() {
        return sIsConnected;
    }

    private void update() {
        startQuery(0, null, STATE_URI, new String[]{STATE_COLUMN}, null, null, null);
    }

    @Override
    protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
        boolean isConnected = false;

        if (cursor != null) { // null: no Android Auto on this phone
            int column = cursor.getColumnIndex(STATE_COLUMN);
            isConnected = column >= 0 && cursor.moveToNext() && cursor.getInt(column) != STATE_NOT_CONNECTED;
            cursor.close();
        }

        if (isConnected != sIsConnected) {
            sIsConnected = isConnected;
            mOnChange.run();
        }
    }
}
