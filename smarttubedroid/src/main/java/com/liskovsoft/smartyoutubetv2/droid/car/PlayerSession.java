package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.ControlDispatcher;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector;
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector.PlaybackPreparer;
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector.QueueNavigator;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

/**
 * Connects a player to the {@link SharedMediaSession}: what's playing, the play/pause, seek and
 * previous/next commands (notification, lock screen, headset, car) and starting another video from
 * the car's lists.
 */
public class PlayerSession {
    private final Context mContext;
    private PlaybackView mView;
    private final MediaSessionCompat mSession;
    private MediaSessionConnector mConnector;

    public PlayerSession(Context context, Player player, PlaybackView view) {
        mContext = context.getApplicationContext();
        mView = view;
        mSession = SharedMediaSession.attachPlayer(mContext, this);

        boolean disableNotifications = PlayerTweaksData.instance(mContext).isPlaybackNotificationsDisabled();
        mSession.setActive(!disableNotifications || SharedMediaSession.isCarAttached());
        mConnector = new MediaSessionConnector(mSession);

        mConnector.setMediaMetadataProvider(p -> createMetadata()); // before the player, or it starts with no title

        try {
            mConnector.setPlayer(player);
        } catch (NoSuchMethodError e) {
            // Android 9, Sony: No virtual method setState(IJFJ) in PlaybackState$Builder
            return;
        }

        mConnector.setQueueNavigator(new Navigator());
        mConnector.setPlaybackPreparer(new Preparer());
    }

    public MediaSessionCompat.Token getToken() {
        return mSession.getSessionToken();
    }

    /** The player moved to another screen */
    public void setView(PlaybackView view) {
        mView = view;
        updateMetadata();
    }

    public void setControlDispatcher(ControlDispatcher dispatcher) {
        mConnector.setControlDispatcher(dispatcher);
    }

    /**
     * A video opened by its id alone (a link, the last one played) gets its title later
     */
    public void updateMetadata() {
        if (mConnector != null) {
            mConnector.invalidateMediaSessionMetadata();
        }
    }

    public void setError(@Nullable String message) {
        if (mConnector != null) {
            mConnector.setCustomErrorMessage(message);
        }
    }

    public void release() {
        if (mConnector != null) {
            mConnector.setPlayer(null);
            mConnector.setMediaMetadataProvider(null);
            mConnector.setQueueNavigator(null);
            mConnector = null;
        }

        SharedMediaSession.detachPlayer(this);
    }

    private MediaMetadataCompat createMetadata() {
        Video video = mView.getVideo();

        return video != null ? createMetadata(mContext, video, mView.getDurationMs()) : null;
    }

    static MediaMetadataCompat createMetadata(Context context, Video video, long durationMs) {
        MediaMetadataCompat.Builder builder = new MediaMetadataCompat.Builder();

        builder.putString(MediaMetadataCompat.METADATA_KEY_TITLE, video.getTitleFull());
        builder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, video.getTitleFull());
        builder.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, video.getAuthor());
        // The car's second line: just the channel, no views and dates to read while driving
        builder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE,
                video.getAuthor() != null ? video.getAuthor() : Helpers.toString(video.getSecondTitleFull()));
        builder.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs);

        // The car only loads pictures from the phone itself (content://), never from the web
        Uri art = CarArtProvider.getPlayerArt(context, video);
        builder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, art != null ? art.toString() : video.getCardImageUrl());

        return builder.build();
    }

    private final class Navigator implements QueueNavigator {
        @Override
        public long getSupportedQueueNavigatorActions(Player player) {
            return PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS | PlaybackStateCompat.ACTION_SKIP_TO_NEXT;
        }

        @Override
        public void onTimelineChanged(Player player) {
            // NOP: the queue lives in common's Playlist, not in the exo timeline
        }

        @Override
        public void onCurrentWindowIndexChanged(Player player) {
            // NOP
        }

        @Override
        public long getActiveQueueItemId(@Nullable Player player) {
            return 0;
        }

        @Override
        public void onSkipToPrevious(Player player, ControlDispatcher controlDispatcher) {
            PlaybackPresenter.instance(mContext).onPreviousClicked();
        }

        @Override
        public void onSkipToQueueItem(Player player, ControlDispatcher controlDispatcher, long id) {
            // NOP
        }

        @Override
        public void onSkipToNext(Player player, ControlDispatcher controlDispatcher) {
            PlaybackPresenter.instance(mContext).onNextClicked();
        }

        @Override
        public boolean onCommand(Player player, ControlDispatcher controlDispatcher, String command,
                                 Bundle extras, ResultReceiver cb) {
            return false;
        }
    }

    /**
     * Another video picked in the car (its lists or by voice) while this player runs
     */
    private final class Preparer implements PlaybackPreparer {
        @Override
        public long getSupportedPrepareActions() {
            return PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH;
        }

        @Override
        public void onPrepare(boolean playWhenReady) {
            // NOP
        }

        @Override
        public void onPrepareFromMediaId(String mediaId, boolean playWhenReady, Bundle extras) {
            CarPlayback.instance(mContext).playFromMediaId(mediaId);
        }

        @Override
        public void onPrepareFromSearch(String query, boolean playWhenReady, Bundle extras) {
            CarPlayback.instance(mContext).playFromSearch(query);
        }

        @Override
        public void onPrepareFromUri(Uri uri, boolean playWhenReady, Bundle extras) {
            // NOP
        }

        @Override
        public boolean onCommand(Player player, ControlDispatcher controlDispatcher, String command,
                                 Bundle extras, ResultReceiver cb) {
            return false;
        }
    }
}
