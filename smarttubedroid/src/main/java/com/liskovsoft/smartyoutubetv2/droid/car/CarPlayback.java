package com.liskovsoft.smartyoutubetv2.droid.car;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.proxy.ProxyManager;
import com.liskovsoft.smartyoutubetv2.droid.R;
import com.liskovsoft.smartyoutubetv2.droid.ui.playback.PlaybackActivity;
import com.liskovsoft.smartyoutubetv2.droid.ui.playback.ScreenOffPlaybackService;

/**
 * Decides who plays what is picked in the car. A video already running on the phone (on screen or
 * with 'Listen') keeps its player, which the phone's own rules govern: BACK closes it and so on.
 * Otherwise it's the {@link CarPlayer}, which has no screen, so that starting the sound from the
 * car opens nothing on the phone. It moves to the video screen, playing on, once that is opened.
 */
public final class CarPlayback implements SharedMediaSession.IdleHandler {
    private static final String TAG = CarPlayback.class.getSimpleName();
    private static final long IDLE_ACTIONS = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH;
    @SuppressLint("StaticFieldLeak") // application context
    private static CarPlayback sInstance;
    private final Context mContext;
    private final CarLibrary mLibrary;
    @Nullable private CarPlayer mCarPlayer;
    private int mSearchId;

    private CarPlayback(Context context) {
        mContext = context.getApplicationContext();
        mLibrary = new CarLibrary(mContext);

        initApp();
    }

    static CarPlayback instance(Context context) {
        if (sInstance == null) {
            sInstance = new CarPlayback(context);
        }

        return sInstance;
    }

    /**
     * The splash screen does this, but a car starts the app without it. See SplashPresenter.runOnceTasks()
     */
    private void initApp() {
        RxHelper.setupGlobalErrorHandler();
        GlobalPreferences.instance(mContext);

        if (GeneralData.instance(mContext).isProxyEnabled()) {
            new ProxyManager(mContext).configureSystemProxy();
        }

        VideoStateService.instance(mContext);
    }

    /**
     * Protected with a password that wasn't entered on the phone yet
     */
    static boolean isLocked(Context context) {
        boolean isAppLocked = GeneralData.instance(context).getMasterPassword() != null
                && ViewManager.instance(context).getTopView() == null;

        return isAppLocked || !AccountsData.instance(context).isPasswordAccepted();
    }

    CarLibrary getLibrary() {
        return mLibrary;
    }

    // ------------------------------------------------------------- the car

    MediaSessionCompat onCarConnected() {
        MediaSessionCompat session = SharedMediaSession.attachCar(mContext, this);
        session.setActive(true);

        if (mCarPlayer != null) {
            mCarPlayer.setReleaseOnPause(false);
        }

        notifyVideoScreen(mContext);

        return session;
    }

    void onCarDisconnected() {
        mSearchId++;

        if (mCarPlayer != null) {
            // The car pauses what it plays before it goes. If not, it's just not looking at the app now
            if (mCarPlayer.getPlayWhenReady()) {
                mCarPlayer.setReleaseOnPause(true);
            } else {
                releaseCarPlayer();
            }
        }

        SharedMediaSession.detachCar();
        notifyVideoScreen(mContext);
    }

    static void onCarServiceOff() {
        if (SharedMediaSession.isCarAttached() && sInstance != null) {
            sInstance.onCarDisconnected();
        }
    }

    // ------------------------------------------------------------- playing

    void playFromMediaId(String mediaId) {
        mSearchId++;
        Video video = mLibrary.getVideo(mediaId);

        if (video != null) {
            play(video);
        } else {
            showError(R.string.car_playback_error);
        }
    }

    /**
     * 'Play ... on SanTube'. Nothing in particular means going on with the last video.
     */
    void playFromSearch(String query) {
        int searchId = ++mSearchId;

        if (TextUtils.isEmpty(query)) {
            resume();
            return;
        }

        if (isLocked(mContext)) {
            showError(R.string.car_locked);
            return;
        }

        showLoading();

        mLibrary.findVideo(query, video -> {
            if (searchId != mSearchId) {
                return; // something else was picked meanwhile
            }

            if (video != null) {
                play(video);
            } else {
                showError(R.string.car_nothing_found);
            }
        });
    }

    private void resume() {
        if (SharedMediaSession.hasPlayer()) {
            PlaybackView player = getPresenter().getPlayer();

            if (player != null) {
                player.setPlayWhenReady(true);
            }

            return;
        }

        Video video = getPresenter().getVideo();

        if (video == null) {
            VideoStateService.State state = VideoStateService.instance(mContext).getLastState();

            if (state != null && state.video != null && state.video.videoId != null) {
                video = Video.from(state.video.videoId);
                video.playlistId = state.video.playlistId;
                video.title = state.video.getTitleFull();
                video.author = state.video.getAuthor();
                video.pendingPosMs = state.positionMs;
            }
        }

        if (video != null) {
            play(video);
        } else {
            showError(R.string.car_nothing_found);
        }
    }

