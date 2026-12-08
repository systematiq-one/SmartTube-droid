package com.liskovsoft.smartyoutubetv2.droid.car;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * The lists SanTube shows in the car: Home, Subscriptions, Playlists, History and search results.
 * Main thread only.
 */
final class CarLibrary {
    private static final String TAG = CarLibrary.class.getSimpleName();
    static final String ROOT = "root";
    private static final String HOME = "home";
    private static final String SUBSCRIPTIONS = "subscriptions";
    private static final String PLAYLISTS = "playlists";
    private static final String HISTORY = "history";
    private static final String SEARCH = "search";
    /** A video's id in the car, 'video/id/playlist id': survives the app being closed meanwhile */
    private static final String PREFIX_VIDEO = "video/";
    private static final String PREFIX_PLAYLIST = "playlist/";
    private static final int MAX_ITEMS = 100; // a list goes to the car in one piece, limited by Android
    private static final int MAX_KNOWN_VIDEOS = 600;
    private static final int TIMEOUT_SEC = 20;

    // androidx.media 1.2 doesn't have these yet (MediaConstants)
    private static final String EXTRA_SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED";
    private static final String EXTRA_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED";
    private static final String EXTRA_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private static final String EXTRA_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String EXTRA_GROUP_TITLE = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT";
    private static final String EXTRA_COMPLETION_STATUS = "android.media.extra.PLAYBACK_STATUS";
    private static final String EXTRA_COMPLETION_PERCENTAGE = "androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE";
    private static final int STYLE_LIST = 1;

    private final Context mContext;
    /** Kept, as a video only weakly refers to its list, which is where 'next' comes from */
    private final Map<String, List<VideoGroup>> mGroups = new HashMap<>();
    private final Map<String, Video> mPlaylists = new HashMap<>();
    private final Map<String, Video> mVideos = new LinkedHashMap<String, Video>() {
        @Override
        protected boolean removeEldestEntry(Entry<String, Video> eldest) {
            return size() > MAX_KNOWN_VIDEOS;
        }
    };

    interface Callback {
        /** @param items null if they couldn't be loaded */
        void onLoaded(@Nullable List<MediaBrowserCompat.MediaItem> items);
    }

    interface VideoCallback {
        void onFound(@Nullable Video video);
    }

    private interface GroupsCallback {
        void onGroups(@Nullable List<VideoGroup> groups);
    }

    CarLibrary(Context context) {
        mContext = context.getApplicationContext();
    }

    static Bundle createRootExtras() {
        Bundle extras = new Bundle();
        extras.putBoolean(EXTRA_SEARCH_SUPPORTED, true);
        extras.putBoolean(EXTRA_STYLE_SUPPORTED, true);
        extras.putInt(EXTRA_STYLE_BROWSABLE, STYLE_LIST);
        extras.putInt(EXTRA_STYLE_PLAYABLE, STYLE_LIST); // video titles are long: rows, not tiles

        return extras;
    }

    void load(String parentId, Callback callback) {
        if (CarPlayback.isLocked(mContext)) {
            callback.onLoaded(Collections.emptyList());
            return;
        }

        ContentService service = getContentService();

        switch (parentId) {
            case ROOT:
                callback.onLoaded(createTabs());
                break;
            case HOME:
                loadVideos(parentId, service.getHomeObserve(), callback);
                break;
            case SUBSCRIPTIONS:
                loadVideos(parentId, toList(service.getSubscriptionsObserve()), callback);
                break;
            case HISTORY:
                loadVideos(parentId, toList(service.getHistoryObserve()), callback);
                break;
            case PLAYLISTS:
                loadPlaylists(callback);
                break;
            default:
                if (parentId.startsWith(PREFIX_PLAYLIST)) {
                    loadPlaylist(parentId, callback);
                } else {
                    callback.onLoaded(null);
                }
                break;
        }
    }

    void search(String query, Callback callback) {
        if (CarPlayback.isLocked(mContext)) {
            callback.onLoaded(Collections.emptyList());
            return;
        }

        loadVideos(SEARCH, getContentService().getSearchObserve(query), callback);
    }

