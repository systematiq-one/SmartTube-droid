package com.liskovsoft.smartyoutubetv2.droid.car;

import android.annotation.SuppressLint;
import android.content.Context;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;

import androidx.annotation.Nullable;

/**
 * The app's only media session. Android Auto is given one session when it connects and keeps it,
 * while the players come and go (the video screen's, the car's), so the session outlives them as
 * long as a car is connected. With no car it lives exactly as long as the player does.
 */
public final class SharedMediaSession {
    /** The session is left without a player, but a car still shows it */
    interface IdleHandler {
        void onSessionIdle(MediaSessionCompat session);
    }

    @SuppressLint("StaticFieldLeak") // application context
    private static MediaSessionCompat sSession;
    @Nullable private static Object sPlayer;
    @Nullable private static volatile IdleHandler sIdleHandler; // also read by the player's thread

    private SharedMediaSession() {
    }

    /**
     * @param player whoever feeds the session now; a later player takes it over
     */
    static MediaSessionCompat attachPlayer(Context context, Object player) {
        sPlayer = player;

        return obtain(context);
    }

    static void detachPlayer(Object player) {
        if (sPlayer != player) {
            return; // taken over already
        }

        sPlayer = null;

        if (sIdleHandler != null) {
            sIdleHandler.onSessionIdle(sSession);
        } else {
            release();
        }
    }

    static MediaSessionCompat attachCar(Context context, IdleHandler idleHandler) {
        sIdleHandler = idleHandler;
        MediaSessionCompat session = obtain(context);

        if (sPlayer == null) {
            idleHandler.onSessionIdle(session);
        }

        return session;
    }

    static void detachCar() {
        sIdleHandler = null;

        if (sPlayer == null) {
            release();
        }
    }

    static boolean isCarAttached() {
        return sIdleHandler != null;
    }

    static boolean hasPlayer() {
        return sPlayer != null;
    }

    @Nullable
    static MediaSessionCompat get() {
        return sSession;
    }

    private static MediaSessionCompat obtain(Context context) {
        if (sSession == null) {
            sSession = new Session(context.getApplicationContext(), context.getPackageName());
        }

        return sSession;
    }

    /**
     * The player has nothing loaded for a moment on the way to the next video. Told 'nothing is
     * playing', the car leaves its now playing screen for the lists, so it's told 'loading'.
     */
    private static final class Session extends MediaSessionCompat {
        Session(Context context, String tag) {
            super(context, tag);
        }

        @Override
        public void setPlaybackState(PlaybackStateCompat state) {
            if (state != null && state.getState() == PlaybackStateCompat.STATE_NONE && sPlayer != null && isCarAttached()) {
                state = new PlaybackStateCompat.Builder(state)
                        .setState(PlaybackStateCompat.STATE_BUFFERING, state.getPosition(), 0)
                        .build();
            }

            super.setPlaybackState(state);
        }

        /** The same goes for a video with no title yet */
        @Override
        public void setMetadata(MediaMetadataCompat metadata) {
            boolean isEmpty = metadata == null || TextUtils.isEmpty(metadata.getString(MediaMetadataCompat.METADATA_KEY_TITLE));

            if (isEmpty && sPlayer != null && isCarAttached()) {
                return;
            }

            super.setMetadata(metadata);
        }
    }

    private static void release() {
        if (sSession != null) {
            sSession.setActive(false);
            sSession.release();
            sSession = null;
        }
    }
}
