package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.droid.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What SanTube is on the car's screen. Android Auto lists an app once, as a sound app if it is one:
 * lists and controls, at any time. As a video app it's the same as on the phone, but Android Auto
 * opens it only while the car is parked and closes it when the car starts moving. The sound goes on
 * then, see PlaybackActivity.carryOnIfDisplayLost().
 */
public final class CarScreenSettings {
    /** An alias in the manifest, not a class */
    private static final String VIDEO_APP = "com.liskovsoft.smartyoutubetv2.droid.car.CarScreen";
    private static final String SOUND_APP = CarMediaService.class.getName();

    private CarScreenSettings() {
    }

    public static SettingsItem createSettingsItem(Context context) {
        return new SettingsItem(context.getString(R.string.car_screen), () -> showSettings(context), R.drawable.settings_car);
    }

    private static void showSettings(Context context) {
        boolean isVideo = isVideo(context);
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);

        dialog.appendRadioCategory(context.getString(R.string.car_screen), Arrays.asList(
                UiOptionItem.from(context.getString(R.string.car_screen_sound), item -> setVideo(context, false), !isVideo),
                UiOptionItem.from(context.getString(R.string.car_screen_video), item -> setVideo(context, true), isVideo)
        ));
        dialog.appendRadioCategory(context.getString(R.string.car_sound_delay), createDelayOptions(context));
        dialog.showDialog(context.getString(R.string.car_screen));
    }

    private static List<OptionItem> createDelayOptions(Context context) {
        List<OptionItem> options = new ArrayList<>();

        for (int i = 0; i <= CarSoundDelay.MAX_MS; i += CarSoundDelay.STEP_MS) {
            int delayMs = i;
            options.add(UiOptionItem.from(
                    delayMs == 0 ? context.getString(R.string.car_sound_delay_none) : context.getString(R.string.car_sound_delay_ms, delayMs),
                    item -> CarSoundDelay.setMs(context, delayMs),
                    delayMs == CarSoundDelay.getMs(context)));
        }

        return options;
    }

    private static boolean isVideo(Context context) {
        return context.getPackageManager().getComponentEnabledSetting(new ComponentName(context, VIDEO_APP))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private static void setVideo(Context context, boolean isVideo) {
        if (isVideo == isVideo(context)) {
            return;
        }

        setState(context, VIDEO_APP, isVideo ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);
        setState(context, SOUND_APP, isVideo ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);

        if (isVideo) {
            CarPlayback.onCarServiceOff(); // Android may let the service go without a word
        }

        MessageHelpers.showLongMessage(context, R.string.car_screen_reconnect);
    }

    private static void setState(Context context, String component, int state) {
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context, component), state, PackageManager.DONT_KILL_APP);
    }
}