    private void play(Video video) {
        if (isLocked(mContext)) {
            showError(R.string.car_locked);
            return;
        }

        PlaybackView player = getPresenter().getPlayer();

        if (player instanceof PlaybackActivity && player.isEngineInitialized()) {
            ((PlaybackActivity) player).onStartedFromCar();
            getPresenter().onNewVideo(video);
            return;
        }

        if (mCarPlayer == null) {
            mCarPlayer = new CarPlayer(mContext, this::releaseCarPlayer);
        }

        mCarPlayer.open(video);
    }

    private void releaseCarPlayer() {
        if (mCarPlayer != null) {
            CarPlayer player = mCarPlayer;
            mCarPlayer = null;
            player.release();
            ScreenOffPlaybackService.stop(mContext);
        }
    }

    /**
     * The video screen takes the player over, so it just goes on, now with the picture.
     * @return the running player, if any
     */
    @Nullable
    public static RunningPlayer takeOver() {
        CarPlayer player = sInstance != null ? sInstance.mCarPlayer : null;

        if (player == null) {
            return null;
        }

        Log.d(TAG, "Moving to the video screen");

        sInstance.mCarPlayer = null;

        return player.detach();
    }

    /**
     * The other way round: the screen goes away, the sound goes on.
     */
    public static void carryOn(Context context, RunningPlayer player) {
        Log.d(TAG, "Going on with the sound alone");

        CarPlayback playback = instance(context);
        playback.releaseCarPlayer();
        playback.mCarPlayer = new CarPlayer(playback.mContext, playback::releaseCarPlayer, player);
    }

    /** Something started from the car plays, with no screen on the phone */
    public static boolean isPlaying() {
        return sInstance != null && sInstance.mCarPlayer != null && sInstance.mCarPlayer.getPlayWhenReady();
    }

    public static boolean isCarConnected() {
        return SharedMediaSession.isCarAttached() || CarConnection.isConnected();
    }

    /**
     * Makes {@link #isCarConnected()} know of a car that shows another app
     */
    public static void watchCarConnection(Context context) {
        Context appContext = context.getApplicationContext();
        CarConnection.start(appContext, () -> {
            if (!isCarConnected() && sInstance != null) {
                sInstance.releaseCarPlayer(); // the sound was for the car
            }

            notifyVideoScreen(appContext);
        });
    }

    private static void notifyVideoScreen(Context context) {
        PlaybackView player = PlaybackPresenter.instance(context).getPlayer();

        if (player instanceof PlaybackActivity) {
            ((PlaybackActivity) player).onCarConnectionChanged();
        }
    }

    // ------------------------------------------------- session with no player

    @Override
    public void onSessionIdle(MediaSessionCompat session) {
        session.setCallback(new IdleCallback());

        VideoStateService.State state = isLocked(mContext) ? null : VideoStateService.instance(mContext).getLastState();

        // The last video, ready to go on. Never starts by itself
        if (state != null && state.video != null && state.video.getTitleFull() != null) {
            session.setMetadata(PlayerSession.createMetadata(mContext, state.video, state.durationMs));
            setIdleState(session, PlaybackStateCompat.STATE_PAUSED, state.positionMs, 0);
        } else {
            setIdleState(session, PlaybackStateCompat.STATE_NONE, 0, 0);
        }
    }

    private void showLoading() {
        if (!SharedMediaSession.hasPlayer() && SharedMediaSession.get() != null) {
            setIdleState(SharedMediaSession.get(), PlaybackStateCompat.STATE_BUFFERING, 0, 0);
        }
    }

    private void showError(int messageResId) {
        // Something playing just goes on
        if (!SharedMediaSession.hasPlayer() && SharedMediaSession.get() != null) {
            setIdleState(SharedMediaSession.get(), PlaybackStateCompat.STATE_ERROR, 0, messageResId);
        }
    }

    private void setIdleState(MediaSessionCompat session, int state, long positionMs, int errorResId) {
        PlaybackStateCompat.Builder builder = new PlaybackStateCompat.Builder()
                .setActions(IDLE_ACTIONS)
                .setState(state, Math.max(positionMs, 0), 0, SystemClock.elapsedRealtime());

        if (errorResId != 0) {
            builder.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, mContext.getString(errorResId));
        }

        session.setPlaybackState(builder.build());
    }

    private PlaybackPresenter getPresenter() {
        return PlaybackPresenter.instance(mContext);
    }

    private final class IdleCallback extends MediaSessionCompat.Callback {
        @Override
        public void onPlay() {
            mSearchId++;
            resume();
        }

        @Override
        public void onPlayFromMediaId(String mediaId, Bundle extras) {
            playFromMediaId(mediaId);
        }

        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            playFromSearch(query);
        }
    }
}
