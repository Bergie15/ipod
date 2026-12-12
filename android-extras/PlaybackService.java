package io.github.bergie15.clickwheel;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.Player;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Plays music natively so it keeps going with the screen off and shows up in Android Auto,
 * the lock screen and Bluetooth controls. Android Auto browses the library through this service.
 */
public class PlaybackService extends MediaLibraryService {

    /** Separates the list a song was picked from and the song's address inside a media id. */
    static final String SEP = "::uri::";

    private ExoPlayer player;
    private MediaLibrarySession session;

    @Override
    public void onCreate() {
        super.onCreate();
        player = new ExoPlayer.Builder(this)
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build();
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaLibrarySession.Builder(this, player, new LibraryCallback())
            .setSessionActivity(pi)
            .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onEvents(@NonNull Player p, @NonNull Player.Events events) {
                updateWidget();
            }
        });
        updateWidget();
    }

    // ---------- home-screen widget ----------

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String artUri = null;
    private Bitmap artBitmap = null;

    private void updateWidget() {
        if (player == null) return;
        MediaItem item = player.getCurrentMediaItem();
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        if (item == null) {
            ClickWheelWidget.update(this, null, null, null, false, false, null);
            return;
        }
        MediaMetadata md = item.mediaMetadata;
        String title = md.title == null ? "" : md.title.toString();
        String artist = md.artist == null ? "" : md.artist.toString();
        String album = md.albumTitle == null ? "" : md.albumTitle.toString();
        String id = item.mediaId;
        int i = id.indexOf(SEP);
        String uri = i >= 0 ? id.substring(i + SEP.length()) : "";
        if (!uri.equals(artUri)) {
            artUri = uri;
            artBitmap = null;
            final String want = uri;
            new Thread(() -> {
                Bitmap b = loadArt(want);
                mainHandler.post(() -> {
                    if (want.equals(artUri)) { artBitmap = b; updateWidget(); }
                });
            }).start();
        }
        ClickWheelWidget.update(this, title, artist, album, playing, true, artBitmap);
    }

    /** The song's embedded cover, scaled down for the widget. */
    private Bitmap loadArt(String uri) {
        if (uri == null || uri.isEmpty()) return null;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            if (uri.startsWith("file://")) r.setDataSource(uri.substring(7));
            else r.setDataSource(this, Uri.parse(uri));
            byte[] pic = r.getEmbeddedPicture();
            if (pic == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 160 && o.outHeight / (sample * 2) >= 160) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
            if (b == null) return null;
            return Bitmap.createScaledBitmap(b, 160, 160, true);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    /** Buttons on the widget arrive here. */
    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action != null && player != null) {
            switch (action) {
                case ClickWheelWidget.ACTION_PLAY_PAUSE:
                    if (player.getMediaItemCount() == 0) {
                        List<MediaItem> list = new ArrayList<>();
                        for (Library.Song song : songsFor("songs")) list.add(songItem(song, "songs"));
                        if (!list.isEmpty()) {
                            player.setMediaItems(list, 0, 0);
                            player.prepare();
                            player.play();
                        }
                    } else if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED) {
                        player.pause();
                    } else {
                        if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0, 0);
                        player.prepare();
                        player.play();
                    }
                    break;
                case ClickWheelWidget.ACTION_NEXT:
                    if (player.hasNextMediaItem()) player.seekToNextMediaItem();
                    else if (player.getMediaItemCount() > 0) player.seekTo(0, 0);
                    break;
                case ClickWheelWidget.ACTION_PREV:
                    player.seekToPrevious();
                    break;
                default:
                    break;
            }
            updateWidget();
        }
        return super.onStartCommand(intent, flags, startId);
    }

    @Nullable
    @Override
    public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        if (player == null || !player.getPlayWhenReady() || player.getMediaItemCount() == 0) stopSelf();
    }

    @Override
    public void onDestroy() {
        ClickWheelWidget.update(this, null, null, null, false, false, null);
        if (session != null) { session.release(); session = null; }
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }

    // ---------- media items ----------

    static MediaItem songItem(Library.Song s, String parent) {
        return new MediaItem.Builder()
            .setMediaId(parent + SEP + s.uri)
            .setUri(Uri.parse(s.uri))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(s.title)
                .setArtist(s.artist)
                .setAlbumTitle(s.album)
                .setGenre(s.genre)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build())
            .build();
    }

    private static MediaItem folder(String id, String title, String subtitle, int type) {
        return new MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(type)
                .build())
            .build();
    }

    private static MediaItem action(String id, String title, String subtitle) {
        return new MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build())
            .build();
    }

    static int cmp(String a, String b) {
        return String.valueOf(a).toLowerCase(Locale.ROOT).compareTo(String.valueOf(b).toLowerCase(Locale.ROOT));
    }

    /** Songs belonging to a list id: songs, album:<name>, artist:<name>, shuffle. */
    private List<Library.Song> songsFor(String parent) {
        return songsFor(this, parent);
    }

    static List<Library.Song> songsFor(android.content.Context ctx, String parent) {
        List<Library.Song> all = Library.get(ctx, false).songs;
        List<Library.Song> out = new ArrayList<>();
        if (parent.startsWith("album:")) {
            String name = parent.substring(6);
            for (Library.Song s : all) if (name.equals(s.album)) out.add(s);
            Collections.sort(out, (a, b) -> a.track != b.track ? Integer.compare(a.track % 1000, b.track % 1000) : cmp(a.title, b.title));
        } else if (parent.startsWith("artist:")) {
            String name = parent.substring(7);
            for (Library.Song s : all) if (name.equals(s.artist)) out.add(s);
            Collections.sort(out, (a, b) -> cmp(a.album, b.album) != 0 ? cmp(a.album, b.album) : Integer.compare(a.track % 1000, b.track % 1000));
        } else {
            out.addAll(all);
            Collections.sort(out, (a, b) -> cmp(a.title, b.title));
            if (parent.equals("shuffle")) Collections.shuffle(out);
        }
        return out;
    }

    private List<MediaItem> children(String parentId) {
        List<MediaItem> items = new ArrayList<>();
        if (!Library.hasPermission(this)) {
            items.add(action("none", "Open Click Wheel on your phone", "Allow access to music, then come back"));
            return items;
        }
        switch (parentId) {
            case "root":
                items.add(action("shuffle" + SEP, "Shuffle All", "Play every song in random order"));
                items.add(folder("songs", "Songs", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED));
                items.add(folder("albums", "Albums", null, MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS));
                items.add(folder("artists", "Artists", null, MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS));
                break;
            case "albums":
            case "artists": {
                boolean albums = parentId.equals("albums");
                TreeMap<String, Integer> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for (Library.Song s : Library.get(this, false).songs) {
                    String k = albums ? s.album : s.artist;
                    groups.put(k, groups.containsKey(k) ? groups.get(k) + 1 : 1);
                }
                for (String k : groups.keySet()) {
                    int n = groups.get(k);
                    items.add(folder((albums ? "album:" : "artist:") + k, k, n + (n == 1 ? " song" : " songs"),
                        albums ? MediaMetadata.MEDIA_TYPE_ALBUM : MediaMetadata.MEDIA_TYPE_ARTIST));
                }
                break;
            }
            default:
                for (Library.Song s : songsFor(parentId)) items.add(songItem(s, parentId));
        }
        return items;
    }

    /** Gives an item its playable address back (controllers strip it when sending items over). */
    static MediaItem resolve(MediaItem item) {
        String id = item.mediaId;
        int i = id.indexOf(SEP);
        if (i < 0) return item;
        String uri = id.substring(i + SEP.length());
        if (uri.isEmpty()) return item;
        return item.buildUpon().setUri(Uri.parse(uri)).build();
    }

    private class LibraryCallback implements MediaLibrarySession.Callback {

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                @NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo browser, @Nullable LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(
                folder("root", "Click Wheel", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), params));
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
                @NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo browser, @NonNull String parentId,
                int page, int pageSize, @Nullable LibraryParams params) {
            List<MediaItem> all = children(parentId);
            int from = page * pageSize, to = from + pageSize;
            if (pageSize <= 0 || page < 0) { from = 0; to = all.size(); }
            from = Math.min(Math.max(from, 0), all.size());
            to = Math.min(Math.max(to, from), all.size());
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params));
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
                @NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo browser, @NonNull String mediaId) {
            return Futures.immediateFuture(LibraryResult.ofItem(resolve(new MediaItem.Builder().setMediaId(mediaId).build()), null));
        }

        @NonNull
        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(
                @NonNull MediaSession s, @NonNull MediaSession.ControllerInfo controller, @NonNull List<MediaItem> items) {
            List<MediaItem> out = new ArrayList<>();
            for (MediaItem m : items) out.add(resolve(m));
            return Futures.immediateFuture(out);
        }

        @NonNull
        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
                @NonNull MediaSession s, @NonNull MediaSession.ControllerInfo controller, @NonNull List<MediaItem> items,
                int startIndex, long startPositionMs) {
            // A single song picked in Android Auto: queue up the whole list it came from.
            if (items.size() == 1) {
                String id = items.get(0).mediaId;
                int i = id.indexOf(SEP);
                String parent = i >= 0 ? id.substring(0, i) : "";
                String uri = i >= 0 ? id.substring(i + SEP.length()) : "";
                if (!parent.isEmpty() && !parent.equals("app")) {
                    List<MediaItem> list = new ArrayList<>();
                    int start = 0;
                    for (Library.Song song : songsFor(parent)) {
                        if (song.uri.equals(uri)) start = list.size();
                        list.add(songItem(song, parent));
                    }
                    if (!list.isEmpty()) {
                        return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(list, start, 0));
                    }
                }
            }
            List<MediaItem> out = new ArrayList<>();
            for (MediaItem m : items) out.add(resolve(m));
            return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(out, startIndex, startPositionMs));
        }
    }
}