    /**
     * The first video found
     */
    void findVideo(String query, VideoCallback callback) {
        loadGroups(SEARCH, getContentService().getSearchObserve(query), groups -> {
            if (groups != null) {
                for (VideoGroup group : groups) {
                    for (Video video : group.getVideos()) {
                        if (isPlayable(video)) {
                            callback.onFound(video);
                            return;
                        }
                    }
                }
            }

            callback.onFound(null);
        });
    }

    @Nullable
    Video getVideo(String mediaId) {
        if (mediaId == null || !mediaId.startsWith(PREFIX_VIDEO)) {
            return null;
        }

        Video known = mVideos.get(mediaId);

        if (known != null) {
            return known;
        }

        // Picked from a list made before the app was restarted
        String[] parts = mediaId.substring(PREFIX_VIDEO.length()).split("/");

        if (parts[0].isEmpty()) {
            return null;
        }

        Video video = Video.from(parts[0]);
        video.playlistId = parts.length > 1 ? parts[1] : null;

        return video;
    }

    private List<MediaBrowserCompat.MediaItem> createTabs() {
        List<MediaBrowserCompat.MediaItem> tabs = new ArrayList<>(); // four at most
        tabs.add(createTab(HOME, com.liskovsoft.smartyoutubetv2.common.R.string.header_home,
                com.liskovsoft.smartyoutubetv2.common.R.drawable.icon_home));

        if (YouTubeServiceManager.instance().getSignInService().isSigned()) {
            tabs.add(createTab(SUBSCRIPTIONS, com.liskovsoft.smartyoutubetv2.common.R.string.header_subscriptions,
                    com.liskovsoft.smartyoutubetv2.common.R.drawable.icon_subscriptions));
            tabs.add(createTab(PLAYLISTS, com.liskovsoft.smartyoutubetv2.common.R.string.header_playlists,
                    com.liskovsoft.smartyoutubetv2.common.R.drawable.icon_playlist));
            tabs.add(createTab(HISTORY, com.liskovsoft.smartyoutubetv2.common.R.string.header_history,
                    com.liskovsoft.smartyoutubetv2.common.R.drawable.icon_history));
        }

        return tabs;
    }

    private MediaBrowserCompat.MediaItem createTab(String id, int titleResId, int iconResId) {
        // By number: the app's id isn't the name its resources are packed under, so a name wouldn't resolve
        Uri icon = new Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE).authority(mContext.getPackageName())
                .appendPath(String.valueOf(iconResId)).build();

