package com.liskovsoft.smartyoutubetv2.droid.ui.playback;

import android.annotation.TargetApi;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Rational;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.RequestOptions;
import com.github.vkay94.dtpv.DoubleTapPlayerViewImpl;
import com.github.vkay94.dtpv.youtube.YouTubeOverlay;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;
import com.google.android.exoplayer2.ui.SubtitleView;
import com.google.android.exoplayer2.util.Util;
import com.google.android.material.button.MaterialButton;
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.helpers.DateHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SubtitleManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.droid.R;
import com.liskovsoft.smartyoutubetv2.droid.car.CarPlayback;
import com.liskovsoft.smartyoutubetv2.droid.car.CarRenderersFactory;
import com.liskovsoft.smartyoutubetv2.droid.car.PlayerSession;
import com.liskovsoft.smartyoutubetv2.droid.car.RunningPlayer;
import com.liskovsoft.smartyoutubetv2.droid.ui.base.DroidActivity;
import com.liskovsoft.smartyoutubetv2.droid.ui.shared.AtomSpinnerView;
import com.liskovsoft.smartyoutubetv2.droid.ui.shared.VideoGroupAdapter;
import com.liskovsoft.smartyoutubetv2.droid.ui.shared.VideoRowsAdapter;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import io.reactivex.disposables.Disposable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Touch player screen. Implements common's {@link PlaybackView} = {@code PlayerManager}
 * ({@code PlayerEngine} + {@code PlayerUI}), so every existing controller
 * (video loader, suggestions, SponsorBlock, HQ dialog, remote, state...) works unchanged.
 * <br/>
 * The engine half is pure delegation to {@link ExoPlayerController} — the wiring order is
 * copied from smarttubetv's {@code EmbedPlayerView} (the minimal non-Leanback host).
 * The UI half is re-implemented as touch UI: a controls overlay with a 3s auto-hide,
 * a portrait metadata panel with suggestions rows, and YouTube-like gestures
 * (see {@link PlaybackGestureHandler}).
 */
