package com.liskovsoft.smartyoutubetv2.droid.car;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;

/**
 * A player that goes on playing while it moves from the car to the video screen or back, with everything
 * that belongs to it. Started anew instead, the sound would break off and load again.
 */
public final class RunningPlayer {
    public final SimpleExoPlayer player;
    public final ExoPlayerInitializer initializer;
    public final ExoPlayerController controller;
    public final PlayerSession session;
    public final Video video;
    /** Its subtitles */
    @Nullable public final MediaItemFormatInfo formatInfo;
    public final DefaultTrackSelector trackSelector;

    public RunningPlayer(SimpleExoPlayer player, ExoPlayerInitializer initializer, ExoPlayerController controller,
                  PlayerSession session, Video video, @Nullable MediaItemFormatInfo formatInfo, DefaultTrackSelector trackSelector) {
        this.player = player;
        this.initializer = initializer;
        this.controller = controller;
        this.session = session;
        this.video = video;
        this.formatInfo = formatInfo;
        this.trackSelector = trackSelector;
    }

    /** The sound alone was playing: now there's a screen for the picture */
    public void enableVideo() {
        CarPlayer.setVideoDisabled(player, trackSelector, false);
    }
}
