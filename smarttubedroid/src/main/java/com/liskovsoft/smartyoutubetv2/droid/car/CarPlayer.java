package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultControlDispatcher;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.droid.R;
import com.liskovsoft.smartyoutubetv2.droid.ui.playback.ScreenOffPlaybackService;

import java.io.InputStream;
import java.util.List;

/**
 * Plays the sound of a video started from the car. The same player as the video screen's as far as
 * common is concerned (history, SponsorBlock, next video, error fixing...), without the screen: the
 * picture isn't even downloaded.
 */
final class CarPlayer implements PlaybackView {
    private static final String TAG = CarPlayer.class.getSimpleName();
    private final Context mContext;
    private final Runnable mOnFinish;
    private final PlaybackPresenter mPresenter;
    private final ExoPlayerInitializer mInitializer;
    private final ExoPlayerController mController;
    private SimpleExoPlayer mPlayer;
    private DefaultTrackSelector mTrackSelector;
    private PlayerSession mSession;
    private Video mVideo;
    private MediaItemFormatInfo mFormatInfo;
    private boolean mIsReleaseOnPause;
    private boolean mIsReleased;
    private boolean mIsErrorShown;
    private final Runnable mFinish = this::finishNow;
    /** The car (or the headphones) went away: the sound must not go on from the phone's speaker */
    private final BroadcastReceiver mNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            setPlayWhenReady(false);
        }
    };
    private final Player.EventListener mStateListener = new Player.EventListener() {
        @Override
        public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
            if (playWhenReady && playbackState == Player.STATE_READY) {
                showError(false);
            }

            syncPlaybackService();

            if (!playWhenReady && mIsReleaseOnPause) {
                finishReally();
            }
        }
    };

    CarPlayer(Context context, Runnable onFinish) {
        mContext = context.getApplicationContext();
        mOnFinish = onFinish;
        mPresenter = PlaybackPresenter.instance(mContext);
        mInitializer = new ExoPlayerInitializer(mContext);
        mController = new ExoPlayerController(mContext, mPresenter);
    }

    /**
     * Goes on with the sound of a video whose screen is gone
     */
    CarPlayer(Context context, Runnable onFinish, RunningPlayer running) {
        mContext = context.getApplicationContext();
        mOnFinish = onFinish;
        mPresenter = PlaybackPresenter.instance(mContext);
        mInitializer = running.initializer;
        mController = running.controller;
        mController.setPlayerView(null);
        mPlayer = running.player;
        mSession = running.session;
        mVideo = running.video;
        mFormatInfo = running.formatInfo;
        mTrackSelector = running.trackSelector;

        mPresenter.setView(this);
        mSession.setView(this);
        initEngine();
    }

    void open(Video video) {
        Utils.removeCallbacks(mFinish);
        mPresenter.setView(this);

        if (isEngineInitialized()) {
            mPresenter.onNewVideo(video);
            return;
        }

        mPresenter.onViewInitialized(); // init all controllers
        mPresenter.onNewVideo(video); // waits for the engine
        setVideo(video); // the car shows its title right away
        createEngine();
        mPresenter.onEngineInitialized(); // start playback
    }

    /** No car to show the paused player */
    void setReleaseOnPause(boolean release) {
        mIsReleaseOnPause = release;
    }

    void release() {
        mIsReleased = true;
        Utils.removeCallbacks(mFinish);
        releaseEngine();
    }

    /**
     * NOTE: the order is copied from PlaybackActivity. Don't reshuffle.
     */
    private void createEngine() {
        DefaultTrackSelector trackSelector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());
        mController.setTrackSelector(trackSelector);

        DefaultRenderersFactory renderersFactory = new CarRenderersFactory(mContext);
        mPlayer = mInitializer.createPlayer(mContext, renderersFactory, trackSelector);

        mController.setPlayer(mPlayer);
        mController.selectFormat(FormatItem.SUBTITLE_NONE);

        mTrackSelector = trackSelector;
        mSession = new PlayerSession(mContext, mPlayer, this);

        initEngine();
    }

    private void initEngine() {
        // Sound only
        setVideoDisabled(mPlayer, mTrackSelector, true);

        // Navigation voice, calls and other players have to get through, whatever the phone's setting
        mPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.CONTENT_TYPE_MOVIE)
                .build(), true);

        mPlayer.addListener(mStateListener);
        mContext.registerReceiver(mNoisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));

        mSession.setControlDispatcher(new DefaultControlDispatcher() {
            @Override
            public boolean dispatchStop(Player player, boolean reset) {
                // A stopped engine couldn't be started again with 'play'
                return dispatchSetPlayWhenReady(player, false);
            }
        });

        // Right now, while the car's command still allows starting it: later it's a background start
        startPlaybackService(true);
    }

    static void setVideoDisabled(SimpleExoPlayer player, DefaultTrackSelector trackSelector, boolean disabled) {
        DefaultTrackSelector.ParametersBuilder parameters = trackSelector.buildUponParameters();
        for (int i = 0; i < player.getRendererCount(); i++) {
            if (player.getRendererType(i) == C.TRACK_TYPE_VIDEO) {
                parameters.setRendererDisabled(i, disabled);
            }
        }
        trackSelector.setParameters(parameters);
    }

    /**
     * Gives the player away, playing as it is. This one is done then.
     */
    @Nullable
    RunningPlayer detach() {
        if (mPlayer == null) {
            return null;
        }

        mIsReleased = true;
        Utils.removeCallbacks(mFinish);
        showError(false);
        mContext.unregisterReceiver(mNoisyReceiver);
        mPlayer.removeListener(mStateListener);
        mSession.setControlDispatcher(new DefaultControlDispatcher());

        RunningPlayer result = new RunningPlayer(mPlayer, mInitializer, mController, mSession, mVideo, mFormatInfo, mTrackSelector);
        mPlayer = null;
        mSession = null;

        return result;
    }

    private void releaseEngine() {
        if (mPlayer == null) {
            return;
        }

        if (mPresenter.getPlayer() == this) {
            mPresenter.onEngineReleased(); // saves the position
        }

        mContext.unregisterReceiver(mNoisyReceiver);
        mSession.release();
        mSession = null;
        mPlayer.removeListener(mStateListener);
        mInitializer.release();
        mController.release();
        mPlayer = null;
    }

    private void syncPlaybackService() {
        if (mPlayer == null) {
            return;
        }

        int state = mPlayer.getPlaybackState();
        startPlaybackService(mPlayer.getPlayWhenReady() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING));
    }

    /**
     * Keeps the app running with the phone's screen off, same as 'Listen'
     */
    private void startPlaybackService(boolean isPlaying) {
        String title = mVideo != null ? mVideo.getTitleFull() : null;
        String author = mVideo != null ? mVideo.getAuthor() : null;

        if (isPlaying && mSession != null) {
            ScreenOffPlaybackService.start(mContext, mSession.getToken(), title, author, true);
        } else {
            ScreenOffPlaybackService.update(title, author, false);
        }
    }

    private void showError(boolean show) {
        if (mSession != null && mIsErrorShown != show) {
            mIsErrorShown = show;
            mSession.setError(show ? mContext.getString(R.string.car_playback_error) : null);
        }
    }

    private void finishNow() {
        if (!mIsReleased) {
            mOnFinish.run();
        }
    }

    // -------------------------------------------------------- PlayerManager

    @Override
    public void setVideo(Video item) {
        if (mVideo != item) {
            mFormatInfo = null;
        }
        mVideo = item;
        mController.setVideo(item);
        showError(false);
    }

    @Override
    public Video getVideo() {
        return mVideo;
    }

    @Override
    public void finish() {
        finishReally();
    }

    @Override
    public void finishReally() {
        // Not from inside the player's own event
        Utils.post(mFinish);
    }

    @Override
    public void resetPlayerState() {
        mController.resetPlayerState();
    }

    @Override
    public boolean isEmbed() {
        return false;
    }

    @Override
    public boolean isEmbedMuted() {
        return false;
    }

    /**
     * Common shows only errors this way (the video's title is set with the video)
     */
    @Override
    public void setTitle(String title) {
        Log.e(TAG, "Player message: %s", title);
        showError(true);
    }

    // --------------------------------------------------------- PlayerEngine

    @Override
    public void openSabr(MediaItemFormatInfo formatInfo) {
        mFormatInfo = formatInfo;
        if (mPlayer != null) {
            mController.openSabr(formatInfo);
        }
    }

    @Override
    public boolean refreshSabr(MediaItemFormatInfo formatInfo) {
        boolean refreshed = mPlayer != null && mController.refreshSabr(formatInfo);

        if (refreshed) {
            // Handed to the phone's player with the engine (see RunningPlayer)
            mFormatInfo = formatInfo;
        }

        return refreshed;
    }

    @Override
    public void openDash(MediaItemFormatInfo formatInfo) {
        mFormatInfo = formatInfo;
        if (mPlayer != null) {
            mController.openDash(formatInfo);
        }
    }

    @Override
    public void openDash(InputStream dashManifest) {
        if (mPlayer != null) {
            mController.openDash(dashManifest);
        }
    }

    @Override
    public void openDashUrl(String dashManifestUrl) {
        if (mPlayer != null) {
            mController.openDashUrl(dashManifestUrl);
        }
    }

    @Override
    public void openHlsUrl(String hlsPlaylistUrl) {
        if (mPlayer != null) {
            mController.openHlsUrl(hlsPlaylistUrl);
        }
    }

    @Override
    public void openUrlList(List<String> urlList) {
        if (mPlayer != null) {
            mController.openUrlList(urlList);
        }
    }

    @Override
    public void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl) {
        // The second source only adds better pictures
        openDash(formatInfo);
    }

    @Override
    public void openMerged(InputStream dashManifest, String hlsPlaylistUrl) {
        openDash(dashManifest);
    }

    @Override
    public int getProtocol() {
        return mController.getProtocol();
    }

    @Override
    public long getPositionMs() {
        return mController.getPositionMs();
    }

    @Override
    public void setPositionMs(long positionMs) {
        mController.setPositionMs(positionMs);
    }

    @Override
    public long getDurationMs() {
        return mController.getDurationMs();
    }

    @Override
    public long getBufferedPositionMs() {
        return mController.getBufferedPositionMs();
    }

    @Override
    public void setPlayWhenReady(boolean play) {
        mController.setPlayWhenReady(play);
    }

    @Override
    public boolean getPlayWhenReady() {
        return mController.getPlayWhenReady();
    }

    @Override
    public boolean isPlaying() {
        return mPlayer != null && mController.isPlaying();
    }

    @Override
    public boolean isLoading() {
        return mPlayer != null && mController.isLoading();
    }

    @Override
    public List<FormatItem> getVideoFormats() {
        return mController.getVideoFormats();
    }

    @Override
    public List<FormatItem> getAudioFormats() {
        return mController.getAudioFormats();
    }

    @Override
    public List<FormatItem> getSubtitleFormats() {
        return mController.getSubtitleFormats();
    }

    @Override
    public void setFormat(FormatItem option) {
        if (option != null && option.getType() == FormatItem.TYPE_AUDIO) {
            mController.selectFormat(option);
        }
    }

    @Override
    public FormatItem getVideoFormat() {
        return mController.getVideoFormat();
    }

    @Override
    public FormatItem getAudioFormat() {
        return mController.getAudioFormat();
    }

    @Override
    public FormatItem getSubtitleFormat() {
        return FormatItem.SUBTITLE_NONE;
    }

    @Override
    public boolean isEngineInitialized() {
        return mPlayer != null;
    }

    @Override
    public void restartEngine() {
        if (mIsReleased) {
            return;
        }

        releaseEngine();
        createEngine();
        mPresenter.setView(this);
        mPresenter.onEngineInitialized();
    }

    @Override
    public void reloadPlayback() {
        if (mPlayer != null) {
            mPresenter.onEngineReleased();
            mPresenter.onEngineInitialized();
        }
    }

    @Override
    public void blockEngine(boolean block) {
        // NOP
    }

    @Override
    public boolean isEngineBlocked() {
        return false;
    }

    /**
     * Keeps dialogs (SponsorBlock...) from popping up on the phone
     */
    @Override
    public boolean isInPIPMode() {
        return true;
    }

    @Override
    public boolean containsMedia() {
        return mController.containsMedia();
    }

    @Override
    public Throwable getUnthrownError() {
        return mController.getUnthrownError();
    }

    @Override
    public void setSpeed(float speed) {
        mController.setSpeed(speed);
    }

    @Override
    public float getSpeed() {
        return mPlayer != null ? mController.getSpeed() : 1;
    }

    @Override
    public void setPitch(float pitch) {
        mController.setPitch(pitch);
    }

    @Override
    public float getPitch() {
        return mPlayer != null ? mController.getPitch() : 1;
    }

    @Override
    public void setVolume(float volume) {
        mController.setVolume(volume);
    }

    @Override
    public float getVolume() {
        return mController.getVolume();
    }

    // ------------------------------- the picture and the controls: there are none

    @Override
    public void setResizeMode(int mode) {
        // NOP
    }

    @Override
    public int getResizeMode() {
        return 0;
    }

    @Override
    public void setZoomPercents(int percents) {
        // NOP
    }

    @Override
    public void setAspectRatio(float ratio) {
        // NOP
    }

    @Override
    public void setRotationAngle(int angle) {
        // NOP
    }

    @Override
    public void setVideoFlipEnabled(boolean enabled) {
        // NOP
    }

    @Override
    public void setVideoGravity(int gravity) {
        // NOP
    }

    @Override
    public void updateSuggestions(VideoGroup group) {
        // NOP
    }

    @Override
    public void removeSuggestions(VideoGroup group) {
        // NOP
    }

    @Override
    public int getSuggestionsIndex(VideoGroup group) {
        return 0;
    }

    @Override
    public VideoGroup getSuggestionsByIndex(int index) {
        return null;
    }

    @Override
    public void focusSuggestedItem(int index) {
        // NOP
    }

    @Override
    public void focusSuggestedItem(Video video) {
        // NOP
    }

    @Override
    public void resetSuggestedPosition() {
        // NOP
    }

    @Override
    public boolean isSuggestionsEmpty() {
        return false;
    }

    @Override
    public void clearSuggestions() {
        // NOP
    }

    @Override
    public void showOverlay(boolean show) {
        // NOP
    }

    @Override
    public boolean isOverlayShown() {
        return false;
    }

    @Override
    public void showSuggestions(boolean show) {
        // NOP
    }

    @Override
    public boolean isSuggestionsShown() {
        return false;
    }

    @Override
    public void showControls(boolean show) {
        // NOP
    }

    @Override
    public boolean isControlsShown() {
        return false;
    }

    @Override
    public int getButtonState(int buttonId) {
        return BUTTON_DISABLED;
    }

    @Override
    public void setButtonState(int buttonId, int buttonState) {
        // NOP
    }

    @Override
    public void setChannelIcon(String iconUrl) {
        // NOP
    }

    @Override
    public void setSeekPreviewTitle(String title) {
        // NOP
    }

    @Override
    public void setNextTitle(Video nextVideo) {
        // NOP
    }

    @Override
    public void showDebugInfo(boolean show) {
        // NOP
    }

    @Override
    public void showSubtitles(boolean show) {
        // NOP
    }

    @Override
    public void loadStoryboard() {
        // NOP
    }

    @Override
    public void showProgressBar(boolean show) {
        // NOP
    }

    @Override
    public void setSeekBarSegments(List<SeekBarSegment> segments) {
        // NOP
    }

    @Override
    public void updateEndingTime() {
        // NOP
    }

    @Override
    public void setChatReceiver(ChatReceiver chatReceiver) {
        // NOP
    }

    @Override
    public void setVideoDetails(String description, String commentsKey) {
        if (mSession != null) {
            mSession.updateMetadata();
        }
    }

    @Override
    public void showBackground(String url) {
        // NOP
    }

    @Override
    public void showBackgroundColor(int colorResId) {
        // NOP
    }
}