public class PlaybackActivity extends DroidActivity implements PlaybackView,
        com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.PlayerView,
        PlaybackGestureHandler.Listener, VideoGroupAdapter.Listener {
    private static final String TAG = PlaybackActivity.class.getSimpleName();
    private static final long OVERLAY_AUTO_HIDE_MS = 3_000;
    private static final long PROGRESS_UPDATE_MS = 500;
    /** "Next: ..." shows in the last minutes of the video only */
    private static final long NEXT_TITLE_LEAD_MS = 3 * 60 * 1_000L;
    private static final int SEEK_BAR_MAX = 1_000;
    private static final float SPEED_BOOST = 2f;
    /** A full-width horizontal swipe scrubs this share of the video... */
    private static final float SEEK_SWIPE_FRACTION = 0.5f;
    /** ...but never more than this, so long videos stay controllable. */
    private static final long MAX_SEEK_SWIPE_MS = 10 * 60 * 1_000L;
    private static final long INDICATOR_HIDE_DELAY_MS = 900;
    /** {@code CaptionTrack.TYPE_ASR} — autogenerated captions. The constant itself is private. */
    private static final String SUBTITLE_TYPE_ASR = "asr";
    /** Details sheet states. */
    private static final int DETAILS_NONE = 0;
    private static final int DETAILS_DESCRIPTION = 1;
    private static final int DETAILS_COMMENTS = 2;

    // Button ids of common's vocabulary. The two lb_control_* ids live in leanback-1.0.0 and
    // reach common's R transitively (see report result13.md, correction C1).
    private static final int BUTTON_QUALITY = com.liskovsoft.smartyoutubetv2.common.R.id.lb_control_high_quality;
    private static final int BUTTON_CAPTIONS = com.liskovsoft.smartyoutubetv2.common.R.id.lb_control_closed_captioning;
    private static final int BUTTON_ROTATE = com.liskovsoft.smartyoutubetv2.common.R.id.action_rotate;
    private static final int BUTTON_PIP = com.liskovsoft.smartyoutubetv2.common.R.id.action_pip;
    private static final int BUTTON_LIKE = com.liskovsoft.smartyoutubetv2.common.R.id.action_thumbs_up;
    private static final int BUTTON_DISLIKE = com.liskovsoft.smartyoutubetv2.common.R.id.action_thumbs_down;
    private static final int BUTTON_SHARE = com.liskovsoft.smartyoutubetv2.common.R.id.action_share;
    private static final int BUTTON_SPEED = com.liskovsoft.smartyoutubetv2.common.R.id.action_video_speed;
    private static final int BUTTON_SUBSCRIBE = com.liskovsoft.smartyoutubetv2.common.R.id.action_subscribe;
    private static final int BUTTON_CHANNEL = com.liskovsoft.smartyoutubetv2.common.R.id.action_channel;
    private static final int BUTTON_MUTE = com.liskovsoft.smartyoutubetv2.common.R.id.action_sound_off;
    private static final int BUTTON_PLAYLIST_ADD = com.liskovsoft.smartyoutubetv2.common.R.id.action_playlist_add;

    private PlaybackPresenter mPlaybackPresenter;
    private ExoPlayerInitializer mPlayerInitializer;
    private ExoPlayerController mExoPlayerController;
    private SimpleExoPlayer mPlayer;
    private SubtitleManager mSubtitleManager;
    private DefaultTrackSelector mTrackSelector;
    private Player.EventListener mPlayerListener;
    /** By the user, with BACK say */
    private boolean mIsClosed;
    /** Kept for the subtitle track metadata the player's own format list doesn't carry. */
    private MediaItemFormatInfo mFormatInfo;
    private PlayerSession mPlayerSession;
    /** The video was picked in the car: leaving the app doesn't stop what the car plays */
    private boolean mIsStartedFromCar;
    /** Plays on with the screen off or the app left, only because of the car ('Listen' is off) */
    private boolean mIsKeptForCar;
    private boolean mIsResumed;
    private PlaybackGestureHandler mGestureHandler;

    // Views
    private ConstraintLayout mRoot;
    private FrameLayout mPlayerContainer;
    private DoubleTapPlayerViewImpl mPlayerView;
    private SubtitleView mSubtitleView;
    private YouTubeOverlay mYouTubeOverlay;
    private ImageView mBackgroundView;
    private AtomSpinnerView mProgressBar;
    /** A hide arrived while the player was buffering; applied once buffering ends. */
    private boolean mProgressHidePending;
    private View mOverlay;
    private View mTopBar;
    private View mCenterBar;
    private View mBottomBar;
    private View mPanel;
    private ImageButton mPlayButton;
    private ImageButton mFullscreenButton;
    private TextView mOverlayTitle;
    private TextView mPositionLabel;
    private TextView mDurationLabel;
    private TextView mEndingTimeLabel;
    private TextView mSeekPreviewLabel;
    private TextView mNextTitleLabel;
    private PlaybackSeekBar mSeekBar;
    private TextView mPanelTitle;
    private TextView mPanelSecondTitle;
    private TextView mChannelName;
    private ImageView mChannelIcon;
    private MaterialButton mQualityChip;
    private RecyclerView mSuggestionsView;
    private LinearLayout mIndicator;
    private ImageView mIndicatorIcon;
    private TextView mIndicatorText;

    // Description / comments: two collapsed rows in the panel that expand into one shared sheet
    private View mDescriptionCard;
    private View mDescriptionDivider;
    private TextView mDescriptionPreview;
    private View mCommentsCard;
    private TextView mCommentsCount;
    private View mCommentsDivider;
    private View mDetailsSheet;
    private TextView mDetailsTitle;
    private ScrollView mDescriptionScroll;
    private TextView mDetailsDescription;
    private RecyclerView mDetailsComments;
    private TextView mDetailsMessage;
    private AtomSpinnerView mDetailsProgress;
    private CommentsAdapter mCommentsAdapter;
    private View mBackgroundButton;

    private VideoRowsAdapter mSuggestionsAdapter;
    /** Mirrors the adapter's row order so getSuggestionsIndex/getSuggestionsByIndex can answer. */
    private final List<VideoGroup> mSuggestionGroups = new ArrayList<>();

    /** What the details sheet is showing, if anything. */
    private int mDetailsMode = DETAILS_NONE;
    /** Video the details on screen belong to — a new one wipes them. */
    private String mDetailsVideoId;
    private String mDescription;
    private String mCommentsKey;
    /** Continuation of the comments page currently listed; null when the list is complete. */
    private String mNextCommentsKey;
    private Disposable mCommentsAction;
    /** Top-level comments parked while the replies to one of them are on screen. */
    private List<CommentItem> mStashedComments;
    private String mStashedNextCommentsKey;

    private final Map<Integer, Integer> mButtonStates = new HashMap<>();
    /** buttonId -> views representing it (a button may live both in the overlay and in the chips row). */
    private final Map<Integer, List<View>> mButtonViews = new HashMap<>();

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mHideOverlay = new Runnable() {
        @Override
        public void run() {
            if (isPlaying() && !mIsScrubbing) {
                showOverlay(false);
            } else {
                scheduleAutoHide(); // still paused: check again later
            }
        }
    };
    private final Runnable mUpdateProgress = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            mHandler.postDelayed(this, PROGRESS_UPDATE_MS);
        }
    };

    private boolean mIsEngineBlocked;
    private boolean mIsScrubbing;
    private boolean mIsOverlayShown;
    private boolean mIsLandscape;
    private int mZoomPercents = 100;
    private boolean mFlipEnabled;
    private int mRotationAngle;
    private float mSavedSpeed = 1f;
    private boolean mSpeedBoosted;
    private float mDragVolume = -1;
    /** Position the current horizontal scrub started from; -1 when no scrub is in progress. */
    private long mSeekAnchorMs = -1;
    private long mSeekTargetMs;
    private final Runnable mHideIndicator = this::hideIndicator;

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        CarPlayback.watchCarConnection(this);

        setContentView(R.layout.playback_activity);

        initViews();

        mPlayerInitializer = new ExoPlayerInitializer(this);
        mPlaybackPresenter = PlaybackPresenter.instance(this);
        mPlaybackPresenter.setView(this);
        mExoPlayerController = new ExoPlayerController(this, mPlaybackPresenter);
        mExoPlayerController.setPlayerView(this);

        mGestureHandler = new PlaybackGestureHandler(this, mPlayerView, mYouTubeOverlay, this);
        mGestureHandler.setSeekSeconds(getPlayerData().getSeekIncrementMs() / 1_000);

        applyOrientation();

        if (mPlaybackPresenter.getVideo() == null) {
            restoreLastVideo();
        }

        mPlaybackPresenter.onViewInitialized(); // init all controllers
    }

    /**
     * The player was started by the system, not by the app: One UI relaunches the screen that was
     * open once the app is updated, and Android recreates it after the app was killed in the
     * background. A new process, so no video was opened: the player would stay blank (and crash on
     * the first tap). Picks up the last video played, at the position it was left.
     */
    private void restoreLastVideo() {
        VideoStateService.State state = VideoStateService.instance(this).getLastState();

        if (state == null || state.video == null || state.video.videoId == null) {
            return;
        }

        Log.d(TAG, "Started without a video: restoring the last one played");

        Video video = Video.from(state.video.videoId);
        video.pendingPosMs = state.positionMs;
        mPlaybackPresenter.onNewVideo(video);
    }

    @Override
    protected void onStart() {
        super.onStart();

        if (VERSION.SDK_INT > 23) {
            initializePlayer();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (VERSION.SDK_INT <= 23 || mPlayer == null) {
            initializePlayer();
        }

        // NOTE: don't move this into another place! Multiple components rely on it.
        mPlaybackPresenter.onViewResumed();

        showHideWidgets(true); // PIP mode fix
        blockEngine(false); // reset bg mode
        mIsResumed = true;
        mIsClosed = false;
        mIsKeptForCar = false;

        updateBackgroundButton(); // the background mode may have been changed in the settings
        syncScreenOffPlayback(true); // in the foreground: the only moment the service may be started
    }

    @Override
    protected void onPause() {
        super.onPause();

        mIsResumed = false;

        // NOTE: don't move this into another place! Multiple components rely on it.
        mPlaybackPresenter.onViewPaused();

        if (VERSION.SDK_INT <= 23) {
            keepPlayingIfScreenOff();
            maybeReleasePlayer();
        }

        showHideWidgets(false); // PIP mode fix
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (VERSION.SDK_INT > 23 && !carryOnIfDisplayLost()) {
            keepPlayingIfScreenOff();
            maybeReleasePlayer();
        }

        // Left with HOME or for another app, paused or with the sound on ('Listen'): the player
        // stays the app's single Recents entry, the main task behind it stays hidden. Should
        // Android remove that hidden task, BACK from the video starts its screen anew
        // (DroidActivity.moveToParentTask). A PIP window isn't listed in Recents, so the main
        // task is the entry then.
        if (!isFinishing() && isInPIPMode()) {
            showMainTaskInRecents();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        mHandler.removeCallbacksAndMessages(null);

        RxHelper.disposeActions(mCommentsAction);

        // Fix situations when the engine wasn't properly destroyed (e.g. after closing dialogs)
        releasePlayer();

        // Closed while the sound played in the background (e.g. from the notification): the main
        // task, hidden meanwhile, is the app's Recents entry again
        if (isFinishing()) {
            showMainTaskInRecents();
        }

        if (mGestureHandler != null) {
            mGestureHandler.release();
        }

        if (mPlaybackPresenter.getView() == this) {
            mPlaybackPresenter.onViewDestroyed();
        }
    }

    @Override
    public void onBackPressed() {
        // The expanded description/comments sheet takes back first.
        // Returning here skips super, so the back state stays unset - which is what we
        // want: the sheet consumed the gesture, the activity isn't being left.
        if (onDetailsBack()) {
            return;
        }

        super.onBackPressed();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        // Observe only: the event keeps travelling to the controls, so buttons keep working
        if (mGestureHandler != null) {
            mGestureHandler.onTouchEvent(event);
        }

        return super.dispatchTouchEvent(event);
    }

    // ------------------------------------------------------------ view setup

    private void initViews() {
        mRoot = findViewById(R.id.playback_root);
        mPlayerContainer = findViewById(R.id.playback_player_container);
        mPlayerView = findViewById(R.id.playback_player_view);
        mSubtitleView = findViewById(R.id.playback_subtitles);
        mYouTubeOverlay = findViewById(R.id.playback_youtube_overlay);
        mBackgroundView = findViewById(R.id.playback_background);
        mProgressBar = findViewById(R.id.playback_progress);
        mIndicator = findViewById(R.id.playback_indicator);
        mIndicatorIcon = findViewById(R.id.playback_indicator_icon);
        mIndicatorText = findViewById(R.id.playback_indicator_text);

        mOverlay = findViewById(R.id.playback_overlay_root);
        mTopBar = findViewById(R.id.playback_top_bar);
        mCenterBar = findViewById(R.id.playback_center_bar);
        mBottomBar = findViewById(R.id.playback_bottom_bar);
        mOverlayTitle = findViewById(R.id.playback_overlay_title);
        mPlayButton = findViewById(R.id.playback_btn_play);
        mFullscreenButton = findViewById(R.id.playback_btn_fullscreen);
        mPositionLabel = findViewById(R.id.playback_position);
        mDurationLabel = findViewById(R.id.playback_duration);
        mEndingTimeLabel = findViewById(R.id.playback_ending_time);
        mSeekPreviewLabel = findViewById(R.id.playback_seek_preview);
        mNextTitleLabel = findViewById(R.id.playback_next_title);
        mSeekBar = findViewById(R.id.playback_seekbar);

        mPanel = findViewById(R.id.playback_panel);
        mPanelTitle = findViewById(R.id.playback_title);
        mPanelSecondTitle = findViewById(R.id.playback_second_title);
        mChannelName = findViewById(R.id.playback_channel_name);
        mChannelIcon = findViewById(R.id.playback_channel_icon);
        mQualityChip = findViewById(R.id.playback_chip_quality);
        mSuggestionsView = findViewById(R.id.playback_suggestions);

        mDescriptionCard = findViewById(R.id.playback_description_card);
        mDescriptionDivider = findViewById(R.id.playback_description_divider);
        mDescriptionPreview = findViewById(R.id.playback_description_preview);
        mCommentsCard = findViewById(R.id.playback_comments_card);
        mCommentsCount = findViewById(R.id.playback_comments_count);
        mCommentsDivider = findViewById(R.id.playback_comments_divider);
        mDetailsSheet = findViewById(R.id.playback_details_sheet);
        mDetailsTitle = findViewById(R.id.playback_details_title);
        mDescriptionScroll = findViewById(R.id.playback_details_description_scroll);
        mDetailsDescription = findViewById(R.id.playback_details_description);
        mDetailsComments = findViewById(R.id.playback_details_comments);
        mDetailsMessage = findViewById(R.id.playback_details_message);
        mDetailsProgress = findViewById(R.id.playback_details_progress);

        // The player view hosts a subtitle view of its own: hide it, we render subs
        // through common's SubtitleManager (styling, position, autogenerated subs fix)
        if (mPlayerView.getSubtitleView() != null) {
            mPlayerView.getSubtitleView().setVisibility(View.GONE);
        }
        // Double tapping is driven by PlaybackGestureHandler (it also owns drag + long press)
        mPlayerView.setDoubleTapEnabled(false);
        mPlayerView.setUseController(false);

        mSuggestionsAdapter = new VideoRowsAdapter(this);
        mSuggestionsView.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false));
        mSuggestionsView.setAdapter(mSuggestionsAdapter);

        mEndingTimeLabel.setVisibility(getPlayerData().isGlobalEndingTimeEnabled() ? View.VISIBLE : View.GONE);

        initDetails();
        initControlListeners();
        initButtons();
        initWindowInsets();
    }

    /**
     * The app draws edge to edge (Helpers.makeActivityFullscreen2), and since the notch fix in
     * SharedModules it draws into the display cutout too. Without this the top row of player
     * buttons ends up under the status bar / notch in portrait and can't be tapped.
     *
     * Padding is added on top of what the layout already declares, so the bars keep their look.
     * The overlay only needs the bottom inset in landscape — in portrait it sits inside the 16:9
     * video box at the top of the screen. Down there it's the suggestions list that has to clear
     * the navigation bar instead.
     */
    private void initWindowInsets() {
        final int topBarPaddingTop = mTopBar.getPaddingTop();
        final int topBarPaddingLeft = mTopBar.getPaddingLeft();
        final int topBarPaddingRight = mTopBar.getPaddingRight();
        final int bottomBarPaddingLeft = mBottomBar.getPaddingLeft();
        final int bottomBarPaddingRight = mBottomBar.getPaddingRight();
        final int bottomBarPaddingBottom = mBottomBar.getPaddingBottom();
        final int suggestionsPaddingBottom = mSuggestionsView.getPaddingBottom();
        final int commentsPaddingBottom = mDetailsComments.getPaddingBottom();
        final int descriptionPaddingBottom = mDetailsDescription.getPaddingBottom();

        mRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int left = insets.getSystemWindowInsetLeft();
            int right = insets.getSystemWindowInsetRight();
            int bottom = insets.getSystemWindowInsetBottom();

            // System bars are hidden in fullscreen mode, so the cutout is the only inset left
            if (VERSION.SDK_INT >= 28) {
                DisplayCutout cutout = insets.getDisplayCutout();

                if (cutout != null) {
                    top = Math.max(top, cutout.getSafeInsetTop());
                    left = Math.max(left, cutout.getSafeInsetLeft());
                    right = Math.max(right, cutout.getSafeInsetRight());
                    bottom = Math.max(bottom, cutout.getSafeInsetBottom());
                }
            }

            boolean isLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

            mTopBar.setPadding(topBarPaddingLeft + left, topBarPaddingTop + top,
                    topBarPaddingRight + right, mTopBar.getPaddingBottom());
            mBottomBar.setPadding(bottomBarPaddingLeft + left, mBottomBar.getPaddingTop(),
                    bottomBarPaddingRight + right, bottomBarPaddingBottom + (isLandscape ? bottom : 0));

            // In portrait the navigation bar stays on screen (see applySystemUi) and the panel
            // reaches the bottom edge, so the suggestions have to clear it. clipToPadding is off,
            // so the rows still scroll underneath.
            mSuggestionsView.setPadding(mSuggestionsView.getPaddingLeft(), mSuggestionsView.getPaddingTop(),
                    mSuggestionsView.getPaddingRight(), suggestionsPaddingBottom + (isLandscape ? 0 : bottom));

            // The details sheet covers the same box as the panel, so its two scrollers
            // have to clear the navigation bar the same way
            mDetailsComments.setPadding(mDetailsComments.getPaddingLeft(), mDetailsComments.getPaddingTop(),
                    mDetailsComments.getPaddingRight(), commentsPaddingBottom + (isLandscape ? 0 : bottom));
            mDetailsDescription.setPadding(mDetailsDescription.getPaddingLeft(), mDetailsDescription.getPaddingTop(),
                    mDetailsDescription.getPaddingRight(), descriptionPaddingBottom + (isLandscape ? 0 : bottom));

            return insets;
        });

        mRoot.requestApplyInsets();
    }

    // ------------------------------------------------ description / comments

    private void initDetails() {
        mCommentsAdapter = new CommentsAdapter(new CommentsAdapter.Listener() {
            @Override
            public void onCommentClicked(CommentItem item) {
                openReplies(item);
            }

            @Override
            public void onLoadMore() {
                loadComments(mNextCommentsKey, false);
            }
        });

        mDetailsComments.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false));
        mDetailsComments.setAdapter(mCommentsAdapter);

        mDescriptionCard.setOnClickListener(v -> openDescription());
        mCommentsCard.setOnClickListener(v -> openComments());
        findViewById(R.id.playback_details_close).setOnClickListener(v -> onDetailsBack());
    }

    private void openDescription() {
        if (TextUtils.isEmpty(mDescription)) {
            return;
        }

        RxHelper.disposeActions(mCommentsAction);

        mDetailsMode = DETAILS_DESCRIPTION;
        mDetailsTitle.setText(R.string.playback_description);
        mDetailsDescription.setText(mDescription);
        mDescriptionScroll.setVisibility(View.VISIBLE);
        mDescriptionScroll.post(() -> mDescriptionScroll.scrollTo(0, 0));
        mDetailsComments.setVisibility(View.GONE);
        mDetailsMessage.setVisibility(View.GONE);
        mDetailsProgress.setVisibility(View.GONE);

        updateDetailsVisibility();
    }

    private void openComments() {
        if (mCommentsKey == null) {
            return;
        }

        mDetailsMode = DETAILS_COMMENTS;
        mStashedComments = null;
        mStashedNextCommentsKey = null;

        mDetailsTitle.setText(R.string.playback_comments);
        mDescriptionScroll.setVisibility(View.GONE);
        mDetailsComments.setVisibility(View.VISIBLE);

        updateDetailsVisibility();

        loadComments(mCommentsKey, true);
    }

    /**
     * One level of replies is as deep as the phone panel goes — enough for the usual
     * "see the thread" case without turning the sheet into a navigation stack.
     */
    private void openReplies(CommentItem item) {
        if (item == null || item.getNestedCommentsKey() == null || mStashedComments != null) {
            return;
        }

        mStashedComments = mCommentsAdapter.getItems();
        mStashedNextCommentsKey = mNextCommentsKey;

        mDetailsTitle.setText(item.getAuthorName());

        loadComments(item.getNestedCommentsKey(), true);
    }

    /**
     * @param reset true starts a fresh list, false appends the next page
     */
    private void loadComments(String key, boolean reset) {
        if (key == null) {
            return;
        }

        if (reset) {
            RxHelper.disposeActions(mCommentsAction);

            mCommentsAdapter.clear();
            mNextCommentsKey = null;
            mDetailsMessage.setVisibility(View.GONE);
            mDetailsProgress.setVisibility(View.VISIBLE);
        } else if (isLoadingComments()) {
            // The footer is bound repeatedly while it's on screen
            return;
        }

        mCommentsAction = YouTubeServiceManager.instance().getCommentsService()
                .getCommentsObserve(key)
                .subscribe(this::onCommentGroup, this::onCommentsError);
    }

    private boolean isLoadingComments() {
        return mCommentsAction != null && !mCommentsAction.isDisposed();
    }

    private void onCommentGroup(CommentGroup group) {
        if (mDetailsMode != DETAILS_COMMENTS) {
            return;
        }

        mDetailsProgress.setVisibility(View.GONE);

        mNextCommentsKey = group != null ? group.getNextCommentsKey() : null;
        mCommentsAdapter.append(group != null ? group.getComments() : null, mNextCommentsKey != null);

        if (mCommentsAdapter.isEmpty()) {
            showDetailsMessage(getString(R.string.section_is_empty));
        }
    }

    private void onCommentsError(Throwable error) {
        Log.e(TAG, "Comments load error: %s", error != null ? error.getMessage() : null);

        if (mDetailsMode != DETAILS_COMMENTS) {
            return;
        }

        mDetailsProgress.setVisibility(View.GONE);
        mNextCommentsKey = null;
        mCommentsAdapter.append(null, false); // drops the spinner footer

        if (mCommentsAdapter.isEmpty()) {
            showDetailsMessage(getString(R.string.section_is_empty));
        }
    }

    private void showDetailsMessage(String message) {
        mDetailsMessage.setText(message);
        mDetailsMessage.setVisibility(View.VISIBLE);
    }

    /**
     * Close button and system back: leave the replies first, then the sheet itself.
     *
     * @return true when the press was consumed
     */
    private boolean onDetailsBack() {
        if (mDetailsSheet == null || mDetailsSheet.getVisibility() != View.VISIBLE) {
            return false;
        }

        if (mDetailsMode == DETAILS_COMMENTS && mStashedComments != null) {
            RxHelper.disposeActions(mCommentsAction);

            mDetailsProgress.setVisibility(View.GONE);
            mDetailsMessage.setVisibility(View.GONE);
            mDetailsTitle.setText(R.string.playback_comments);

            mNextCommentsKey = mStashedNextCommentsKey;
            mCommentsAdapter.clear();
            mCommentsAdapter.append(mStashedComments, mNextCommentsKey != null);

            mStashedComments = null;
            mStashedNextCommentsKey = null;

            return true;
        }

        closeDetails();

        return true;
    }

    private void closeDetails() {
        RxHelper.disposeActions(mCommentsAction);
        mCommentsAction = null;

        mDetailsMode = DETAILS_NONE;
        mStashedComments = null;
        mStashedNextCommentsKey = null;
        mNextCommentsKey = null;

        if (mCommentsAdapter != null) {
            mCommentsAdapter.clear();
        }

        if (mDetailsMessage != null) {
            mDetailsMessage.setVisibility(View.GONE);
        }

        if (mDetailsProgress != null) {
            mDetailsProgress.setVisibility(View.GONE);
        }

        updateDetailsVisibility();
    }

    /**
     * The sheet lives and dies with the metadata panel: fullscreen and PIP have no room for it.
     * It never reaches above the panel, so the video keeps playing and stays visible.
     */
    private void updateDetailsVisibility() {
        if (mDetailsSheet == null) {
            return;
        }

        boolean show = mDetailsMode != DETAILS_NONE && mPanel != null && mPanel.getVisibility() == View.VISIBLE;

        mDetailsSheet.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** New video on screen: drop the previous one's description and comments. */
    private void resetVideoDetails() {
        closeDetails();

        mDescription = null;
        mCommentsKey = null;
        mDetailsVideoId = null;

        if (mDescriptionCard != null) {
            mDescriptionPreview.setText(null);
            mDescriptionCard.setVisibility(View.GONE);
            mDescriptionDivider.setVisibility(View.GONE);
            mCommentsCard.setVisibility(View.GONE);
            mCommentsDivider.setVisibility(View.GONE);
        }
    }

    private void initControlListeners() {
        mPlayButton.setOnClickListener(v -> togglePlayPause());
        findViewById(R.id.playback_btn_prev).setOnClickListener(v -> {
            resetAutoHide();
            mPlaybackPresenter.onPreviousClicked();
        });
        findViewById(R.id.playback_btn_next).setOnClickListener(v -> {
            resetAutoHide();
            mPlaybackPresenter.onNextClicked();
        });
        findViewById(R.id.playback_btn_back).setOnClickListener(v -> onBackPressed());
        mFullscreenButton.setOnClickListener(v -> toggleFullscreen());

        findViewById(R.id.playback_btn_more).setOnClickListener(this::showOverflowMenu);
        findViewById(R.id.playback_chip_more).setOnClickListener(this::showOverflowMenu);

        findViewById(R.id.playback_channel_row).setOnClickListener(v -> dispatchButton(BUTTON_CHANNEL));

        mSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }

                long positionMs = progressToPositionMs(progress);
                mPositionLabel.setText(formatTime(positionMs - getTimelineOffsetMs()));
                // Feeds chapter/segment titles (PlayerUIController.updateSeekPreviewTitle)
                mPlaybackPresenter.onSeekPositionChanged(positionMs);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                mIsScrubbing = true;
                cancelAutoHide();
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                mIsScrubbing = false;
                setPositionMs(progressToPositionMs(seekBar.getProgress()));
                resetAutoHide();
            }
        });
    }

    /**
     * Binds every control that maps onto one of common's {@code R.id.action_*} button ids.
     * Clicks report {@code presenter.onButtonClicked(buttonId, currentState)} and long clicks
     * {@code onButtonLongClicked} — exactly like TV's action buttons.
     */
    private void initButtons() {
        registerButton(BUTTON_QUALITY, findViewById(R.id.playback_chip_quality));
        registerButton(BUTTON_SPEED, findViewById(R.id.playback_btn_speed));
        registerButton(BUTTON_CAPTIONS, findViewById(R.id.playback_btn_captions));
        registerButton(BUTTON_MUTE, findViewById(R.id.playback_btn_mute));
        registerButton(BUTTON_PLAYLIST_ADD, findViewById(R.id.playback_btn_playlist));
        registerButton(BUTTON_PLAYLIST_ADD, findViewById(R.id.playback_chip_playlist));
        registerButton(BUTTON_LIKE, findViewById(R.id.playback_chip_like));
        registerButton(BUTTON_DISLIKE, findViewById(R.id.playback_chip_dislike));
        registerButton(BUTTON_SHARE, findViewById(R.id.playback_chip_share));
        registerButton(BUTTON_SPEED, findViewById(R.id.playback_chip_speed));
        registerButton(BUTTON_SUBSCRIBE, findViewById(R.id.playback_chip_subscribe));

        // Phone only: not one of common's actions
        mBackgroundButton = findViewById(R.id.playback_chip_background);

        if (mBackgroundButton != null) {
            mBackgroundButton.setOnClickListener(v -> toggleBackgroundListening());
            updateBackgroundButton();
        }

        // The tap goes straight to the autogenerated subtitles instead of common's
        // "restore the last used track" behaviour. Long press is untouched: it still opens
        // the whole track list through PlayerUIController.
        View captionsButton = findViewById(R.id.playback_btn_captions);

        if (captionsButton != null) {
            captionsButton.setOnClickListener(v -> toggleSubtitles());
        }
    }

    /**
     * Tap: switch the autogenerated subtitles on, or off again when they're already showing.
     */
    private void toggleSubtitles() {
        resetAutoHide();

        List<FormatItem> formats = getSubtitleFormats();

        if (formats == null || formats.isEmpty()) {
            return;
        }

        if (getButtonState(BUTTON_CAPTIONS) == BUTTON_ON) {
            applySubtitleFormat(FormatItem.SUBTITLE_NONE);
            return;
        }

        FormatItem format = findAutoSubtitleFormat(formats);

        if (format == null) {
            // No captions of the video's own, or the source carried no track metadata:
            // fall back to the full list, same as a long press
            mPlaybackPresenter.onButtonLongClicked(BUTTON_CAPTIONS, getButtonState(BUTTON_CAPTIONS));
            return;
        }

        applySubtitleFormat(format);
    }

    /**
     * The autogenerated track in the video's own language.
     *
     * The player's own subtitle list can't answer this: YouTube marks autogenerated and auto
     * translated tracks alike with a trailing '*', and the tracks are sorted by name before they
     * reach us, so neither the marker nor the position identifies the original. The format info
     * behind the manifest does — every translation is the origin track's url plus a 'tlang' query.
     */
    private FormatItem findAutoSubtitleFormat(List<FormatItem> formats) {
        MediaSubtitle origin = findOriginSubtitle();

        if (origin == null) {
            return null;
        }

        String name = origin.getName() != null ? origin.getName() : origin.getLanguageCode();
        // Both manifest builders hand this string to ExoPlayer as the track language, and the
        // Format constructor normalizes it (lowercase, among other things) before storing it.
        // Run it through the very same call or the comparison never matches.
        String language = Util.normalizeLanguageCode(name);

        for (FormatItem format : formats) {
            if (format != null && !format.isDefault() && Helpers.equals(language, format.getLanguage())) {
                return format;
            }
        }

        return null;
    }

    /**
     * The autogenerated captions in the video's own language, then the English autogenerated
     * ones, then any autogenerated track, then the video's own captions when it has none.<br/>
     * Auto-dubbed videos carry an extra autogenerated track per dub (the dub's transcript), listed
     * by localized name, so taking the first one picks e.g. Arabic on a video spoken in English.
     * The video's language comes from the original audio track, the dubbed languages from the rest.<br/>
     * Translations are listed after the real caption tracks, so the first untranslated one is the
     * origin — which also covers the translation into the origin's own language, the one case
     * where a translation carries no 'tlang' of its own.
     */
    private MediaSubtitle findOriginSubtitle() {
        if (mFormatInfo == null || mFormatInfo.getSubtitles() == null) {
            return null;
        }

        String videoLanguage = null;
        List<String> dubbedLanguages = new ArrayList<>();

        if (mFormatInfo.getAdaptiveFormats() != null) {
            for (MediaFormat format : mFormatInfo.getAdaptiveFormats()) {
                String audioTrackId = format != null ? format.getAudioTrackId() : null;

                if (audioTrackId == null) {
                    continue;
                }

                // e.g. "en-US.4": language, then the kind of track (4 - original)
                String language = baseLanguage(audioTrackId);

                if (audioTrackId.endsWith(".4")) {
                    videoLanguage = language;
                } else if (!dubbedLanguages.contains(language)) {
                    dubbedLanguages.add(language);
                }
            }
        }

        MediaSubtitle videoLanguageAsr = null;
        MediaSubtitle englishAsr = null;
        MediaSubtitle firstAsr = null;
        MediaSubtitle firstOrigin = null;

        for (MediaSubtitle sub : mFormatInfo.getSubtitles()) {
            if (sub == null || isTranslatedSubtitle(sub)) {
                continue;
            }

            if (firstOrigin == null) {
                firstOrigin = sub;
            }

            if (!SUBTITLE_TYPE_ASR.equals(sub.getType())) {
                continue;
            }

            if (firstAsr == null) {
                firstAsr = sub;
            }

            String language = baseLanguage(sub.getLanguageCode());

            if (videoLanguage != null && videoLanguage.equals(language)) {
                if (videoLanguageAsr == null || isDubTranscript(videoLanguageAsr)) {
                    videoLanguageAsr = sub;
                }
            } else if (videoLanguage == null && !isDubTranscript(sub) && !dubbedLanguages.contains(language)) {
                // No original audio track to go by: the transcript that isn't of a dub
                if (videoLanguageAsr == null) {
                    videoLanguageAsr = sub;
                }
            }

            if ("en".equals(language) && (englishAsr == null || isDubTranscript(englishAsr))) {
                englishAsr = sub;
            }
        }

        if (videoLanguageAsr != null) {
            return videoLanguageAsr;
        }

        if (englishAsr != null) {
            return englishAsr;
        }

        return firstAsr != null ? firstAsr : firstOrigin;
    }

    /**
     * Autogenerated track made from an auto-dubbed audio track
     */
    private static boolean isDubTranscript(MediaSubtitle sub) {
        return sub.getBaseUrl() != null && sub.getBaseUrl().contains("variant=timing-optimized");
    }

    /**
     * "en-US.4" or "en-US" -> "en"
     */
    private static String baseLanguage(String code) {
        if (code == null) {
            return null;
        }

        int end = code.length();

        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);

            if (c == '-' || c == '_' || c == '.') {
                end = i;
                break;
            }
        }

        return code.substring(0, end).toLowerCase(Locale.ROOT);
    }

    private boolean isTranslatedSubtitle(MediaSubtitle sub) {
        return sub.getBaseUrl() != null && sub.getBaseUrl().contains("tlang=");
    }

    private void applySubtitleFormat(FormatItem format) {
        boolean enabled = !format.isDefault();

        setFormat(format);
        getPlayerData().setFormat(format);

        // Mirrors PlayerUIController.enableSubtitleForChannel(): the per channel memory is what
        // decides whether subtitles come back on the next video of the same channel
        if (getPlayerData().isSubtitlesPerChannelEnabled() && getVideo() != null) {
            if (enabled) {
                getPlayerData().enableSubtitlesPerChannel(getVideo().channelId);
            } else {
                getPlayerData().disableSubtitlesPerChannel(getVideo().channelId);
            }
        }

        setButtonState(BUTTON_CAPTIONS, enabled ? BUTTON_ON : BUTTON_OFF);
    }

    private void registerButton(int buttonId, View view) {
        if (view == null) {
            return;
        }

        List<View> views = mButtonViews.get(buttonId);

        if (views == null) {
            views = new ArrayList<>();
            mButtonViews.put(buttonId, views);
        }

        views.add(view);

        view.setOnClickListener(v -> dispatchButton(buttonId));
        view.setOnLongClickListener(v -> {
            resetAutoHide();
            mPlaybackPresenter.onButtonLongClicked(buttonId, getButtonState(buttonId));
            return true;
        });

        applyButtonStyle(view, getButtonState(buttonId));
    }

    private void dispatchButton(int buttonId) {
        resetAutoHide();
        mPlaybackPresenter.onButtonClicked(buttonId, getButtonState(buttonId));
    }

    /**
     * Actions that have no dedicated control on the phone UI are collected in an overflow menu.
     * Menu item ids ARE common's action ids, so the click handler is a single dispatch call.
     */
    private void showOverflowMenu(View anchor) {
        resetAutoHide();

        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();

        // The top bar slot went to the speed toggle, so quality lives here now
        addMenuItem(m, BUTTON_QUALITY,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_high_quality);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_playback_queue,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_playback_queue);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_repeat,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_repeat_mode);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_content_block,
                com.liskovsoft.smartyoutubetv2.common.R.string.content_block_categories);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_video_zoom,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_video_zoom);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_flip,
                com.liskovsoft.smartyoutubetv2.common.R.string.video_flip);
        // Mute and add-to-playlist have their own buttons in the top bar, so they aren't repeated here
        addMenuItem(m, BUTTON_ROTATE,
                com.liskovsoft.smartyoutubetv2.common.R.string.video_rotate);
        addMenuItem(m, BUTTON_PIP,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_pip);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_seek_interval,
                com.liskovsoft.smartyoutubetv2.common.R.string.seek_interval);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_info,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_video_info);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_video_stats,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_video_stats);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_search,
                com.liskovsoft.smartyoutubetv2.common.R.string.action_search);
        addMenuItem(m, com.liskovsoft.smartyoutubetv2.common.R.id.action_screen_dimming,
                com.liskovsoft.smartyoutubetv2.common.R.string.screen_dimming);

        menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                dispatchButton(item.getItemId());
                return true;
            }
        });

        menu.show();
    }

    private void addMenuItem(Menu menu, int buttonId, int titleResId) {
        MenuItem item = menu.add(Menu.NONE, buttonId, Menu.NONE, titleResId);
        item.setCheckable(true);
        item.setChecked(getButtonState(buttonId) == BUTTON_ON);
    }

    // ---------------------------------------------------------- engine setup

    private void initializePlayer() {
        if (mPlayer != null) {
            Log.d(TAG, "Skip player initialization.");
            return;
        }

        RunningPlayer carPlayer = CarPlayback.takeOver();

        if (carPlayer != null) {
            takeOverPlayer(carPlayer);
            return;
        }

        createPlayerObjects();

        mPlaybackPresenter.setView(this); // may have been replaced by the embed player
        mPlaybackPresenter.onEngineInitialized();
    }

    /**
     * Started from the car: goes on here without a break.
     */
    private void takeOverPlayer(RunningPlayer carPlayer) {
        mIsStartedFromCar = true;

        mPlayerInitializer = carPlayer.initializer;
        mExoPlayerController = carPlayer.controller;
        mExoPlayerController.setPlayerView(this);
        mPlayer = carPlayer.player;
        mPlayerSession = carPlayer.session;
        mFormatInfo = carPlayer.formatInfo;
        mTrackSelector = carPlayer.trackSelector;

        setVideo(carPlayer.video); // or the one this screen was left with comes back, see PlaybackPresenter.setView
        attachPlayer();
        mPlayerSession.setView(this);

        mPlaybackPresenter.setView(this);
        carPlayer.enableVideo();
        mPlaybackPresenter.onEngineTakenOver();
    }

    /**
     * NOTE: the order is copied from EmbedPlayerView/PlaybackFragment. Don't reshuffle.
     */
    private void createPlayerObjects() {
        DefaultTrackSelector trackSelector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());
        mExoPlayerController.setTrackSelector(trackSelector);
        mTrackSelector = trackSelector;

        DefaultRenderersFactory renderersFactory = new CarRenderersFactory(this);
        mPlayer = mPlayerInitializer.createPlayer(this, renderersFactory, trackSelector);

        mExoPlayerController.setPlayer(mPlayer);
        attachPlayer();
        createMediaSession();
    }

    private void attachPlayer() {
        mPlayerView.setPlayer(mPlayer);

        // The video plays: no spinner. The presenter hides it only once the related videos are loaded,
        // which may never happen (skipped or failed). Also releases a hide that arrived while the
        // player was still buffering (see showProgressBar).
        mPlayerListener = new Player.EventListener() {
            @Override
            public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
                if (playbackState == Player.STATE_READY || (mProgressHidePending && !isPlayerBuffering())) {
                    showProgressBar(false);
                }

                syncScreenOffPlayback(false); // may run with the screen off: update only
            }
        };
        mPlayer.addListener(mPlayerListener);

        mGestureHandler.setPlayer(mPlayer);

        applyVideoTransform();
    }

    /**
     * A video on a parked car's screen: the car started moving, so its screen is gone, but the sound
     * goes on. Opened again, on the phone or the car, the video is taken over from there. Nothing
     * goes on once the car is disconnected or after BACK.
     */
    private boolean carryOnIfDisplayLost() {
        if (mPlayer == null || mIsClosed || isInPIPMode() || mPlayerSession == null || !mPlayer.getPlayWhenReady()
                || !isDisplayLost() || !CarPlayback.isCarConnected()) {
            return false;
        }

        mPlayer.removeListener(mPlayerListener);
        mPlayerView.setPlayer(null);
        mGestureHandler.setPlayer(null);

        if (mSubtitleManager != null && mPlayer.getTextComponent() != null) {
            mPlayer.getTextComponent().removeTextOutput(mSubtitleManager);
        }

        RunningPlayer player = new RunningPlayer(
                mPlayer, mPlayerInitializer, mExoPlayerController, mPlayerSession, getVideo(), mFormatInfo, mTrackSelector);

        mPlayer = null;
        mPlayerSession = null;
        mSubtitleManager = null;
        mFormatInfo = null;
        mPlayerInitializer = new ExoPlayerInitializer(this);
        mExoPlayerController = new ExoPlayerController(this, mPlaybackPresenter);
        mExoPlayerController.setPlayerView(this);

        CarPlayback.carryOn(this, player);

        return true;
    }

    private void maybeReleasePlayer() {
        if (isEngineBlocked()) {
            Log.d(TAG, "releasePlayer: engine is blocked (background playback). Exiting...");
            return;
        }

        if (isInPIPMode()) {
            Log.d(TAG, "releasePlayer: running in PIP. Exiting...");
            return;
        }

        releasePlayer();
    }

    private void releasePlayer() {
        if (mPlayer == null) {
            return;
        }

        Log.d(TAG, "releasePlayer: Start releasing player engine...");

        ScreenOffPlaybackService.stop(this);

        mIsStartedFromCar = false;
        mIsKeptForCar = false;

        mPlaybackPresenter.onEngineReleased();

        releaseMediaSession();

        mPlayerInitializer.release();
        mExoPlayerController.release();
        mPlayer = null;
        mSubtitleManager = null;
        mFormatInfo = null;

        mGestureHandler.setPlayer(null);
        mPlayerView.setPlayer(null);
    }

    private void createMediaSession() {
        if (VERSION.SDK_INT <= 19) {
            // Fix Android 4.4 bug: MediaButtonReceiver component may not be null
            return;
        }

        mPlayerSession = new PlayerSession(this, mPlayer, this);
    }

    private void releaseMediaSession() {
        if (mPlayerSession != null) {
            mPlayerSession.release();
            mPlayerSession = null;
        }
    }

    private void createSubtitleManager() {
        if (mSubtitleManager == null && mPlayer != null && mSubtitleView != null) {
            mSubtitleManager = new SubtitleManager(mSubtitleView);

            if (mPlayer.getTextComponent() != null) {
                mPlayer.getTextComponent().addTextOutput(mSubtitleManager);
            }
        }
    }

    // ---------------------------------------------------- orientation / PIP

    private void applyOrientation() {
        mIsLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

        boolean fullscreen = mIsLandscape || isInPIPMode();

        // Fullscreen: the video fills the screen. Portrait: 16:9 pinned to the top, panel below.
        ConstraintSet constraintSet = new ConstraintSet();
        constraintSet.clone(mRoot);

        if (fullscreen) {
            constraintSet.setDimensionRatio(R.id.playback_player_container, null);
            constraintSet.connect(R.id.playback_player_container, ConstraintSet.BOTTOM,
                    ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM);
        } else {
            constraintSet.setDimensionRatio(R.id.playback_player_container, "H,16:9");
            constraintSet.clear(R.id.playback_player_container, ConstraintSet.BOTTOM);
        }

        constraintSet.applyTo(mRoot);

        mPanel.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        updateDetailsVisibility();
        mFullscreenButton.setImageResource(fullscreen
                ? R.drawable.playback_ic_fullscreen_exit : R.drawable.playback_ic_fullscreen);

        applySystemUi(fullscreen);
    }

    /**
     * Fullscreen (landscape/PIP) hides the navigation bar; portrait keeps it on screen so the
     * back/home/recents buttons don't have to be swiped up first. The status bar stays hidden
     * either way — the overlay's top row sits where it would be.
     */
    private void applySystemUi(boolean fullscreen) {
        setNavigationBarVisible(!fullscreen);
        applyNavigationBarStyle(!fullscreen);
    }

    /**
     * Called on every resume — MotherActivity hides the bars again each time, and coming back
     * from a dialog or from PIP must not leave portrait without its navigation bar. Overridden
     * because PIP counts as fullscreen here, and because the insets are handled by
     * {@link #initWindowInsets()} rather than by the base class.
     */
    @Override
    protected void applySystemBars() {
        applySystemUi(mIsLandscape || isInPIPMode());
    }

    private void toggleFullscreen() {
        resetAutoHide();

        // The activity handles orientation changes itself (see manifest configChanges),
        // so this only flips the requested orientation; onConfigurationChanged does the rest.
        setRequestedOrientation(mIsLandscape
                ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // The activity is NOT recreated (configChanges in the manifest): the engine keeps running
        applyOrientation();

        // Status bar and cutout sit on different edges per orientation; recompute the bar padding
        mRoot.requestApplyInsets();
    }

    @TargetApi(24)
    @SuppressWarnings("deprecation")
    private void enterPipMode() {
        if (!Helpers.isPictureInPictureSupported(this)) {
            return;
        }

        if (!wannaEnterToPip()) {
            return;
        }

        Log.d(TAG, "Entering PIP mode...");

        try {
            if (VERSION.SDK_INT >= 26) {
                enterPictureInPictureMode(createPipParams());
            } else {
                enterPictureInPictureMode();
            }
        } catch (Exception e) {
            // Device doesn't support picture-in-picture mode
            Log.e(TAG, e.getMessage());
        }
    }

    @TargetApi(26)
    private PictureInPictureParams createPipParams() {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();

        builder.setAspectRatio(createPipRatio());

        return builder.build();
    }

    @TargetApi(26)
    private Rational createPipRatio() {
        int width = 16;
        int height = 9;

        if (mPlayer != null && mPlayer.getVideoFormat() != null
                && mPlayer.getVideoFormat().width > 0 && mPlayer.getVideoFormat().height > 0) {
            width = mPlayer.getVideoFormat().width;
            height = mPlayer.getVideoFormat().height;
        }

        // Android rejects ratios outside 0.418..2.39
        float ratio = (float) width / height;

        if (ratio < 0.5f || ratio > 2.3f) {
            width = 16;
            height = 9;
        }

        return new Rational(width, height);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode);

        sIsInPipMode = isInPictureInPictureMode;

        if (isInPictureInPictureMode) {
            showMainTaskInRecents(); // see onStop()
        }

        showHideWidgets(!isInPictureInPictureMode);
        applyOrientation();
    }

    /**
     * HOME pressed (or the app is otherwise left). Port of TV's background-mode logic.
     */
    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();

        // The activity may just be overlapped by a dialog/search: not a real leave
        // 'Listen' keeps the sound on HOME whatever the shortcut setting, see skipPip()
        if (isBackPressed() || isFinishing() || getViewManager().isNewViewPending()
                || (getGeneralData().getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_BACK
                    && !isBackgroundListening() && !isPlayingForCar())) {
            return;
        }

        switch (getPlayerData().getBackgroundMode()) {
            case PlayerData.BACKGROUND_MODE_PIP:
                enterPipMode();
                if (doNotDestroy()) {
                    blockEngine(true);
                    getViewManager().blockTop(this);
                }
                break;
            case PlayerData.BACKGROUND_MODE_PLAY_BEHIND:
                // 'Play behind' is an Android TV only API (requestVisibleBehind, removed in API 26).
                // On phones it degrades to the sound-only background mode below.
            case PlayerData.BACKGROUND_MODE_SOUND:
                if (doNotDestroy()) {
                    blockEngine(true);
                    getViewManager().blockTop(this);
                }
                break;
            default:
                // Same as 'Listen', while the car is connected
                if (isPlayingForCar()) {
                    mIsKeptForCar = true;
                    blockEngine(true);
                    getViewManager().blockTop(this);
                }
                break;
        }
    }

    private boolean isPlayingForCar() {
        return mIsStartedFromCar && CarPlayback.isCarConnected() && mPlayer != null && mPlayer.getPlayWhenReady();
    }

    /** Another video was picked in the car while this screen plays */
    public void onStartedFromCar() {
        mIsStartedFromCar = true;
    }

    public void onCarConnectionChanged() {
        if (mPlayer == null) {
            return;
        }

        if (mIsKeptForCar && !CarPlayback.isCarConnected()) {
            // Left with 'Listen' off: the sound was for the car, it must not go on from the phone
            Log.d(TAG, "The car is gone: stop playing");
            blockEngine(false);
            releasePlayer();
            return;
        }

        syncScreenOffPlayback(mIsResumed);
    }

    /** The screen may go off without stopping the sound: 'Listen' is on, or a car is connected */
    private boolean isScreenOffPlaybackEnabled() {
        return ScreenOffPlaybackService.isEnabled(this) || CarPlayback.isCarConnected();
    }

    /**
     * BACK pressed, or the PIP window's close button.
     */
    @Override
    public void finish() {
        Log.d(TAG, "Finishing activity...");

        mIsClosed = true;

        if (!skipPip()) {
            enterPipMode(); // without this call the app hangs when pressing the PIP button
        }

        if (doNotDestroy() && !skipPip()) {
            blockEngine(true);
            // Ensure this activity is reopened when the user returns to the app
            getViewManager().blockTop(this);
            // The player keeps running, so it can't finish first (see DroidActivity.finish). Its
            // task stays in place, with the main task brought over it: moved back, it would be
            // behind the home screen, where Android removes it once it's hidden from Recents
            // (DroidActivity.updateRecentsEntries), and the sound would stop
            startParentScreen();
        } else {
            if (getPlayerTweaksData().isKeepFinishedActivityEnabled()) {
                getViewManager().startParentView(this);
                maybeReleasePlayer();
            } else {
                super.finish();
            }
        }
    }

    /**
     * While the player is in front, Recents shows the app once: the main task behind it is hidden.
     */
    @Override
    protected int getRecentsMode() {
        return RECENTS_SOLE;
    }

    /**
     * Force finish (PIP, app exit etc).
     */
    @Override
    public void finishReally() {
        mIsClosed = true;

        super.finishReally();

        releasePlayer();

        mPlaybackPresenter.onFinish();
    }

    /**
     * BACK closes the video, background mode or not. 'Listen' always counts as HOME only, whatever
     * the older background playback shortcut setting says (its default is HOME + BACK): BACK in
     * the app closes the video and stops the sound, only leaving the app keeps it playing.
     */
    private boolean skipPip() {
        return isBackPressed()
                && (getGeneralData().getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME
                    || isBackgroundListening());
    }

    @TargetApi(24)
    private boolean wannaEnterToPip() {
        boolean isPip = getPlayerData().getBackgroundMode() == PlayerData.BACKGROUND_MODE_PIP || isEngineBlocked();

        return isPip && !isInPIPMode();
    }

    /**
     * The screen was switched off while playing: keep the engine running, the same way the
     * sound-only background mode does when the app is left.
     */
    private void keepPlayingIfScreenOff() {
        if (mPlayer == null || !mPlayer.getPlayWhenReady() || !isScreenOffPlaybackEnabled()) {
            return;
        }

        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);

        if (powerManager != null && !powerManager.isInteractive()) {
            Log.d(TAG, "Screen is off: keep playing");
            mIsKeptForCar |= !ScreenOffPlaybackService.isEnabled(this);
            blockEngine(true);
        }
    }

    /**
     * Runs the screen-off playback service while the player is open, so it already exists when the
     * screen goes off (it can't be started from the background).
     */
    private void syncScreenOffPlayback(boolean allowStart) {
        if (mPlayer == null || !isScreenOffPlaybackEnabled()) {
            ScreenOffPlaybackService.stop(this);
            return;
        }

        Video video = getVideo();
        String title = video != null ? (video.getTitleFull() != null ? video.getTitleFull() : video.getTitle()) : null;
        String author = video != null ? video.getAuthor() : null;
        int state = mPlayer.getPlaybackState();
        boolean isPlaying = mPlayer.getPlayWhenReady() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING);

        if (allowStart) {
            ScreenOffPlaybackService.start(this, mPlayerSession != null ? mPlayerSession.getToken() : null, title, author, isPlaying);
        } else {
            ScreenOffPlaybackService.update(title, author, isPlaying);
        }
    }

    /**
     * Listen in background: one switch for the sound-only background mode (leaving the video with
     * BACK or HOME keeps the sound) and for screen-off playback. The background mode chosen in
     * the settings before is put back when it's switched off.
     */
    private void toggleBackgroundListening() {
        resetAutoHide();

        boolean enabled = !isBackgroundListening();

        if (enabled) {
            int mode = getPlayerData().getBackgroundMode();

            if (mode != BACKGROUND_MODE_SOUND) {
                ScreenOffPlaybackService.setPreviousBackgroundMode(this, mode);
            }

            getPlayerData().setBackgroundMode(BACKGROUND_MODE_SOUND);
        } else {
            getPlayerData().setBackgroundMode(ScreenOffPlaybackService.getPreviousBackgroundMode(this));
        }

        ScreenOffPlaybackService.setEnabled(this, enabled);
        syncScreenOffPlayback(true);
        updateBackgroundButton();
        MessageHelpers.showMessage(this, enabled ? R.string.background_listening_on : R.string.background_listening_off);
    }

    private boolean isBackgroundListening() {
        return ScreenOffPlaybackService.isEnabled(this) && getPlayerData().getBackgroundMode() == BACKGROUND_MODE_SOUND;
    }

    private void updateBackgroundButton() {
        if (mBackgroundButton != null) {
            applyButtonStyle(mBackgroundButton, isBackgroundListening() ? BUTTON_ON : BUTTON_OFF);
        }
    }

    private boolean doNotDestroy() {
        sIsInPipMode = isInPIPMode();

        boolean isBackground = getPlayerData().getBackgroundMode() == BACKGROUND_MODE_SOUND || isEngineBlocked();

        return sIsInPipMode || isBackground;
    }

    /**
     * PIP mode fix: the overlay and the panel can't be shown inside the small window.
     */
    private void showHideWidgets(boolean show) {
        if (!show) {
            showOverlay(false);
        }

        mPanel.setVisibility(show && !mIsLandscape && !isInPIPMode() ? View.VISIBLE : View.GONE);
        updateDetailsVisibility();
    }

    // ------------------------------------------------------ overlay handling

    private void togglePlayPause() {
        resetAutoHide();

        boolean playing = getPlayWhenReady();

        setPlayWhenReady(!playing);

        if (playing) {
            mPlaybackPresenter.onPauseClicked();
        } else {
            mPlaybackPresenter.onPlayClicked();
        }

        updatePlayButton();
    }

    private void updatePlayButton() {
        mPlayButton.setImageResource(getPlayWhenReady()
                ? R.drawable.playback_ic_pause : R.drawable.playback_ic_play);
    }

    private void scheduleAutoHide() {
        mHandler.removeCallbacks(mHideOverlay);
        mHandler.postDelayed(mHideOverlay, OVERLAY_AUTO_HIDE_MS);
    }

    private void cancelAutoHide() {
        mHandler.removeCallbacks(mHideOverlay);
    }

    /** Keeps the overlay alive for another auto-hide period (any user interaction). */
    private void resetAutoHide() {
        if (mIsOverlayShown) {
            scheduleAutoHide();
        }
    }

    private void updateProgress() {
        boolean isSeekBlocked = mExoPlayerController.isSeekBlocked();
        long positionMs = Math.max(getPositionMs() - getTimelineOffsetMs(), 0);
        // Live stream without rewind: the bar is always full and can't be moved
        long durationMs = isSeekBlocked ? positionMs : getTimelineDurationMs();

        mSeekBar.setEnabled(!isSeekBlocked);

        if (!mIsScrubbing) {
            mSeekBar.setProgress(toProgress(positionMs, durationMs));
            mPositionLabel.setText(formatTime(positionMs));
        }

        long bufferedMs = mPlayer != null ? mPlayer.getBufferedPosition() - getTimelineOffsetMs() : 0;
        mSeekBar.setSecondaryProgress(isSeekBlocked ? SEEK_BAR_MAX : toProgress(bufferedMs, durationMs));
        mDurationLabel.setText(formatTime(durationMs));

        updatePlayButton();
        updateEndingTime();
        updateNextTitleVisibility();
    }

    /**
     * The player timeline may start earlier than what is allowed to watch (sabr live streams use
     * the absolute stream time). The bar and its labels start at this offset of the player timeline.
     */
    private long getTimelineOffsetMs() {
        return mExoPlayerController.isSeekBlocked() ? 0 : mExoPlayerController.getLiveStartMs();
    }

    /** Length of the part of the player timeline that the bar shows. */
    private long getTimelineDurationMs() {
        return Math.max(getDurationMs() - getTimelineOffsetMs(), 0);
    }

    private static int toProgress(long timelinePositionMs, long timelineDurationMs) {
        return timelineDurationMs > 0
                ? (int) clampLong(timelinePositionMs * SEEK_BAR_MAX / timelineDurationMs, 0, SEEK_BAR_MAX) : 0;
    }

    /** @return the player position for the bar progress */
    private long progressToPositionMs(int progress) {
        return getTimelineOffsetMs() + getTimelineDurationMs() * progress / SEEK_BAR_MAX;
    }

    private static String formatTime(long timeMs) {
        if (timeMs < 0) {
            timeMs = 0;
        }

        long totalSec = timeMs / 1_000;
        long seconds = totalSec % 60;
        long minutes = (totalSec / 60) % 60;
        long hours = totalSec / 3_600;

        return hours > 0
                ? String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
                : String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    // --------------------------------------------------------- gestures

    @Override
    public void onTap() {
        // Reset common's ui timers (the same trick TV's applyTickle does)
        mPlaybackPresenter.onKeyDown(-1);

        showOverlay(!mIsOverlayShown);
    }

    @Override
    public void onVolumeDelta(float delta) {
        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        if (audioManager == null) {
            return;
        }

        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

        if (mDragVolume < 0) {
            mDragVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        }

        mDragVolume = clamp(mDragVolume + delta * max, 0, max);

        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(mDragVolume), 0);
        } catch (SecurityException e) {
            // Do not disturb mode
            return;
        }

        showIndicator(R.drawable.playback_ic_volume, percent(mDragVolume / max));
    }

    @Override
    public void onBrightnessDelta(float delta) {
        WindowManager.LayoutParams params = getWindow().getAttributes();

        float current = params.screenBrightness;

        if (current < 0) { // BRIGHTNESS_OVERRIDE_NONE: take the system value as a start
            current = getSystemBrightness();
        }

        float brightness = clamp(current + delta, 0.01f, 1f);
        params.screenBrightness = brightness;
        getWindow().setAttributes(params);

        showIndicator(R.drawable.playback_ic_brightness, percent(brightness));
    }

    private float getSystemBrightness() {
        try {
            int value = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            return value / 255f;
        } catch (Exception e) {
            return 0.5f;
        }
    }

    @Override
    public void onSeekStart() {
        if (mExoPlayerController.isSeekBlocked()) {
            return; // live stream without rewind
        }

        mSeekAnchorMs = getPositionMs();
        mSeekTargetMs = mSeekAnchorMs;
        // Stop the periodic updater from overwriting the preview position
        mIsScrubbing = true;
    }

    @Override
    public void onSeekDelta(float totalDelta) {
        long offsetMs = getTimelineOffsetMs();
        long durationMs = getTimelineDurationMs();

        if (durationMs <= 0 || mSeekAnchorMs < 0) {
            return;
        }

        // A full-width swipe covers SEEK_SWIPE_FRACTION of the video, capped so that very long
        // videos stay controllable and very short ones don't jump wildly
        long spanMs = Math.min((long) (durationMs * SEEK_SWIPE_FRACTION), MAX_SEEK_SWIPE_MS);
        mSeekTargetMs = clampLong(mSeekAnchorMs + (long) (totalDelta * spanMs), offsetMs, offsetMs + durationMs);

        long diffMs = mSeekTargetMs - mSeekAnchorMs;
        String label = String.format(Locale.US, "%s  [%s%s]",
                formatTime(mSeekTargetMs - offsetMs), diffMs >= 0 ? "+" : "-", formatTime(Math.abs(diffMs)));

        showIndicator(diffMs >= 0 ? R.drawable.playback_ic_next : R.drawable.playback_ic_prev, label);

        // Move the scrubber and the clock along so the controls agree with the preview
        if (mSeekBar != null) {
            mSeekBar.setProgress(toProgress(mSeekTargetMs - offsetMs, durationMs));
        }

        if (mPositionLabel != null) {
            mPositionLabel.setText(formatTime(mSeekTargetMs - offsetMs));
        }
    }

    /**
     * Pinch out fills the screen (crops the sides/top of the frame), pinch in fits the whole
     * frame inside the screen. Persisted through PlayerData like the TV zoom setting, so the
     * choice survives to the next video.
     */
    @Override
    public void onZoomChanged(boolean fillScreen) {
        int mode = fillScreen ? PlayerConstants.RESIZE_MODE_FIT_BOTH : PlayerConstants.RESIZE_MODE_DEFAULT;

        setResizeMode(mode);
        getPlayerData().setResizeMode(mode);

        showIndicator(fillScreen ? R.drawable.playback_ic_fullscreen : R.drawable.playback_ic_fullscreen_exit,
                getString(fillScreen ? R.string.playback_zoom_fill : R.string.playback_zoom_fit));

        mHandler.removeCallbacks(mHideIndicator);
        mHandler.postDelayed(mHideIndicator, INDICATOR_HIDE_DELAY_MS);
    }

    @Override
    public void onDragEnd() {
        mDragVolume = -1;

        // Commit the scrub only now: seeking on every touch move stutters playback
        if (mSeekAnchorMs >= 0) {
            if (mSeekTargetMs != mSeekAnchorMs) {
                setPositionMs(mSeekTargetMs);
            }

            mSeekAnchorMs = -1;
            mIsScrubbing = false;
        }

        hideIndicator();
    }

    @Override
    public void onSpeedBoostStart() {
        if (mPlayer == null || mSpeedBoosted) {
            return;
        }

        float speed = mExoPlayerController.getSpeed();
        mSavedSpeed = speed > 0 ? speed : 1f;
        mSpeedBoosted = true;

        // Bypass setSpeed(): the boost is temporary and must not be persisted or reported
        mExoPlayerController.setSpeed(SPEED_BOOST);

        showIndicator(R.drawable.playback_ic_speed, getString(R.string.playback_speed_boost));
    }

    @Override
    public void onSpeedBoostEnd() {
        if (!mSpeedBoosted) {
            return;
        }

        mSpeedBoosted = false;

        if (mPlayer != null) {
            mExoPlayerController.setSpeed(mSavedSpeed);
        }

        hideIndicator();
    }

    @Override
    public boolean isDragEnabled() {
        // Volume/brightness swipes are fullscreen-only (in portrait the panel owns the drag)
        return mIsLandscape && !isInPIPMode();
    }

    @Override
    public boolean isGestureAllowedAt(float playerX, float playerY) {
        if (!mIsOverlayShown) {
            return true;
        }

        // Don't fight with the visible controls
        return !isInside(mTopBar, playerX, playerY)
                && !isInside(mCenterBar, playerX, playerY)
                && !isInside(mBottomBar, playerX, playerY);
    }

    private static boolean isInside(View view, float x, float y) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return false;
        }

        return x >= view.getLeft() && x <= view.getRight() && y >= view.getTop() && y <= view.getBottom();
    }

    private void showIndicator(int iconResId, String text) {
        mIndicatorIcon.setImageResource(iconResId);
        mIndicatorText.setText(text);
        mIndicator.setVisibility(View.VISIBLE);
    }

    private void hideIndicator() {
        mIndicator.setVisibility(View.GONE);
    }

    private static String percent(float value) {
        return Math.round(value * 100) + "%";
    }

    private static long clampLong(long value, long min, long max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static float clamp(float value, float min, float max) {
        if (value < min) {
            return min;
        }

        return value > max ? max : value;
    }

    // ------------------------------------------- VideoGroupAdapter.Listener

    @Override
    public void onVideoClicked(Video item) {
        mPlaybackPresenter.onSuggestionItemClicked(item);
    }

    @Override
    public void onVideoLongClicked(Video item) {
        mPlaybackPresenter.onSuggestionItemLongClicked(item);
    }

    @Override
    public void onScrollEnd(Video item) {
        mPlaybackPresenter.onScrollEnd(item);
    }

    // ------------------------------------------------- PlayerView (engine)

    /**
     * Quality label produced by the engine (e.g. "1080/30/AV1/1.15x"). The pill shows just the
     * resolution ("1080p"); the full label becomes its tooltip/description.
     */
    @Override
    public void setQualityInfo(String info) {
        if (mQualityChip != null) {
            CharSequence label = TextUtils.isEmpty(info) ? getString(R.string.playback_quality) : info;
            mQualityChip.setContentDescription(label);
            mQualityChip.setText(getShortQualityLabel(info));
            TooltipCompat.setTooltipText(mQualityChip, label);
        }
    }

    private String getShortQualityLabel(String info) {
        String resolution = TextUtils.isEmpty(info) ? "" : info.split("[/ ]", 2)[0];

        if (resolution.matches("\\d+")) {
            return resolution + "p";
        }

        return TextUtils.isEmpty(resolution) ? getString(R.string.playback_quality) : resolution;
    }

    // ------------------------------------------------------------ PlayerUI

    @Override
    public void updateSuggestions(VideoGroup group) {
        if (group == null) {
            return;
        }

        mSuggestionsAdapter.update(group);

        trackSuggestionGroup(group);
    }

    @Override
    public void removeSuggestions(VideoGroup group) {
        if (group == null) {
            return;
        }

        // The caller builds a fresh group holding the videos to drop; the shared adapter
        // dispatches on the action, so state it explicitly.
        group.setAction(VideoGroup.ACTION_REMOVE);
        mSuggestionsAdapter.update(group);
    }

    @Override
    public int getSuggestionsIndex(VideoGroup group) {
        return group != null ? indexOfSuggestionGroup(group.getId()) : -1;
    }

    @Override
    public VideoGroup getSuggestionsByIndex(int index) {
        return index >= 0 && index < mSuggestionGroups.size() ? mSuggestionGroups.get(index) : null;
    }

    @Override
    public void focusSuggestedItem(int index) {
        // TV-only: moves DPAD focus inside a suggestions row. Phones have no card focus.
    }

    @Override
    public void focusSuggestedItem(Video video) {
        // Phone take on the TV card focus: the current video (e.g. the playing song of a mix) becomes
        // the first card of its row, the earlier ones stay reachable to the left.
        if (mSuggestionsAdapter == null || video == null || video.getGroup() == null) {
            return;
        }

        mSuggestionsAdapter.scrollToVideo(video.getGroup().getId(), video);
    }

    @Override
    public void resetSuggestedPosition() {
        if (mSuggestionsView != null) {
            mSuggestionsView.scrollToPosition(0);
        }
    }

    @Override
    public boolean isSuggestionsEmpty() {
        return mSuggestionsAdapter == null || mSuggestionsAdapter.isEmpty();
    }

    @Override
    public void clearSuggestions() {
        if (mSuggestionsAdapter != null) {
            mSuggestionsAdapter.clear();
        }

        mSuggestionGroups.clear();
    }

    private void trackSuggestionGroup(VideoGroup group) {
        int action = group.getAction();

        if (action == VideoGroup.ACTION_REPLACE && group.getPosition() == -1) {
            mSuggestionGroups.clear();
            return;
        }

        if (action == VideoGroup.ACTION_REMOVE || action == VideoGroup.ACTION_REMOVE_AUTHOR
                || action == VideoGroup.ACTION_SYNC || group.isEmpty()) {
            return;
        }

        int index = indexOfSuggestionGroup(group.getId());

        if (index != -1) {
            mSuggestionGroups.set(index, group);
            return;
        }

        int position = group.getPosition();

        if (position < 0 || position > mSuggestionGroups.size()) {
            mSuggestionGroups.add(group);
        } else {
            mSuggestionGroups.add(position, group);
        }
    }

    private int indexOfSuggestionGroup(int groupId) {
        for (int i = 0; i < mSuggestionGroups.size(); i++) {
            if (mSuggestionGroups.get(i).getId() == groupId) {
                return i;
            }
        }

        return -1;
    }

    @Override
    public void showOverlay(boolean show) {
        if (show && isInPIPMode()) {
            return; // the UI can't be displayed inside the PIP window
        }

        if (!show && mIsScrubbing) {
            return; // never hide the controls while the user drags the seek bar
        }

        boolean changed = mIsOverlayShown != show;
        mIsOverlayShown = show;
        mOverlay.setVisibility(show ? View.VISIBLE : View.GONE);

        if (show) {
            updateProgress();
            mHandler.removeCallbacks(mUpdateProgress);
            mHandler.post(mUpdateProgress);
            scheduleAutoHide();
        } else {
            mHandler.removeCallbacks(mUpdateProgress);
            cancelAutoHide();
        }

        if (changed) {
            mPlaybackPresenter.onControlsShown(show);
        }
    }

    @Override
    public boolean isOverlayShown() {
        return mIsOverlayShown;
    }

    @Override
    public void showSuggestions(boolean show) {
        // In portrait the suggestions list is always on screen below the video; in fullscreen
        // it's hidden. All this can do is bring the controls up and scroll the list to the top.
        showOverlay(show);

        if (show) {
            resetSuggestedPosition();
        }
    }

    @Override
    public boolean isSuggestionsShown() {
        // On TV this means "the user left the controls and is browsing the suggestions row",
        // which makes SuggestionsController SKIP reloading them (see appendSuggestions()).
        // The phone panel is always visible, so answering true would break suggestions entirely.
        return false;
    }

    @Override
    public void showControls(boolean show) {
        showOverlay(show);
    }

    @Override
    public boolean isControlsShown() {
        return mIsOverlayShown;
    }

    @Override
    public int getButtonState(int buttonId) {
        Integer state = mButtonStates.get(buttonId);

        return state != null ? state : BUTTON_OFF;
    }

    @Override
    public void setButtonState(int buttonId, int buttonState) {
        mButtonStates.put(buttonId, buttonState);

        List<View> views = mButtonViews.get(buttonId);

        if (views == null) {
            return; // an id with no control on this UI (overflow-only action): silently stored
        }

        for (View view : views) {
            applyButtonStyle(view, buttonState);
        }
    }

    /**
     * ON (or any non-zero mode, e.g. the repeat modes) is accented, DISABLED is dimmed.
     */
    /**
     * The panel under the video follows the phone theme, the controls over the video are always on dark
     */
    private boolean isInPanel(View view) {
        for (Object parent = view.getParent(); parent instanceof View; parent = ((View) parent).getParent()) {
            if (parent == mPanel) {
                return true;
            }
        }

        return false;
    }

    private void applyButtonStyle(View view, int buttonState) {
        if (buttonState == BUTTON_DISABLED) {
            view.setEnabled(false);
            view.setAlpha(0.4f);
            return;
        }

        view.setEnabled(true);
        view.setAlpha(1f);

        if (view instanceof MaterialButton && isInPanel(view)) {
            applyPillStyle((MaterialButton) view, buttonState != BUTTON_OFF);
            return;
        }

        int offColor = isInPanel(view) ? R.color.playback_panel_text : R.color.playback_control;
        int color = androidx.core.content.ContextCompat.getColor(this,
                buttonState == BUTTON_OFF ? offColor : R.color.playback_accent);

        if (view instanceof MaterialButton) {
            MaterialButton button = (MaterialButton) view;
            button.setIconTint(android.content.res.ColorStateList.valueOf(color));
            button.setTextColor(color);
        } else if (view instanceof ImageView) {
            ((ImageView) view).setColorFilter(color);
        }
    }

    /**
     * Tonal pills under the video: ON switches the pill to the active container instead of
     * tinting the icon. Subscribe is the inverse: filled red until subscribed, then tonal.
     */
    private void applyPillStyle(MaterialButton button, boolean isOn) {
        int background;
        int foreground;

        if (button.getId() == R.id.playback_chip_subscribe) {
            background = isOn ? R.color.shared_surface_container_high : R.color.shared_primary;
            foreground = isOn ? R.color.shared_on_surface : R.color.shared_on_primary;
            button.setText(isOn ? R.string.playback_subscribed : R.string.action_subscribe);
        } else {
            // The like/dislike halves sit on the group's pill and stay transparent when off
            boolean isHalf = button.getParent() instanceof View && ((View) button.getParent()).getId() == R.id.playback_chip_rating;
            background = isOn ? R.color.shared_active_container
                    : isHalf ? android.R.color.transparent : R.color.shared_surface_container_high;
            foreground = isOn ? R.color.shared_on_active_container : R.color.shared_on_surface;
        }

        int foregroundColor = androidx.core.content.ContextCompat.getColor(this, foreground);
        button.setBackgroundTintList(androidx.core.content.ContextCompat.getColorStateList(this, background));
        button.setIconTint(android.content.res.ColorStateList.valueOf(foregroundColor));
        button.setTextColor(foregroundColor);
    }

    @Override
    public void setChannelIcon(String iconUrl) {
        if (mChannelIcon == null) {
            return;
        }

        if (TextUtils.isEmpty(iconUrl)) {
            mChannelIcon.setImageDrawable(null);
            return;
        }

        if (isFinishing() || isDestroyed()) {
            return;
        }

        Glide.with(this)
                .load(iconUrl)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.drawable.playback_channel_placeholder)
                .error(R.drawable.playback_channel_placeholder)
                .into(mChannelIcon);
    }

    @Override
    public void setSeekPreviewTitle(String title) {
        if (mSeekPreviewLabel == null) {
            return;
        }

        mSeekPreviewLabel.setText(title);
        mSeekPreviewLabel.setVisibility(TextUtils.isEmpty(title) ? View.GONE : View.VISIBLE);
    }

    @Override
    public void setNextTitle(Video nextVideo) {
        if (mNextTitleLabel == null) {
            return;
        }

        if (nextVideo == null || nextVideo.getTitle() == null) {
            mNextTitleLabel.setText(null);
            updateNextTitleVisibility();
            return;
        }

        String info = nextVideo.getAuthor() != null
                ? nextVideo.getTitle() + " " + Video.TERTIARY_TEXT_DELIM + " " + nextVideo.getAuthor()
                : nextVideo.getTitle();

        mNextTitleLabel.setText(getString(R.string.playback_next_format, info));
        updateNextTitleVisibility();
    }

    /**
     * "Next: ..." only near the end, in the last {@link #NEXT_TITLE_LEAD_MS}, when it's about to
     * play. Not on live streams (no end). Checked again with every progress update while the
     * controls are shown.
     */
    private void updateNextTitleVisibility() {
        if (mNextTitleLabel == null) {
            return;
        }

        Video video = mPlaybackPresenter != null ? mPlaybackPresenter.getVideo() : null;

        if (TextUtils.isEmpty(mNextTitleLabel.getText()) || video == null || video.isLive || mExoPlayerController == null) {
            mNextTitleLabel.setVisibility(View.GONE);
            return;
        }

        long durationMs = getTimelineDurationMs();
        long remainingMs = durationMs - Math.max(getPositionMs() - getTimelineOffsetMs(), 0);

        boolean show = durationMs > 0 && remainingMs <= NEXT_TITLE_LEAD_MS;

        mNextTitleLabel.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    @Override
    public void showDebugInfo(boolean show) {
        // v1: no debug overlay on the phone UI. common's DebugInfoManager needs a dedicated
        // ViewGroup; wire it here when the stats screen is designed.
    }

    @Override
    public void showSubtitles(boolean show) {
        createSubtitleManager();

        if (mSubtitleManager != null) {
            mSubtitleManager.show(show);
        }
    }

    @Override
    public void loadStoryboard() {
        // v1: no seek-preview thumbnails (TV uses Leanback's StoryboardSeekDataProvider).
    }

    @Override
    public void setTitle(String title) {
        if (mOverlayTitle != null) {
            mOverlayTitle.setText(title);
        }

        if (mPanelTitle != null) {
            mPanelTitle.setText(title);
        }
    }

    @Override
    public void showProgressBar(boolean show) {
        // May be called off the main thread (same as on TV)
        runOnUiThread(() -> {
            if (mProgressBar == null) {
                return;
            }

            // Fix interrupted progress: suggestions finish loading mid-buffer and hide the spinner
            // while the video is still stalled. Defer the hide instead of dropping it — these calls
            // are one-shot, so a swallowed hide would leave the spinner up for the whole video.
            if (!show && isPlayerBuffering()) {
                mProgressHidePending = true;
                return;
            }

            mProgressHidePending = false;
            mProgressBar.setVisibility(show ? View.VISIBLE : View.GONE);
        });
    }

    /**
     * Only STATE_BUFFERING counts as stalled. Don't fold isLoading() in here: ExoPlayer reports
     * loading whenever it tops the buffer up, which is most of a normal playback.
     */
    private boolean isPlayerBuffering() {
        return mExoPlayerController != null && mExoPlayerController.isBuffering();
    }

    @Override
    public void setSeekBarSegments(List<SeekBarSegment> segments) {
        if (mSeekBar != null) {
            mSeekBar.setSegments(segments);
        }
    }

    @Override
    public void updateEndingTime() {
        if (mEndingTimeLabel == null || mEndingTimeLabel.getVisibility() != View.VISIBLE) {
            return;
        }

        Video video = getVideo();
        long remainingMs = 0;

        if (video != null && !video.isLive) {
            remainingMs = getDurationMs() - getPositionMs();

            float speed = getSpeed();
            if (speed > 0) {
                remainingMs = (long) (remainingMs / speed);
            }

            if (remainingMs < 0) {
                remainingMs = 0;
            }
        }

        mEndingTimeLabel.setText(remainingMs > 0
                ? String.format("%s %s", Helpers.HOURGLASS, DateHelper.toShortTime(System.currentTimeMillis() + remainingMs))
                : null);
    }

    @Override
    public void setChatReceiver(ChatReceiver chatReceiver) {
        // v1: live chat isn't part of the phone player yet.
    }

    @Override
    public void setVideoDetails(String description, String commentsKey) {
        if (mPlayerSession != null) {
            mPlayerSession.updateMetadata();
        }

        // Metadata is delivered on the main thread, but so is every other UI call here
        runOnUiThread(() -> applyVideoDetails(description, commentsKey));
    }

    private void applyVideoDetails(String description, String commentsKey) {
        // The like count comes with the same metadata
        updateLikeCount(getVideo());

        if (mDescriptionCard == null) {
            return;
        }

        Video video = getVideo();
        String videoId = video != null ? video.videoId : null;

        if (!Helpers.equals(mDetailsVideoId, videoId)) {
            // Late callback from the video before this one: its sheet content is stale
            closeDetails();
            mDetailsVideoId = videoId;
        }

        // The description also arrives with the format info, which can beat the metadata
        mDescription = !TextUtils.isEmpty(description) ? description
                : video != null ? video.description : null;
        mCommentsKey = commentsKey;

        boolean hasDescription = !TextUtils.isEmpty(mDescription);
        // The teaser is two lines tall: paragraph breaks would waste both of them
        mDescriptionPreview.setText(hasDescription ? mDescription.replace('\n', ' ') : null);
        mDescriptionCard.setVisibility(hasDescription ? View.VISIBLE : View.GONE);
        mDescriptionDivider.setVisibility(hasDescription ? View.VISIBLE : View.GONE);

        boolean hasComments = mCommentsKey != null;
        mCommentsCard.setVisibility(hasComments ? View.VISIBLE : View.GONE);
        mCommentsDivider.setVisibility(hasComments ? View.VISIBLE : View.GONE);

        // Comes with the same metadata as the comments key
        String commentCount = hasComments && video != null ? video.commentCount : null;
        mCommentsCount.setText(commentCount);
        mCommentsCount.setVisibility(TextUtils.isEmpty(commentCount) ? View.GONE : View.VISIBLE);

        if (mDetailsMode == DETAILS_DESCRIPTION) {
            mDetailsDescription.setText(mDescription);
        }
    }

    // -------------------------------------------------------- PlayerManager

    @Override
    public void setVideo(Video item) {
        mExoPlayerController.setVideo(item);

        if (item == null) {
            return;
        }

        if (!Helpers.equals(mDetailsVideoId, item.videoId)) {
            // Hide the previous video's description/comments right away; the new ones
            // arrive with its metadata (see setVideoDetails)
            resetVideoDetails();
        }

        setTitle(item.getTitleFull() != null ? item.getTitleFull() : item.getTitle());

        if (mPanelSecondTitle != null) {
            CharSequence secondTitle = item.getSecondTitleFull();
            mPanelSecondTitle.setText(secondTitle);
            mPanelSecondTitle.setVisibility(TextUtils.isEmpty(secondTitle) ? View.GONE : View.VISIBLE);
        }

        if (mChannelName != null) {
            mChannelName.setText(item.getAuthor());
        }

        updateLikeCount(item);
    }

    /**
     * The like half of the rating pill shows the count once the metadata has it.
     */
    private void updateLikeCount(Video item) {
        MaterialButton likeButton = findViewById(R.id.playback_chip_like);

        if (likeButton == null) {
            return;
        }

        String likeCount = item != null ? item.likeCount : null;
        likeButton.setText(likeCount);
        likeButton.setIconPadding(TextUtils.isEmpty(likeCount) ? 0 : (int) (8 * getResources().getDisplayMetrics().density));
    }

    @Override
    public Video getVideo() {
        return mExoPlayerController != null ? mExoPlayerController.getVideo() : null;
    }

    @Override
    public void showBackground(String url) {
        if (mBackgroundView == null) {
            return;
        }

        if (TextUtils.isEmpty(url) || isFinishing() || isDestroyed()) {
            return;
        }

        mBackgroundView.setVisibility(View.VISIBLE);
        Glide.with(this).load(url).into(mBackgroundView);
    }

    @Override
    public void showBackgroundColor(int colorResId) {
        if (mBackgroundView == null) {
            return;
        }

        Glide.with(this).clear(mBackgroundView);
        mBackgroundView.setImageDrawable(null);
        mBackgroundView.setVisibility(View.GONE);

        try {
            mRoot.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, colorResId));
        } catch (Exception e) {
            // Resource may come from another module's R: fall back to plain black
            mRoot.setBackgroundColor(0xFF000000);
        }
    }

    @Override
    public void resetPlayerState() {
        mExoPlayerController.resetPlayerState();

        setSeekBarSegments(null);
        setSeekPreviewTitle(null);
        setNextTitle(null);
    }

    @Override
    public boolean isEmbed() {
        return false;
    }

    @Override
    public boolean isEmbedMuted() {
        return false;
    }

    // ---------------------------------------------------------- PlayerEngine

    @Override
    public void openSabr(MediaItemFormatInfo formatInfo) {
        mFormatInfo = formatInfo;
        mExoPlayerController.openSabr(formatInfo);
    }

    @Override
    public boolean refreshSabr(MediaItemFormatInfo formatInfo) {
        boolean refreshed = mExoPlayerController != null && mExoPlayerController.refreshSabr(formatInfo);

        if (refreshed) {
            // The same video with newer links: the subtitle list reads them from here
            mFormatInfo = formatInfo;
        }

        return refreshed;
    }

    @Override
    public void openDash(MediaItemFormatInfo formatInfo) {
        mFormatInfo = formatInfo;
        mExoPlayerController.openDash(formatInfo);
    }

    @Override
    public void openDash(InputStream dashManifest) {
        mFormatInfo = null;
        mExoPlayerController.openDash(dashManifest);
    }

    @Override
    public void openDashUrl(String dashManifestUrl) {
        mFormatInfo = null;
        mExoPlayerController.openDashUrl(dashManifestUrl);
    }

    @Override
    public void openHlsUrl(String hlsPlaylistUrl) {
        mFormatInfo = null;
        mExoPlayerController.openHlsUrl(hlsPlaylistUrl);
    }

    @Override
    public void openUrlList(List<String> urlList) {
        mFormatInfo = null;
        mExoPlayerController.openUrlList(urlList);
    }

    @Override
    public void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl) {
        mFormatInfo = formatInfo;
        mExoPlayerController.openMerged(formatInfo, hlsPlaylistUrl);
    }

    @Override
    public void openMerged(InputStream dashManifest, String hlsPlaylistUrl) {
        mFormatInfo = null;
        mExoPlayerController.openMerged(dashManifest, hlsPlaylistUrl);
    }

    @Override
    public int getProtocol() {
        return mExoPlayerController.getProtocol();
    }

    @Override
    public long getPositionMs() {
        return mExoPlayerController.getPositionMs();
    }

    @Override
    public void setPositionMs(long positionMs) {
        mExoPlayerController.setPositionMs(positionMs);
    }

    @Override
    public long getDurationMs() {
        // The controller resolves the live stream length itself (sabr live edge or the video fallback)
        return mExoPlayerController.getDurationMs();
    }

    @Override
    public long getBufferedPositionMs() {
        return mExoPlayerController.getBufferedPositionMs();
    }

    @Override
    public void setPlayWhenReady(boolean play) {
        mExoPlayerController.setPlayWhenReady(play);
    }

    @Override
    public boolean getPlayWhenReady() {
        return mExoPlayerController.getPlayWhenReady();
    }

    @Override
    public boolean isPlaying() {
        return mExoPlayerController.isPlaying();
    }

    @Override
    public boolean isLoading() {
        return mExoPlayerController.isLoading();
    }

    @Override
    public List<FormatItem> getVideoFormats() {
        return mExoPlayerController.getVideoFormats();
    }

    @Override
    public List<FormatItem> getAudioFormats() {
        return mExoPlayerController.getAudioFormats();
    }

    @Override
    public List<FormatItem> getSubtitleFormats() {
        return mExoPlayerController.getSubtitleFormats();
    }

    @Override
    public void setFormat(FormatItem option) {
        mExoPlayerController.selectFormat(option);
    }

    @Override
    public FormatItem getVideoFormat() {
        return mExoPlayerController.getVideoFormat();
    }

    @Override
    public FormatItem getAudioFormat() {
        return mExoPlayerController.getAudioFormat();
    }

    @Override
    public FormatItem getSubtitleFormat() {
        return mExoPlayerController.getSubtitleFormat();
    }

    @Override
    public boolean isEngineInitialized() {
        return mPlayer != null;
    }

    @Override
    public void restartEngine() {
        if (isFinishing() || isDestroyed()) {
            Log.e(TAG, "Can't restart engine. The player activity is being destroyed.");
            return;
        }

        releasePlayer();
        initializePlayer();
    }

    @Override
    public void reloadPlayback() {
        if (mPlayer != null) {
            mPlaybackPresenter.onEngineReleased();
            mPlaybackPresenter.onEngineInitialized();
        }
    }

    @Override
    public void blockEngine(boolean block) {
        mIsEngineBlocked = block;
    }

    @Override
    public boolean isEngineBlocked() {
        return mIsEngineBlocked;
    }

    @Override
    public boolean isInPIPMode() {
        return VERSION.SDK_INT >= 24 && isInPictureInPictureMode();
    }

    @Override
    public boolean containsMedia() {
        return mExoPlayerController.containsMedia();
    }

    @Override
    public Throwable getUnthrownError() {
        return mExoPlayerController.getUnthrownError();
    }

    @Override
    public void setSpeed(float speed) {
        mExoPlayerController.setSpeed(speed);
        // NOTE: the real speed isn't applied immediately, so use the supplied value
        setButtonState(BUTTON_SPEED, speed != 1.0f ? BUTTON_ON : BUTTON_OFF);
    }

    @Override
    public float getSpeed() {
        return mExoPlayerController.getSpeed();
    }

    @Override
    public void setPitch(float pitch) {
        mExoPlayerController.setPitch(pitch);
    }

    @Override
    public float getPitch() {
        return mExoPlayerController.getPitch();
    }

    @Override
    public void setVolume(float volume) {
        mExoPlayerController.setVolume(volume);
    }

    @Override
    public float getVolume() {
        return mExoPlayerController.getVolume();
    }

    @Override
    public void setResizeMode(int mode) {
        mPlayerView.setResizeMode(mode);
    }

    @Override
    public int getResizeMode() {
        return mPlayerView.getResizeMode();
    }

    @Override
    public void setZoomPercents(int percents) {
        mZoomPercents = percents > 0 ? percents : 100;

        applyVideoTransform();
    }

    @Override
    public void setAspectRatio(float ratio) {
        AspectRatioFrameLayout contentFrame = getContentFrame();

        if (contentFrame != null && ratio > 0) {
            // NOTE: overwritten by the engine on the next video size change (2.10 has no
            // dedicated 'user aspect ratio' hook on PlayerView)
            contentFrame.setAspectRatio(ratio);
        }
    }

    @Override
    public void setRotationAngle(int angle) {
        mRotationAngle = angle;

        applyVideoTransform();
    }

    @Override
    public void setVideoFlipEnabled(boolean enabled) {
        mFlipEnabled = enabled;

        applyVideoTransform();
    }

    @Override
    public void setVideoGravity(int gravity) {
        AspectRatioFrameLayout contentFrame = getContentFrame();

        if (contentFrame == null) {
            return;
        }

        ViewGroup.LayoutParams params = contentFrame.getLayoutParams();

        if (params instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) params).gravity = gravity != 0 ? gravity : Gravity.CENTER;
            contentFrame.setLayoutParams(params);
        }
    }

    /** Zoom + flip + rotation are applied together to the video surface. */
    private void applyVideoTransform() {
        if (mPlayerView == null) {
            return;
        }

        float scale = mZoomPercents / 100f;

        mPlayerView.setScaleX(mFlipEnabled ? -scale : scale);
        mPlayerView.setScaleY(scale);
        mPlayerView.setRotation(mRotationAngle);
    }

    private AspectRatioFrameLayout getContentFrame() {
        View view = mPlayerView != null
                ? mPlayerView.findViewById(com.google.android.exoplayer2.ui.R.id.exo_content_frame) : null;

        return view instanceof AspectRatioFrameLayout ? (AspectRatioFrameLayout) view : null;
    }
}