        return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle(mContext.getString(titleResId))
                .setIconUri(icon)
                .build(), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
    }

    private void loadVideos(String parentId, Observable<List<MediaGroup>> source, Callback callback) {
        loadGroups(parentId, source, groups -> callback.onLoaded(groups != null ? createVideoItems(groups) : null));
    }

    private void loadPlaylists(Callback callback) {
        loadGroups(PLAYLISTS, toList(getContentService().getPlaylistsObserve()), groups -> {
            if (groups == null) {
                callback.onLoaded(null);
                return;
            }

            List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
            Set<String> added = new HashSet<>();

            for (VideoGroup group : groups) {
                for (Video playlist : group.getVideos()) {
                    String mediaId = getPlaylistMediaId(playlist);

                    if (mediaId == null || items.size() == MAX_ITEMS || !added.add(mediaId)) {
                        continue;
                    }

                    mPlaylists.put(mediaId, playlist);

                    items.add(new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder()
                            .setMediaId(mediaId)
                            .setTitle(playlist.getTitle())
                            .setSubtitle(Helpers.toString(playlist.getSecondTitle()))
                            .setIconUri(CarArtProvider.getListArt(mContext, playlist))
                            .build(), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE));
                }
            }

            callback.onLoaded(items);
        });
    }

    private void loadPlaylist(String mediaId, Callback callback) {
        Video playlist = mPlaylists.get(mediaId);

        if (playlist != null) {
            loadVideos(mediaId, observePlaylist(playlist), callback);
            return;
        }

        // The app was restarted since the car got the list of playlists
        loadPlaylists(items -> {
            Video reloaded = mPlaylists.get(mediaId);

            if (reloaded != null) {
                loadVideos(mediaId, observePlaylist(reloaded), callback);
            } else {
                callback.onLoaded(null);
            }
        });
    }

    /**
     * Same as on the phone, see ChannelUploadsPresenter.obtainUploadsObservable()
     */
    private Observable<List<MediaGroup>> observePlaylist(Video playlist) {
        if (playlist.hasNestedItems() || playlist.isChannel()) {
            return toList(getContentService().getGroupObserve(
                    playlist.mediaItem != null ? playlist.mediaItem : SimpleMediaItem.from(playlist)));
        }

        if (playlist.hasReloadPageKey()) {
            return toList(getContentService().getGroupObserve(playlist.getReloadPageKey()));
        }

        return YouTubeServiceManager.instance().getMediaItemService()
                .getMetadataObserve(playlist.videoId, playlist.playlistId, 0, playlist.playlistParams)
                .map(metadata -> {
                    if (metadata.getSuggestions() != null) {
                        for (MediaGroup group : metadata.getSuggestions()) {
                            if (group.getMediaItems() != null && !group.getMediaItems().isEmpty()) {
                                return Collections.singletonList(group);
                            }
                        }
                    }

                    return Collections.emptyList();
                });
    }

    @SuppressLint("CheckResult") // ends by itself, see the timeout
    private void loadGroups(String parentId, Observable<List<MediaGroup>> source, GroupsCallback callback) {
        List<VideoGroup> result = new ArrayList<>();

        // Home comes in parts: shows what has arrived in time
        source.take(TIMEOUT_SEC, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        groups -> {
                            for (MediaGroup group : groups) {
                                VideoGroup videoGroup = VideoGroup.from(group);

                                if (!videoGroup.isEmpty() && !videoGroup.isShorts()) {
                                    result.add(videoGroup);
                                }
                            }
                        },
                        error -> {
                            Log.e(TAG, "Can't load %s: %s", parentId, error.getMessage());
                            onGroupsLoaded(parentId, result, callback);
                        },
                        () -> onGroupsLoaded(parentId, result, callback)
                );
    }

    private void onGroupsLoaded(String parentId, List<VideoGroup> groups, GroupsCallback callback) {
        if (groups.isEmpty()) {
            callback.onGroups(null);
        } else {
            mGroups.put(parentId, groups);
            callback.onGroups(groups);
        }
    }

    private List<MediaBrowserCompat.MediaItem> createVideoItems(List<VideoGroup> groups) {
        List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
        Set<String> added = new HashSet<>();

        for (VideoGroup group : groups) {
            String groupTitle = groups.size() > 1 ? group.getTitle() : null;

            for (Video video : group.getVideos()) {
                if (items.size() < MAX_ITEMS && isPlayable(video) && added.add(video.videoId)) {
                    items.add(createVideoItem(video, groupTitle));
                }
            }
        }

        return items;
    }

    private MediaBrowserCompat.MediaItem createVideoItem(Video video, @Nullable String groupTitle) {
        String mediaId = PREFIX_VIDEO + video.videoId + (video.playlistId != null ? "/" + video.playlistId : "");
        mVideos.put(mediaId, video);

        Bundle extras = new Bundle();

        if (groupTitle != null && !groupTitle.isEmpty()) {
            extras.putString(EXTRA_GROUP_TITLE, groupTitle);
        }

        if (video.percentWatched > 0) {
            extras.putInt(EXTRA_COMPLETION_STATUS, video.percentWatched >= 95 ? 2 : 1); // watched, started
            extras.putDouble(EXTRA_COMPLETION_PERCENTAGE, Math.min(video.percentWatched / 100d, 1));
        }

        return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder()
                .setMediaId(mediaId)
                .setTitle(video.getTitle())
                .setSubtitle(Helpers.toString(video.getSecondTitle()))
                .setIconUri(CarArtProvider.getListArt(mContext, video))
                .setExtras(extras)
                .build(), MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
    }

    private static boolean isPlayable(Video video) {
        return video.hasVideo() && !video.isShorts && !video.isUpcoming && !video.isUnplayable;
    }

    @Nullable
    private static String getPlaylistMediaId(Video playlist) {
        String id = playlist.playlistId != null ? playlist.playlistId
                : playlist.channelId != null ? playlist.channelId : playlist.getReloadPageKey();

        return id != null ? PREFIX_PLAYLIST + id : null;
    }

    private static Observable<List<MediaGroup>> toList(Observable<MediaGroup> source) {
        return source.map(Collections::singletonList);
    }

    private static ContentService getContentService() {
        return YouTubeServiceManager.instance().getContentService();
    }
}
