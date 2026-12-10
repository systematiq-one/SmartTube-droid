package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Process;
import android.support.v4.media.MediaBrowserCompat.MediaItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media.MediaBrowserServiceCompat;

import com.liskovsoft.sharedutils.mylogger.Log;

import java.util.Arrays;
import java.util.List;

/**
 * SanTube in Android Auto: the car binds to this service, shows the lists it returns and controls
 * the {@link SharedMediaSession}. The car draws every screen itself.<br/>
 * The playing is done by {@link CarPlayback}.
 */
public class CarMediaService extends MediaBrowserServiceCompat {
    private static final String TAG = CarMediaService.class.getSimpleName();
    private static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
    /** SHA-256 of the certificate Google signs Android Auto with */
    private static final String ANDROID_AUTO_CERT = "1CA8DCC0BED3CBD872D2CB791200C0292CA9975768A82D676B8B424FB65B5295";
    /** Android Auto and the assistants, which start videos by voice */
    private static final List<String> TRUSTED_PACKAGES = Arrays.asList(
            ANDROID_AUTO,
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.bard");
    /** Null until a car asks */
    @Nullable private CarPlayback mPlayback;

    /**
     * Switches this service back on where 1.1.0's "video when parked" setting turned it off, which
     * left SanTube out of the car's list of sound apps. Android Auto runs parked (video) apps in a
     * real car only when they come from the Play Store, so that setting is gone.
     */
    public static void enable(Context context) {
        PackageManager packageManager = context.getPackageManager();
        ComponentName service = new ComponentName(context, CarMediaService.class);

        if (packageManager.getComponentEnabledSetting(service) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
            packageManager.setComponentEnabledSetting(service, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        }
    }

    @Override
    public void onDestroy() {
        if (mPlayback != null) {
            mPlayback.onCarDisconnected();
        }

        super.onDestroy();
    }

    @Nullable
    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid, @Nullable Bundle rootHints) {
        // The system asking for the last video to offer on the lock screen: SanTube doesn't have that
        if (rootHints != null && rootHints.getBoolean(BrowserRoot.EXTRA_RECENT)) {
            return null;
        }

        if (!isTrusted(clientPackageName, clientUid)) {
            Log.d(TAG, "Not a car: %s", clientPackageName);
            return null;
        }

        // Not in onCreate: Android itself (Bluetooth, the lock screen) starts the service of every media
        // app just to ask, with no car around
        if (mPlayback == null) {
            mPlayback = CarPlayback.instance(this);
            setSessionToken(mPlayback.onCarConnected().getSessionToken());
        }

        return new BrowserRoot(CarLibrary.ROOT, CarLibrary.createRootExtras());
    }

    @Override
    public void onLoadChildren(@NonNull String parentId, @NonNull Result<List<MediaItem>> result) {
        result.detach();
        CarPlayback.instance(this).getLibrary().load(parentId, result::sendResult);
    }

    @Override
    public void onSearch(@NonNull String query, Bundle extras, @NonNull Result<List<MediaItem>> result) {
        result.detach();
        CarPlayback.instance(this).getLibrary().search(query, result::sendResult);
    }

    private boolean isTrusted(String packageName, int uid) {
        if (uid == Process.myUid()) {
            return true;
        }

        PackageManager packageManager = getPackageManager();
        String[] packages = packageManager.getPackagesForUid(uid);

        // The name comes from the caller: believe it only if the caller owns it
        if (!TRUSTED_PACKAGES.contains(packageName) || packages == null || !Arrays.asList(packages).contains(packageName)) {
            return false;
        }

        try {
            if ((packageManager.getApplicationInfo(packageName, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                return true; // came with the phone
            }
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }

        return VERSION.SDK_INT >= 28 && ANDROID_AUTO.equals(packageName)
                && packageManager.hasSigningCertificate(packageName, fromHex(ANDROID_AUTO_CERT), PackageManager.CERT_INPUT_SHA256);
    }

    private static byte[] fromHex(String hex) {
        byte[] result = new byte[hex.length() / 2];

        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }

        return result;
    }
}
