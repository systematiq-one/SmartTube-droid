package com.liskovsoft.smartyoutubetv2.droid.car;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Video thumbnails for Android Auto, which takes pictures only from the phone's own apps. An
 * address carries just a video id, so no other app can make SanTube fetch anything but a thumbnail.
 */
public class CarArtProvider extends ContentProvider {
    private static final String PATH_PLAYER = "player";
    private static final String PATH_LIST = "list";
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern THUMB_URL = Pattern.compile("/vi(?:_webp)?/([A-Za-z0-9_-]{11})/");
    private static final int TIMEOUT_SEC = 15;

    /** Large, for the now playing screen */
    @Nullable
    static Uri getPlayerArt(Context context, Video video) {
        return getArt(context, PATH_PLAYER, video);
    }

    /** Small, for the lists */
    @Nullable
    static Uri getListArt(Context context, Video video) {
        return getArt(context, PATH_LIST, video);
    }

    @Nullable
    private static Uri getArt(Context context, String path, Video video) {
        String videoId = video.videoId;

        if (videoId == null && video.getCardImageUrl() != null) { // a playlist: the thumbnail of one of its videos
            Matcher matcher = THUMB_URL.matcher(video.getCardImageUrl());
            videoId = matcher.find() ? matcher.group(1) : null;
        }

        if (videoId == null || !VIDEO_ID.matcher(videoId).matches()) {
            return null;
        }

        return new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(context.getPackageName() + ".carart")
                .appendPath(path).appendPath(videoId).build();
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        List<String> path = uri.getPathSegments();

        if (!"r".equals(mode) || path.size() != 2 || !VIDEO_ID.matcher(path.get(1)).matches()) {
            throw new FileNotFoundException(uri.toString());
        }

        String videoId = path.get(1);
        File file = PATH_PLAYER.equals(path.get(0)) ? load(videoId, "hq720") : null; // not every video has it

        if (file == null) {
            file = load(videoId, "mqdefault");
        }

        if (file == null) {
            throw new FileNotFoundException(uri.toString());
        }

        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    private File load(String videoId, String size) {
        Context context = getContext();

        if (context == null) {
            return null;
        }

        try {
            return Glide.with(context.getApplicationContext()).asFile()
                    .load("https://i.ytimg.com/vi/" + videoId + "/" + size + ".jpg")
                    .submit().get(TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) { // not there, no network
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(@NonNull Uri uri) {
        return "image/jpeg";
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection,
                        @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection,
                      @Nullable String[] selectionArgs) {
        return 0;
    }
}
