package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.Context;
import android.os.Handler;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Renderer;
import com.google.android.exoplayer2.audio.AudioCapabilities;
import com.google.android.exoplayer2.audio.AudioProcessor;
import com.google.android.exoplayer2.audio.AudioRendererEventListener;
import com.google.android.exoplayer2.audio.AudioSink;
import com.google.android.exoplayer2.audio.DefaultAudioSink;
import com.google.android.exoplayer2.drm.DrmSessionManager;
import com.google.android.exoplayer2.drm.FrameworkMediaCrypto;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DelayMediaCodecAudioRenderer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import java.util.ArrayList;

/**
 * Shows the picture when its sound is heard in the car, see {@link CarSoundDelay}. Without a car
 * it's the same as its parent.
 */
public class CarRenderersFactory extends CustomOverridesRenderersFactory {
    public CarRenderersFactory(Context context) {
        super(context);
    }

    @Override
    protected void buildAudioRenderers(Context context, @ExtensionRendererMode int extensionRendererMode, MediaCodecSelector mediaCodecSelector,
                                       @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager, boolean playClearSamplesWithoutKeys,
                                       boolean enableDecoderFallback, AudioProcessor[] audioProcessors, Handler eventHandler,
                                       AudioRendererEventListener eventListener, ArrayList<Renderer> out) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, drmSessionManager, playClearSamplesWithoutKeys,
                enableDecoderFallback, audioProcessors, eventHandler, eventListener, out);

        CarAudioRenderer audioRenderer =
                new CarAudioRenderer(context, mediaCodecSelector, drmSessionManager, playClearSamplesWithoutKeys, enableDecoderFallback,
                        eventHandler, eventListener, new DefaultAudioSink(AudioCapabilities.getCapabilities(context), audioProcessors));

        // As the parent does
        PlayerData playerData = PlayerData.instance(context);
        audioRenderer.setAudioDelayMs(playerData.isAudioDelayEnabled() ? playerData.getAudioDelayMs() : 0);
        audioRenderer.enableAudioSyncFix(PlayerTweaksData.instance(context).isAudioSyncFixEnabled());

        replaceAudioRenderer(out, audioRenderer);
    }

    private static final class CarAudioRenderer extends DelayMediaCodecAudioRenderer {
        private final Context mContext;

        CarAudioRenderer(Context context, MediaCodecSelector mediaCodecSelector,
                         @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager,
                         boolean playClearSamplesWithoutKeys, boolean enableDecoderFallback, @Nullable Handler eventHandler,
                         @Nullable AudioRendererEventListener eventListener, AudioSink audioSink) {
            super(context, mediaCodecSelector, drmSessionManager, playClearSamplesWithoutKeys, enableDecoderFallback,
                    eventHandler, eventListener, audioSink);

            mContext = context.getApplicationContext();
        }

        /**
         * The player's clock, so also when a car comes or goes mid-video
         */
        @Override
        public long getPositionUs() {
            long positionUs = super.getPositionUs();

            if (!CarPlayback.isCarConnected()) {
                return positionUs;
            }

            return positionUs - (long) (CarSoundDelay.getMs(mContext) * 1_000L * getPlaybackParameters().speed);
        }
    }
}
