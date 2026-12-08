package com.newtube.mobile.ui.meetune;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import android.view.View;

import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.Motion;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * MEETUNE: the music side of MeeTube. Its own settings (prefs "meetune"), its worker, and the
 * music session the player reads: a song played from MeeTune carries a playlist id (the album's,
 * or YouTube Music's radio "RDAMVM" + id), and every video of that playlist - the radio's next
 * songs too - opens in the music player instead of the video one.
 */
public final class MeeTune {
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(3);
    /** Songs MeeTune handed the player as its radio's next: music, even with no playlist in common. */
    private static final java.util.Set<String> RADIO_NEXT = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private static final java.util.regex.Pattern MUSIC_LINK = java.util.regex.Pattern.compile("https?://music\\.youtube\\.com/\\S*");

    /**
     * A music.youtube.com link, opened or shared to the app: a song plays in MeeTune (with its playlist
     * or album when the link has one), a playlist, album or artist opens as its MeeTune page, anything
     * else opens MeeTune. False for any other link.
     */
    public static boolean openLink(Context context, @Nullable Intent intent) {
        if (intent == null) return false;
        android.net.Uri uri = intent.getData();
        if (uri == null && intent.getStringExtra(Intent.EXTRA_TEXT) != null) {
            java.util.regex.Matcher m = MUSIC_LINK.matcher(intent.getStringExtra(Intent.EXTRA_TEXT));
            if (m.find()) uri = android.net.Uri.parse(m.group());
        }
        if (uri == null || !"music.youtube.com".equalsIgnoreCase(uri.getHost())) return false;
        String path = uri.getPath() != null ? uri.getPath() : "";
        String list = uri.getQueryParameter("list");
        String videoId = path.startsWith("/watch") ? uri.getQueryParameter("v") : null;
        if (path.startsWith("/playlist") && list != null) openOnReturn("VL" + list);
        else if (path.startsWith("/browse/") || path.startsWith("/channel/")) openOnReturn(uri.getLastPathSegment());
        sHome = null;
        context.startActivity(new Intent(context, MeeTuneActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (videoId != null) {
            MusicApi.Item song = new MusicApi.Item();
            song.kind = MusicApi.SONG;
            song.videoId = videoId;
            song.playlistId = list;
            play(context, song);
        }
        return true;
    }

    static { // a song never lands in MeeTube's (YouTube's) History, only in MeeTune's own
        com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController.sOwnHistory = MeeTune::isMusic;
        com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoStateController.sOwnVolume =
                (context, video) -> isMusic(video) ? volume(context) : null; // issue #272
        // Automix analyzes the next song's opening before the blend: fetch it a minute ahead, not 20 s.
        com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoLoaderController.sPrefetchLeadMs =
                (context, video) -> context != null && isMusic(video) && automix(context) ? 60_000 : 0;
        com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SuggestionsController.sMusicNext = (playing, usual) -> {
            if (!isMusic(playing)) return usual; // a MeeTube video: nothing changes
            Context app = MeeTune.sApp;
            if (app != null && !com.liskovsoft.smartyoutubetv2.common.utils.LoadFailure.hasValidatedNetwork(app)) {
                return offlineNext(app, playing, usual); // #353: offline, only what the phone holds
            }
            Video next = usual;
            if (usual == null || !usual.fromQueue) { // the listener's own queue first, then the radio
                List<Video> radio = upNext(playing);
                if (!radio.isEmpty()) next = radio.get(0);
            }
            if (next != null && next.videoId != null) RADIO_NEXT.add(next.videoId); // it plays as a song too
            return next;
        };
    }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The app, for the next song's pick (it has no context of its own); set by every song played. */
    @Nullable
    private static Context sApp;

    /**
     * Offline: the queue's next song if the phone holds it, else the radio's next it holds, else
     * the next of Library's downloaded or cached songs. Null: nothing left to play offline.
     */
    @Nullable
    private static Video offlineNext(Context app, Video playing, @Nullable Video usual) {
        if (usual != null && usual.fromQueue) {
            offline(app, usual);
            if (usual.isLocal()) return usual;
        }
        for (Video v : upNext(playing)) {
            offline(app, v);
            if (v.isLocal()) {
                RADIO_NEXT.add(v.videoId);
                return v;
            }
        }
        List<MusicApi.Item> held = new java.util.ArrayList<>();
        List<MusicApi.Shelf> shelves = new java.util.ArrayList<>(downloads(app));
        shelves.addAll(MeeTuneSongCache.songs(app));
        for (MusicApi.Shelf shelf : shelves) {
            for (MusicApi.Item item : shelf.items) if (!shelf.header && item.videoId != null) held.add(item);
        }
        int at = -1;
        for (int i = 0; i < held.size(); i++) if (held.get(i).videoId.equals(playing.videoId)) at = i;
        for (int i = 1; i <= held.size(); i++) {
            MusicApi.Item item = held.get((at + i) % held.size());
            if (item.videoId.equals(playing.videoId) || wasPlayed(item.videoId)) continue;
            ITEMS.put(item.videoId, item);
            Video v = video(item);
            offline(app, v);
            if (v.isLocal()) {
                RADIO_NEXT.add(v.videoId);
                return v;
            }
        }
        return null;
    }
    /** Square art of the songs MeeTune showed, by video id; the player's cover. */
    private static final Map<String, String> ART = new HashMap<>();
    /** The songs MeeTune started or queued, by video id: the music player's menu (album, artist). */
    private static final Map<String, MusicApi.Item> ITEMS = new HashMap<>();
    /** A page the music player's menu asked for, opened when MeeTune is back on screen. */
    @Nullable
    private static String sOpenOnReturn;
    @Nullable
    private static String sPlaylistId;
    /** Songs put in the queue from MeeTune's menu (Play next, Add to queue): they play as MeeTune's too. */
    private static final java.util.Set<String> QUEUED = new java.util.HashSet<>();
    /**
     * Every song MeeTune played this run. sVideoId alone forgot the last song the moment the next
     * one started, so the last song was saved to MeeTube's History and set aside as MeeTube's video
     * in the mini player.
     */
    private static final java.util.Set<String> SONGS = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    @Nullable
    private static String sVideoId;

    /** The most recently launched MeeTune song id (set synchronously in {@link #play}), or null. */
    @Nullable
    public static String activeVideoId() {
        return sVideoId;
    }

    interface Result<T> {
        void done(@Nullable T value, @Nullable Exception error);
    }

    interface Task<T> {
        T run() throws Exception;
    }

    private MeeTune() {
    }

    /** Settings' Add to Home screen (issue #378): the launcher asks the user to place MeeTune's icon. */
    static void pinShortcut(Activity activity) {
        if (!com.newtube.mobile.ui.common.AppShortcuts.pinMeeTune(activity)) {
            // a launcher that can't pin one: the icon's own menu still has it
            com.newtube.mobile.ui.common.MobileSnackbar.show(activity, R.string.meetune_home_shortcut_summary);
        }
    }

    /** MeeTune's home screen icon (issue #378): straight on top of Home, without the blur from MeeTube. */
    public static void openFromShortcut(Activity home) {
        sHome = null;
        prefetch(home);
        pausePlaying(false);
        home.startActivity(new Intent(home, MeeTuneActivity.class));
        home.overridePendingTransition(0, 0);
    }

    /** MeeTube to MeeTune: MeeTube blurs and dims away, MeeTune comes in out of the blur. */
    public static void open(Activity from) {
        sHome = null; // a new Home each time MeeTune opens, never the last one again
        closeHomeHint(from); // switched once: the "tap the icon" hint has done its job
        prefetch(from); // Home loads while MeeTube blurs away
        pausePlaying(false); // a MeeTube video doesn't play on into MeeTune
        blurAway(from, () -> {
            from.startActivity(new Intent(from, MeeTuneActivity.class));
            from.overridePendingTransition(R.anim.meetune_switch_enter, R.anim.mobile_stay);
        });
    }

    /** Standalone music app: never switch to YouTube video shell. */
    static void leave(Activity meetune) {
        if (meetune != null) {
            meetune.moveTaskToBack(true);
        }
    }

    /** Pauses the minimized player when it plays the other side's: a MeeTune song ({@code music}) or a MeeTube video. Its card stays, to resume. */
    private static void pausePlaying(boolean music) {
        Video playing = com.newtube.mobile.ui.playback.MiniPlayerBridge.getVideo();
        androidx.media3.exoplayer.ExoPlayer player = com.newtube.mobile.ui.playback.MiniPlayerBridge.getPlayer();
        if (playing != null && player != null && isMusic(playing) == music) {
            player.pause();
        }
    }

    /** The screen being left blurs and dims to its ground, then {@code then}; when it shows again it frosts back in. */
    private static void blurAway(Activity from, Runnable then) {
        View content = from.findViewById(android.R.id.content);
        if (content.getTag(R.id.meetune_switching) != null) return; // a second tap mid-switch
        content.setTag(R.id.meetune_switching, true);
        float radius = 22 * content.getResources().getDisplayMetrics().density;
        ValueAnimator away = ValueAnimator.ofFloat(0f, 1f).setDuration(190);
        away.setInterpolator(Motion.EMPHASIZED_ACCELERATE);
        away.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            content.setAlpha(1f - 0.75f * f);
            if (Build.VERSION.SDK_INT >= 31 && f > 0.01f) {
                content.setRenderEffect(RenderEffect.createBlurEffect(radius * f, radius * f, Shader.TileMode.CLAMP));
            }
        });
        away.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                then.run();
            }
        });
        // Coming back (MeeTube after MeeTune), the blurred screen comes into focus again.
        ((LifecycleOwner) from).getLifecycle().addObserver(new DefaultLifecycleObserver() {
            private boolean mLeft;

            @Override
            public void onStop(LifecycleOwner owner) {
                mLeft = true;
            }

            @Override
            public void onResume(LifecycleOwner owner) {
                if (!mLeft) return; // the catch-up call when added
                owner.getLifecycle().removeObserver(this);
                content.setTag(R.id.meetune_switching, null);
                Motion.frostIn(content);
            }
        });
        away.start();
    }

    // ----------------------------------------------------------------------------- Home, ready before it opens

    /** Home younger than this shows as it is; older shows at once too, a fresh one loading behind it. */
    private static final long HOME_FRESH_MS = 10 * 60_000L;
    @Nullable
    private static List<MeeTuneAdapter.Row> sHome;
    private static long sHomeAt;
    private static String sHomeAccount = "";
    private static boolean sHomeLoading;
    private static final List<Runnable> sHomeWaiting = new ArrayList<>();

    /** The account Home is for: the web sign-in's slot, or "" signed out (or without an account). */
    static String account(Context context) {
        return signedIn(context)
                ? String.valueOf(com.newtube.mobile.ui.signin.WebSignInState.selectedSlot(context)) : "";
    }

    /** MeeTune speaks as the selected account, unless its tick was tapped off: then as no one. */
    static boolean signedIn(Context context) {
        return com.newtube.mobile.ui.signin.WebSignInState.isSignedIn(context) && !noAccount(context);
    }

    /** No account: MeeTune alone runs signed out, MeeTube keeps its account. */
    static boolean noAccount(Context context) {
        return prefs(context).getBoolean("no_account", false);
    }

    static void setNoAccount(Context context, boolean on) {
        prefs(context).edit().putBoolean("no_account", on).apply();
    }

    /**
     * Starts loading Home unless it's fresh or already on its way: at the tap that opens MeeTune, so it
     * loads while MeeTube blurs away. Main thread.
     */
    public static void prefetch(Context context) {
        Context app = context.getApplicationContext();
        String account = account(app);
        boolean fresh = sHome != null && account.equals(sHomeAccount)
                && System.currentTimeMillis() - sHomeAt < HOME_FRESH_MS;
        if (sHomeLoading || fresh) return;
        sHomeLoading = true;
        WORKER.execute(() -> {
            List<MeeTuneAdapter.Row> rows = null;
            MusicApi.HomePage[] first = {null};
            try {
                rows = MeeTuneAdapter.rows(home(app, first), false, true);
            } catch (Exception ignored) {
                // the page shows its retry
            }
            List<MeeTuneAdapter.Row> loaded = rows;
            MAIN.post(() -> {
                sHomeLoading = false;
                if (loaded != null) {
                    sHome = loaded;
                    sHomeAt = System.currentTimeMillis();
                    sHomeAccount = account;
                    sHomeChips = first[0].chips;
                    sHomeNext = first[0].next;
                    sHomePagesLoaded = 0;
                    sHomeMoreLoading = false;
                }
                List<Runnable> waiting = new ArrayList<>(sHomeWaiting);
                sHomeWaiting.clear();
                for (Runnable then : waiting) then.run();
                if (loaded != null) loadHomeExtras(app, loaded);
            });
        });
    }

    /** Home's top chips (Podcasts, Relax, Feel good...), from the last Home loaded. */
    static List<MusicApi.Item> sHomeChips = new ArrayList<>();
    /** MeeTune's screen, handed Home's later shelves as they land (it adds them under the ones shown). */
    @Nullable
    static java.util.function.Consumer<List<MeeTuneAdapter.Row>> sHomeMore;
    /** How many of Home's later pages load: YouTube Music's own Home runs about this long. */
    private static final int HOME_PAGES = 6;
    @Nullable
    private static String sHomeNext;
    private static int sHomePagesLoaded;
    private static boolean sHomeMoreLoading;

    /**
     * Appends "Because you listened" + "Find Your Mood" + 1 extra Home page asynchronously after page 1
     * is already on screen, so Home opens immediately without waiting up to 8s on extra requests.
     */
    private static void loadHomeExtras(Context app, List<MeeTuneAdapter.Row> home) {
        sHomeMoreLoading = true;
        String firstNext = sHomeNext;
        WORKER.execute(() -> {
            List<MusicApi.Shelf> extras = new ArrayList<>();
            java.util.concurrent.Future<List<MusicApi.Shelf>> moods =
                    WORKER.submit(() -> MusicApi.browse(app, "FEmusic_moods_and_genres", null));
            List<java.util.concurrent.Future<MusicApi.Shelf>> because = becauseYouPlayed(app);
            String nextAfter = firstNext;
            int loadedPages = 0;
            if (firstNext != null && sHome == home) {
                try {
                    MusicApi.HomePage page = MusicApi.home(app, null, firstNext);
                    shuffle(page.shelves);
                    extras.addAll(page.shelves);
                    nextAfter = page.next;
                    loadedPages = 1;
                } catch (Exception ignored) {
                    nextAfter = null;
                }
            }
            for (java.util.concurrent.Future<MusicApi.Shelf> row : because) {
                if (sHome != home) break;
                try {
                    MusicApi.Shelf shelf = row.get(5, java.util.concurrent.TimeUnit.SECONDS);
                    if (shelf != null) extras.add(shelf);
                } catch (Exception ignored) {
                }
            }
            if (sHome == home) {
                try {
                    for (MusicApi.Shelf shelf : moods.get(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        if (shelf.allMoods()) {
                            shelf.title = app.getString(R.string.meetune_mood);
                            shelf.moreBrowseId = "FEmusic_moods_and_genres";
                            shelf.moreParams = null;
                            extras.add(shelf);
                            break;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            List<MeeTuneAdapter.Row> rows = extras.isEmpty() ? java.util.Collections.emptyList()
                    : MeeTuneAdapter.rows(extras, false, false);
            String finalNext = nextAfter;
            int finalPages = loadedPages;
            MAIN.post(() -> {
                if (sHome != home) return;
                sHomeNext = finalNext;
                sHomePagesLoaded += finalPages;
                sHomeMoreLoading = false;
                if (!rows.isEmpty()) {
                    home.addAll(rows);
                    if (sHomeMore != null) sHomeMore.accept(rows);
                }
            });
        });
    }

    /** Lazy-loads the next continuation page of Home on demand as the user scrolls near the bottom. */
    static void loadMoreHome(Context context) {
        List<MeeTuneAdapter.Row> home = sHome;
        String token = sHomeNext;
        if (home == null || token == null || sHomeMoreLoading || sHomePagesLoaded >= HOME_PAGES) return;
        sHomeMoreLoading = true;
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            List<MeeTuneAdapter.Row> rows = null;
            String nextToken = null;
            try {
                MusicApi.HomePage page = MusicApi.home(app, null, token);
                shuffle(page.shelves);
                rows = MeeTuneAdapter.rows(page.shelves, false, false);
                nextToken = page.next;
            } catch (Exception ignored) {
            }
            List<MeeTuneAdapter.Row> loaded = rows;
            String finalNext = nextToken;
            MAIN.post(() -> {
                if (sHome != home) return;
                sHomeMoreLoading = false;
                sHomeNext = loaded != null ? finalNext : null;
                if (loaded != null && !loaded.isEmpty()) {
                    sHomePagesLoaded++;
                    home.addAll(loaded);
                    if (sHomeMore != null) sHomeMore.accept(loaded);
                }
            });
        });
    }

    private static void shuffle(List<MusicApi.Shelf> shelves) {
        // YouTube Music answers much the same Home each time: each row's picks come in a new order,
        // so every visit and every refresh looks new.
        for (MusicApi.Shelf shelf : shelves) {
            if (shelf.items != null && shelf.items.size() > 2) java.util.Collections.shuffle(shelf.items);
        }
    }

    /**
     * Home's rows for {@code then}: at once when MeeTube already has them for this account (an old
     * copy refreshes behind it, for next time), else when the load in flight lands (null: it failed).
     * {@code force}: a retry or an account switch, never the copy.
     */
    static void home(Activity owner, boolean force, java.util.function.Consumer<List<MeeTuneAdapter.Row>> then) {
        String account = account(owner);
        if (force) {
            sHome = null;
            sHomeNext = null;
            sHomePagesLoaded = 0;
            sHomeMoreLoading = false;
        } else if (sHome != null && account.equals(sHomeAccount)) {
            then.accept(sHome);
            prefetch(owner); // nothing while it's fresh
            return;
        }
        prefetch(owner);
        sHomeWaiting.add(() -> {
            if (owner.isFinishing() || owner.isDestroyed()) return;
            if (sHome != null && !account.equals(sHomeAccount)) {
                home(owner, true, then); // a load for the account before the switch landed
                return;
            }
            then.accept(sHome);
        });
    }

    /** YouTube Music's Home page 1 immediately (moods & radio recommendations append in background). */
    private static List<MusicApi.Shelf> home(Context context, MusicApi.HomePage[] first) throws Exception {
        first[0] = MusicApi.home(context, null, null);
        List<MusicApi.Shelf> shelves = first[0].shelves;
        shuffle(shelves);
        return shelves;
    }

    /**
     * Issue #372: rows from MeeTune's own History, no account needed: the radio of the last few songs
     * played (one per artist), the songs already in History left out. Asked at once, read after Home.
     */
    private static List<java.util.concurrent.Future<MusicApi.Shelf>> becauseYouPlayed(Context context) {
        List<java.util.concurrent.Future<MusicApi.Shelf>> rows = new ArrayList<>();
        List<MusicApi.Shelf> history = history(context);
        if (history.isEmpty()) return rows;
        List<MusicApi.Item> played = history.get(0).items;
        java.util.Set<String> heard = new java.util.HashSet<>();
        for (MusicApi.Item item : played) heard.add(item.videoId);
        java.util.Set<String> artists = new java.util.HashSet<>();
        for (int i = 0; i < played.size() && i < 20 && rows.size() < 2; i++) {
            MusicApi.Item seed = played.get(i);
            if (seed.title == null || MeeTuneLocal.is(seed.videoId)) continue;
            if (!artists.add(seed.artist != null ? seed.artist.toLowerCase(java.util.Locale.ROOT) : seed.videoId)) continue;
            rows.add(WORKER.submit(() -> {
                MusicApi.Shelf shelf = new MusicApi.Shelf();
                shelf.strapline = context.getString(R.string.meetune_because_played);
                shelf.title = songName(seed.title);
                for (MusicApi.Item item : MusicApi.radio(context, seed.videoId, "RDAMVM" + seed.videoId)) {
                    if (!heard.contains(item.videoId) && shelf.items.size() < 12) shelf.items.add(item);
                }
                return shelf.items.size() >= 4 ? shelf : null;
            }));
        }
        return rows;
    }

    /** "The Weeknd - Blinding Lights (Official Video)" -> "Blinding Lights": a row title that fits. */
    static String songName(String title) {
        String name = title.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", "").trim();
        int dash = name.indexOf(" - ");
        if (dash > 0 && dash + 3 < name.length()) name = name.substring(dash + 3).trim();
        return name.isEmpty() ? title : name;
    }

    /** Home filtered by one of its top chips: its first pages, all at once (a chip's Home is short). */
    static List<MeeTuneAdapter.Row> homeChip(Context context, String params) throws Exception {
        MusicApi.HomePage page = MusicApi.home(context, params, null);
        List<MusicApi.Shelf> shelves = new ArrayList<>(page.shelves);
        for (int i = 0; i < 2 && page.next != null; i++) { // ponytail: 2 more pages up front, no paging on scroll
            page = MusicApi.home(context, null, page.next);
            shelves.addAll(page.shelves);
        }
        shuffle(shelves);
        return MeeTuneAdapter.rows(shelves, false, true);
    }

    static <T> void run(Activity owner, Task<T> task, Result<T> result) {
        WORKER.execute(() -> {
            T value = null;
            Exception error = null;
            try {
                value = task.run();
            } catch (Exception e) {
                error = e;
            }
            T finalValue = value;
            Exception finalError = error;
            MAIN.post(() -> {
                if (!owner.isFinishing() && !owner.isDestroyed()) result.done(finalValue, finalError);
            });
        });
    }

    static void play(Context context, MusicApi.Item item) {
        play(context, item, 0);
    }

    /** Plays {@code item} from {@code positionMs} (0: its start, or where MeeTube last left it). */
    static void play(Context context, MusicApi.Item item, long positionMs) {
        play(context, item, positionMs, null);
    }

    /**
     * Plays {@code item} with {@code then} queued after it (a page's songs: Downloads, Cached, Phone music).
     * The queue is built before the open: songs queued after it went in ahead of the opened one, which then
     * joined at the end, so nothing came next (and offline the radio has nothing either).
     */
    static void play(Context context, MusicApi.Item item, long positionMs, @Nullable List<MusicApi.Item> then) {
        if (item.videoId == null) return;
        ITEMS.put(item.videoId, item);
        if (item.art != null) ART.put(item.videoId, item.art);
        Video video = video(item);
        offline(context, video);
        sPlaylistId = video.playlistId;
        sVideoId = item.videoId;
        SONGS.add(item.videoId);
        video.pendingPosMs = positionMs;
        if (then != null && !then.isEmpty()) {
            com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist playlist =
                    com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist.instance();
            playlist.clear();
            playlist.setCurrent(video);
            for (MusicApi.Item song : then) queue(context, song, false);
            video.fromQueue = true; // already the queue's current: the open doesn't add it again
        }
        PlaybackPresenter.instance(context).openVideo(video);
    }

    // ------------------------------------------------------------------ MEETUNE(video song)
    // Play video song: the song's video plays as the song, its picture where the cover sits in MeeTune's
    // player (Convert to video instead leaves MeeTune for MeeTube's player).

    /** Ids playing as video songs. */
    private static final java.util.Set<String> VIDEO_SONGS = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /** A video song is being found or opened: MeeTune's player sweeps a light along its seek bar meanwhile. */
    public static volatile boolean sVideoSongLoading;
    private static long sVideoSongLoadingAt;

    public static boolean videoSongLoading() {
        return sVideoSongLoading && android.os.SystemClock.elapsedRealtime() - sVideoSongLoadingAt < 20_000;
    }

    /** Where the playing song is now, from the media session (its last position plus the time since, when playing). */
    private static long playingAt() {
        android.support.v4.media.session.MediaSessionCompat session = com.newtube.mobile.ui.playback.NowPlayingWidget.session();
        android.support.v4.media.session.PlaybackStateCompat state = session != null ? session.getController().getPlaybackState() : null;
        if (state == null) return 0;
        long at = state.getPosition();
        if (state.getState() == android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING) {
            at += (long) ((android.os.SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        return Math.max(0, at);
    }

    /** "Artist • 1.2M views • 3:45" -> 1200000; 0 when it says none. */
    static double views(@Nullable String subtitle) {
        if (subtitle == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([\\d.,]+)\\s*([KMB]?)\\s+views?", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(subtitle);
        if (!m.find()) return 0;
        double n;
        try {
            n = Double.parseDouble(m.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
        switch (m.group(2).toUpperCase(java.util.Locale.US)) {
            case "K": return n * 1e3;
            case "M": return n * 1e6;
            case "B": return n * 1e9;
            default: return n;
        }
    }

    public static boolean isVideoSong(@Nullable Video video) {
        return video != null && VIDEO_SONGS.contains(video.videoId);
    }

    /** Each video song's song, for Hide video song. */
    private static final java.util.Map<String, MusicApi.Item> VIDEO_SONG_OF =
            java.util.Collections.synchronizedMap(new java.util.HashMap<>());

    /** {@code videoId} plays now as a video song (the menu then offers Hide video song). */
    static boolean playingVideoSong(@Nullable String videoId) {
        return videoId != null && videoId.equals(sVideoId) && VIDEO_SONGS.contains(videoId);
    }

    /** Back to the song as it was (its cover or canvas), from where the video is. */
    static void hideVideoSong(Activity activity, MusicApi.Item item) {
        MusicApi.Item song = VIDEO_SONG_OF.remove(item.videoId);
        VIDEO_SONGS.remove(item.videoId);
        play(activity, song != null ? song : item, playingAt());
    }

    /** The official music video when YouTube Music pairs one, else the first video a search for it finds. */
    static void playVideoSong(Activity activity, MusicApi.Item item) {
        if (item.videoId == null) return;
        sVideoSongLoading = true;
        sVideoSongLoadingAt = android.os.SystemClock.elapsedRealtime();
        run(activity, () -> {
            String id = MusicApi.musicVideo(activity, item.videoId);
            if (id != null) return id;
            String artist = item.artist != null ? item.artist : artist(item.subtitle);
            // The most watched of the first few results named like the song: the first alone was a 12-view re-upload.
            String want = MeeTuneCanvas.normal(item.title.replaceFirst("\\s*[(\\[].*$", ""));
            String best = null;
            double most = -1;
            int seen = 0;
            for (MusicApi.Shelf shelf : MusicApi.search(activity, item.title + (artist != null ? " " + artist : ""),
                    MusicApi.FILTERS[2])) {
                for (MusicApi.Item found : shelf.items) {
                    if (found.videoId == null || seen++ >= 6) continue;
                    if (!want.isEmpty() && !MeeTuneCanvas.words(MeeTuneCanvas.normal(found.title), want)) continue;
                    double views = views(found.subtitle);
                    if (views > most) {
                        most = views;
                        best = found.videoId;
                    }
                }
            }
            return best;
        }, (id, error) -> {
            if (id == null) {
                sVideoSongLoading = false;
                com.newtube.mobile.ui.common.MobileSnackbar.show(activity, R.string.meetune_video_song_none);
                return;
            }
            MusicApi.Item song = new MusicApi.Item();
            song.title = item.title;
            song.subtitle = item.subtitle;
            song.artist = item.artist;
            song.artistId = item.artistId;
            song.album = item.album;
            song.albumId = item.albumId;
            song.art = item.art;
            song.videoId = id;
            if (VIDEO_SONGS.contains(id) && id.equals(sVideoId)) sVideoSongLoading = false; // already on: no new first frame
            VIDEO_SONGS.add(id);
            VIDEO_SONG_OF.put(id, item);
            play(activity, song, item.videoId.equals(sVideoId) ? playingAt() : 0);
        });
    }

    // ------------------------------------------------------------------ MEETUNE(resume)
    // The last song and where it was, kept when MeeTune closes (and over a restart): MeeTune's pill
    // and its widgets show it paused, and play goes on from there.

    @Nullable
    private static String sResumeSaved;
    private static long sResumeAt;

    /** From the player's session sync: a song changing or pausing is saved at once, a playing one every 10 s. */
    public static void saveResume(Context context, Video video, long positionMs, long durationMs, boolean playing) {
        if (video == null || video.videoId == null || video.isLive) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (video.videoId.equals(sResumeSaved) && playing && now - sResumeAt < 10_000) return;
        sResumeSaved = video.videoId;
        sResumeAt = now;
        // At its end: the next time it starts over, not on its last second.
        long at = durationMs > 0 && positionMs > durationMs - 3_000 ? 0 : Math.max(0, positionMs);
        try {
            prefs(context).edit().putString("resume", new org.json.JSONObject()
                    .put("v", video.videoId).put("t", video.title).put("a", video.author).put("art", art(video))
                    .put("pos", at).put("dur", Math.max(0, durationMs)).toString()).apply();
        } catch (org.json.JSONException ignored) {
        }
    }

    /** Clears the saved resume song so the mini player stays closed when dismissed. */
    static void clearResume(Context context) {
        sResumeSaved = null;
        sResumeAt = 0;
        prefs(context).edit().remove("resume").apply();
    }

    /** The saved song ({@code v, t, a, art, pos, dur}), or null. */
    @Nullable
    static org.json.JSONObject resumeState(Context context) {
        try {
            String saved = prefs(context).getString("resume", null);
            return saved != null ? new org.json.JSONObject(saved) : null;
        } catch (org.json.JSONException e) {
            return null;
        }
    }

    /** The saved song as a video, its cover known to {@link #art}. */
    static Video resumeVideo(org.json.JSONObject state) {
        Video video = Video.from(state.optString("v"));
        video.title = state.optString("t");
        video.author = state.optString("a");
        String art = state.optString("art", null);
        if (art != null) ART.put(video.videoId, art);
        return video;
    }

    /** Plays the saved song from where it was. */
    public static void resume(Context context) {
        org.json.JSONObject state = resumeState(context);
        if (state == null) return;
        MusicApi.Item item = new MusicApi.Item();
        item.videoId = state.optString("v");
        item.title = state.optString("t");
        item.subtitle = state.optString("a");
        item.art = state.optString("art", null);
        play(context, item, state.optLong("pos"));
    }

    /** Start radio: the song plays with its own radio as Up next, even when it is the song playing now. */
    static void startRadio(Activity activity, MusicApi.Item item) {
        if (item.videoId == null) return;
        sFreshRadio = item.videoId;
        boolean playing = item.videoId.equals(sVideoId);
        play(activity, item);
        if (playing) learn(activity, video(item)); // the player asks only when the song changes
    }

    /** The song's menu's Play next ({@code next}) or Add to queue: MeeTube's playback queue, in the music look. */
    static void queue(Context context, MusicApi.Item item, boolean next) {
        if (item.videoId == null) return;
        ITEMS.put(item.videoId, item);
        if (item.art != null) ART.put(item.videoId, item.art);
        Video video = video(item);
        offline(context, video);
        video.fromQueue = true;
        QUEUED.add(item.videoId);
        com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist playlist =
                com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist.instance();
        if (next) playlist.next(video); else playlist.add(video);
    }

    /** A song downloaded on this phone plays from its file: offline too, and with no data used. */
    private static void offline(Context context, Video video) {
        if (VIDEO_SONGS.contains(video.videoId)) { // the file is its sound alone: a video song streams
            video.localUri = null;
            return;
        }
        if (MeeTuneLocal.is(video.videoId)) { // a song on the phone (Library's Phone music)
            video.localUri = MeeTuneLocal.uri(video.videoId);
            return;
        }
        video.localUri = com.newtube.mobile.downloads.DownloadsBridge.instance(context).localSongUri(video.videoId);
        // Else a song whole in the cache (Library's Cached songs) plays from it: no network needed.
        if (video.localUri == null) video.localUri = MeeTuneSongCache.cachedUri(context, video.videoId);
    }

    /** What MeeTune knows of a song (title, artist, cover), or null. */
    @Nullable
    static MusicApi.Item known(String videoId) {
        return ITEMS.get(videoId);
    }

    /** Songs already met in a YouTube Music queue fetched for the player (their art and links are known). */
    private static final java.util.Set<String> RADIO = new java.util.HashSet<>();
    /** The song Start radio was picked on, until its radio is fetched. */
    @Nullable private static String sFreshRadio;
    /** The last queue fetched, in order. */
    private static final List<String> sBatch = new java.util.ArrayList<>();
    /** Songs played lately (newest last): never picked as next again, so a radio can't bounce A, B, A, B. */
    private static final java.util.LinkedHashSet<String> PLAYED = new java.util.LinkedHashSet<>();

    private static void played(String id) {
        synchronized (PLAYED) {
            PLAYED.remove(id);
            PLAYED.add(id);
            if (PLAYED.size() > 200) PLAYED.remove(PLAYED.iterator().next());
        }
    }

    private static boolean wasPlayed(String id) {
        synchronized (PLAYED) {
            return PLAYED.contains(id);
        }
    }

    /**
     * Issue #372: songs a radio should not bring back, kept across launches: the last songs in
     * History and the songs skipped in their first 30 s. The radio's own picks lean on what the
     * account played, so without this a fresh launch replays yesterday's songs first.
     */
    private static final java.util.Set<String> AVOID = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static boolean sAvoidLoaded;
    private static final int AVOID_HISTORY = 30;
    private static final int SKIPS_MAX = 100;
    @Nullable private static String sPlayingId;
    private static long sPlayingSince;

    private static void loadAvoid(Context context) {
        if (sAvoidLoaded) return;
        sAvoidLoaded = true;
        try {
            org.json.JSONArray history = new org.json.JSONArray(prefs(context).getString("history", "[]"));
            for (int i = 0; i < history.length() && i < AVOID_HISTORY; i++) {
                org.json.JSONObject o = history.optJSONObject(i);
                if (o != null) AVOID.add(o.optString("v"));
            }
            org.json.JSONArray skips = new org.json.JSONArray(prefs(context).getString("skips", "[]"));
            for (int i = 0; i < skips.length(); i++) AVOID.add(skips.optString(i));
        } catch (org.json.JSONException ignored) {
        }
    }

    /** {@code id} starts playing: the song before it, left within 30 s, counts as skipped. */
    private static void noteSkip(Context context, String id) {
        if (id.equals(sPlayingId)) return;
        String before = sPlayingId;
        long heard = android.os.SystemClock.elapsedRealtime() - sPlayingSince;
        sPlayingId = id;
        sPlayingSince = android.os.SystemClock.elapsedRealtime();
        if (before == null || heard >= 30_000 || MeeTuneLocal.is(before)) return;
        AVOID.add(before);
        try {
            org.json.JSONArray old = new org.json.JSONArray(prefs(context).getString("skips", "[]"));
            org.json.JSONArray now = new org.json.JSONArray().put(before);
            for (int i = 0; i < old.length() && now.length() < SKIPS_MAX; i++) {
                if (!before.equals(old.optString(i))) now.put(old.optString(i));
            }
            prefs(context).edit().putString("skips", now.toString()).apply();
        } catch (org.json.JSONException ignored) {
        }
    }

    /**
     * The YouTube Music radio's songs after {@code current} (its Up next, and what plays next), the
     * video twin of a song left out; empty for a MeeTube video or before the radio is in. Songs
     * played lately or skipped are left out, unless that leaves nothing.
     */
    public static List<Video> upNext(@Nullable Video current) {
        List<Video> out = upNext(current, true);
        return out.isEmpty() ? upNext(current, false) : out;
    }

    private static List<Video> upNext(@Nullable Video current, boolean avoid) {
        List<Video> out = new java.util.ArrayList<>();
        if (!isMusic(current)) return out;
        int at = sBatch.indexOf(current.videoId);
        if (at < 0) return out;
        MusicApi.Item playing = ITEMS.get(current.videoId);
        String last = playing != null ? playing.title : current.title;
        for (int i = at + 1; i < sBatch.size(); i++) {
            MusicApi.Item item = ITEMS.get(sBatch.get(i));
            if (item == null || item.videoId == null || (last != null && last.equals(item.title))
                    || wasPlayed(item.videoId) || (avoid && AVOID.contains(item.videoId))) continue;
            last = item.title;
            out.add(video(item));
        }
        return out;
    }

    /** The queue page's remove on an AutoPlay song: it leaves the radio's Up next. */
    public static void dropUpNext(String videoId) {
        sBatch.remove(videoId);
    }

    /** The queue page's drag: the AutoPlay songs {@code videoIds} take their old places in this new order. */
    public static void reorderUpNext(List<String> videoIds) {
        int[] slots = new int[videoIds.size()];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = sBatch.indexOf(videoIds.get(i));
            if (slots[i] < 0) return; // a new batch came in meanwhile
        }
        java.util.Arrays.sort(slots);
        for (int i = 0; i < slots.length; i++) sBatch.set(slots[i], videoIds.get(i));
    }

    /** Shuffle: the radio's songs after {@code id} in a new order (Up next shows it, and plays it). */
    private static void shuffleAfter(String id) {
        int at = sBatch.indexOf(id);
        if (at >= 0 && at + 2 < sBatch.size()) java.util.Collections.shuffle(sBatch.subList(at + 1, sBatch.size()));
    }

    /** Not in the last queue, or among its last three: time to ask for the songs after it. */
    private static boolean lastOfBatch(String id) {
        int at = sBatch.indexOf(id);
        return at < 0 || at >= sBatch.size() - 3;
    }

    /**
     * The playing song's album and artist (the player's menu's Open album and Open artist), and the
     * queue YouTube Music builds around it: each song's square art, title and links, so a radio's
     * next songs show their album covers, not their videos' stills, as soon as they play. Asked once
     * per batch: a song from the last queue fetched asks nothing more until the queue runs past it.
     */
    public static void learn(Activity activity, Video video) {
        if (video == null || video.videoId == null) return;
        sApp = activity.getApplicationContext();
        String id = video.videoId;
        loadAvoid(activity);
        noteSkip(activity, id);
        played(id);
        if (MeeTuneLocal.is(id)) return; // a song on the phone has no YouTube Music radio
        MusicApi.Item known = ITEMS.get(id);
        boolean knowsSong = known != null && known.albumId != null && known.artistId != null;
        // A new queue only when this one runs out: another fetched mid-queue (for a song's album) is
        // that song's own radio, which leads back to the song before it.
        boolean fresh = id.equals(sFreshRadio); // Start radio: the song's own radio, wherever the queue was
        if (fresh) sFreshRadio = null;
        boolean refill = fresh || lastOfBatch(id) || upNext(video, true).isEmpty(); // or all that is left has played or was skipped
        if (!fresh && knowsSong && RADIO.contains(id) && !refill) return;
        String playlistId = video.playlistId;
        run(activity, () -> MusicApi.radio(activity, id, playlistId), (queue, error) -> {
            if (queue == null || queue.isEmpty()) return;
            MusicApi.Item found = null;
            if (refill) sBatch.clear();
            for (MusicApi.Item song : queue) {
                RADIO.add(song.videoId);
                if (refill) sBatch.add(song.videoId);
                if (song.videoId.equals(id)) {
                    if (found == null) found = song;
                    continue;
                }
                if (!ITEMS.containsKey(song.videoId)) ITEMS.put(song.videoId, song);
                if (song.art != null && !ART.containsKey(song.videoId)) ART.put(song.videoId, song.art);
            }
            if (refill && playMode(activity) == PLAY_MODES[1]) shuffleAfter(id);
            // The next songs' covers onto the phone now: a skip, however quick, finds its cover there.
            int ahead = 0;
            for (Video next : upNext(video)) {
                if (ahead++ == 6) break;
                com.bumptech.glide.Glide.with(activity.getApplicationContext()).downloadOnly().load(art(next)).preload();
            }
            if (found == null) return;
            MusicApi.Item item = ITEMS.get(id);
            if (item == null) {
                item = item(video);
                ITEMS.put(id, item);
            }
            if (item.albumId == null) {
                item.albumId = found.albumId;
                item.album = found.album;
            }
            if (item.artistId == null) item.artistId = found.artistId;
            if (item.artist == null) item.artist = found.artist;
            if (found.art != null && (!ART.containsKey(id) || ART.get(id) == null
                    || (!ART.get(id).contains("googleusercontent.com") && found.art.contains("googleusercontent.com")))) {
                ART.put(id, found.art);
                item.art = found.art;
            }
        });
    }

    /** Standalone music app: play the song with video inside the music player (never open YouTube video mode). */
    static void watch(Context context, MusicApi.Item item) {
        if (item == null || item.videoId == null) return;
        if (context instanceof Activity) {
            playVideoSong((Activity) context, item);
        } else {
            play(context, item);
        }
    }

    /** Remove from cache: the song's streams the player kept on disk; how many it found (0: none cached). */
    static int uncache(Context context, String videoId) {
        com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo info =
                com.liskovsoft.youtubeapi.service.YouTubeMediaItemService.instance().getFormatInfoObserve(videoId).blockingFirst();
        List<String> urls = new java.util.ArrayList<>();
        if (info != null && info.getAdaptiveFormats() != null) {
            for (com.liskovsoft.mediaserviceinterfaces.data.MediaFormat format : info.getAdaptiveFormats()) urls.add(format.getUrl());
        }
        return com.newtube.mobile.player.Media3PlayerCache.remove(context, urls);
    }

    /** A song as MeeTube's video: what plays it, and what its Add to playlist saves. */
    static Video video(MusicApi.Item item) {
        Video video = Video.from(item.videoId);
        video.title = item.title;
        video.author = artist(item.subtitle);
        video.cardImageUrl = item.art;
        video.playlistId = item.playlistId != null ? item.playlistId
                : MeeTuneLocal.is(item.videoId) ? null : "RDAMVM" + item.videoId;
        return video;
    }

    /** "Artist • Album • 3:21" -> "Artist". */
    static String artist(@Nullable String subtitle) {
        if (subtitle == null) return null;
        int dot = subtitle.indexOf(" • ");
        return dot > 0 ? subtitle.substring(0, dot) : subtitle;
    }

    /** The Library's Downloads card and page: not a YouTube Music page, read off this phone's downloads. */
    static final String DOWNLOADS = "meetune:downloads";
    /** The Library's Cached songs card and page: the songs whole in the player's cache (MeeTuneSongCache). */
    static final String CACHED = "meetune:cached";

    /** The song's MeeTune download (done, coming or failed), or null when it has none. */
    @androidx.annotation.Nullable
    static com.newtube.mobile.downloads.DownloadItem songDownload(Context context, String videoId) {
        for (com.newtube.mobile.downloads.DownloadItem download
                : com.newtube.mobile.downloads.DownloadRegistry.instance(context).items()) {
            if (download.song && download.videoId != null && download.videoId.equals(videoId)) return download;
        }
        return null;
    }

    /** A download's state on its song: the subtitle, and for the cover how far it is and how fast. */
    static void fillDownload(Context context, MusicApi.Item item, com.newtube.mobile.downloads.DownloadItem download) {
        boolean coming = !download.isDone() && !download.isFailed();
        int percent = Math.max(0, download.progressPercent());
        boolean moving = download.state == com.newtube.mobile.downloads.DownloadItem.STATE_DOWNLOADING
                && download.bytesPerSec >= 1f;
        String state = download.isFailed() ? context.getString(R.string.meetune_download_failed)
                : !coming ? null : context.getString(R.string.meetune_downloading, percent);
        long left = moving ? download.secondsLeft() : -1;
        if (left >= 0) {
            state += " • " + context.getString(R.string.mobile_download_time_left,
                    left >= 3600 ? left / 3600 + ":" + String.format(java.util.Locale.ROOT, "%02d:%02d", left / 60 % 60, left % 60)
                            : left / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", left % 60));
        }
        item.subtitle = state == null ? download.author
                : download.author != null ? download.author + " • " + state : state;
        item.downloadPercent = coming ? percent : -1;
        item.downloadSpeed = moving
                ? com.newtube.mobile.downloads.DownloadOptions.formatBytes(Math.round(download.bytesPerSec)) + "/s" : null;
    }

    /**
     * The downloaded songs to queue after {@code videoId} when it is one of them: those after it on the
     * Downloads page, then those before it. Empty when it is not downloaded.
     */
    static List<MusicApi.Item> downloadsAfter(Context context, @Nullable String videoId) {
        List<MusicApi.Item> done = new java.util.ArrayList<>();
        com.newtube.mobile.downloads.DownloadsBridge bridge = com.newtube.mobile.downloads.DownloadsBridge.instance(context);
        for (MusicApi.Shelf shelf : downloads(context)) {
            if (shelf.header) continue;
            for (MusicApi.Item item : shelf.items) {
                if (item.videoId != null && bridge.localSongUri(item.videoId) != null) done.add(item);
            }
        }
        int at = -1;
        for (int i = 0; i < done.size(); i++) if (done.get(i).videoId.equals(videoId)) at = i;
        List<MusicApi.Item> then = new java.util.ArrayList<>();
        if (at < 0) return then;
        for (int i = 1; i < done.size(); i++) then.add(done.get((at + i) % done.size()));
        return then;
    }

    /** The songs downloaded from MeeTune, newest first, one shelf; a song still coming says how far it is. */
    static List<MusicApi.Shelf> downloads(Context context) {
        MusicApi.Shelf shelf = new MusicApi.Shelf();
        for (com.newtube.mobile.downloads.DownloadItem download
                : com.newtube.mobile.downloads.DownloadRegistry.instance(context).itemsNewestFirst()) {
            if (!download.song) continue;
            MusicApi.Item item = new MusicApi.Item();
            item.kind = MusicApi.SONG;
            item.videoId = download.videoId;
            item.title = download.title;
            item.artist = download.author;
            fillDownload(context, item, download);
            item.art = download.thumbPath != null && new java.io.File(download.thumbPath).exists()
                    ? download.thumbPath : download.thumbUrl;
            if (com.liskovsoft.smartyoutubetv2.common.utils.LoadFailure.hasValidatedNetwork(context)) {
                com.newtube.mobile.downloads.DownloadJob.upgradeCover(context, download);
            }
            if (download.durationMs > 0) {
                long s = download.durationMs / 1000;
                item.duration = s / 60 + ":" + String.format(java.util.Locale.US, "%02d", s % 60);
            }
            shelf.items.add(item);
        }
        List<MusicApi.Shelf> shelves = new java.util.ArrayList<>();
        if (!shelf.items.isEmpty()) {
            // A playlist's head: Play, Shuffle and its menu (Select, Cancel all), the cover the newest song's.
            MusicApi.Shelf head = new MusicApi.Shelf();
            head.header = true;
            MusicApi.Item top = new MusicApi.Item();
            top.title = context.getString(R.string.meetune_downloads);
            top.meta = context.getString(R.string.meetune_car_songs, shelf.items.size());
            head.items.add(top);
            shelves.add(head);
            shelves.add(shelf);
        }
        return shelves;
    }

    /** The Library's History card and page: the songs played in MeeTune, on this phone only. */
    static final String HISTORY = "meetune:history";
    private static final int HISTORY_MAX = 200;

    /** The music player opened {@code video}: it goes to the top of MeeTune's History. */
    /** MeeTune's screen, told when a song lands in History (its History page reloads). */
    @Nullable
    static Runnable sHistoryChanged;
    @Nullable
    private static String sLastRemembered;

    private static final java.util.Map<String, String> DURATIONS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> DURATIONS_PENDING = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<>());

    public static void rememberDuration(@Nullable String videoId, @Nullable String duration) {
        if (videoId != null && duration != null && !duration.isEmpty()) {
            DURATIONS.put(videoId, duration);
        }
    }

    @Nullable
    public static String knownDuration(@Nullable String videoId) {
        if (videoId == null) return null;
        String d = DURATIONS.get(videoId);
        if (d != null && !d.isEmpty()) return d;
        MusicApi.Item item = ITEMS.get(videoId);
        return item != null && item.duration != null && !item.duration.isEmpty() ? item.duration : null;
    }

    /**
     * Fills missing durations for playable items across any page (Home, Explore, Library, History, etc.)
     * using cached values first and a single batched music/get_queue call for unknown IDs.
     */
    static void resolveDurations(Context context, List<MusicApi.Item> items, Runnable onUpdated) {
        if (items == null || items.isEmpty()) return;
        List<String> missing = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        boolean filledSync = false;
        for (MusicApi.Item item : items) {
            if (item == null || item.videoId == null) continue;
            if (item.duration != null && !item.duration.isEmpty()) {
                DURATIONS.put(item.videoId, item.duration);
                continue;
            }
            String cached = knownDuration(item.videoId);
            if (cached != null) {
                item.duration = cached;
                filledSync = true;
            } else if (seen.add(item.videoId) && DURATIONS_PENDING.add(item.videoId)) {
                missing.add(item.videoId);
            }
        }
        if (filledSync) MAIN.post(onUpdated);
        if (missing.isEmpty()) return;
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                for (int from = 0; from < missing.size(); from += 40) {
                    List<String> batch = missing.subList(from, Math.min(missing.size(), from + 40));
                    java.util.Map<String, String> found = MusicApi.fetchDurations(app, batch);
                    boolean any = false;
                    for (java.util.Map.Entry<String, String> e : found.entrySet()) {
                        DURATIONS.put(e.getKey(), e.getValue());
                    }
                    for (MusicApi.Item item : items) {
                        if (item != null && item.videoId != null && (item.duration == null || item.duration.isEmpty())) {
                            String d = DURATIONS.get(item.videoId);
                            if (d != null) {
                                item.duration = d;
                                any = true;
                            }
                        }
                    }
                    if (any) MAIN.post(onUpdated);
                }
            } catch (Exception ignored) {
            } finally {
                DURATIONS_PENDING.removeAll(missing);
            }
        });
    }

    public static void remember(Context context, Video video) {
        if (video == null || video.videoId == null || video.videoId.equals(sLastRemembered)) return;
        MusicApi.Item item = item(video);
        String dur = item.duration != null ? item.duration : knownDuration(video.videoId);
        remember(context, video.videoId, item.title, item.artist != null ? item.artist : artist(item.subtitle), art(video), dur);
    }

    static void remember(Context context, String videoId, @Nullable String title, @Nullable String artist,
                         @Nullable String art) {
        remember(context, videoId, title, artist, art, knownDuration(videoId));
    }

    /** A song played in MeeTune (the phone's player or the car's) goes to the top of History. Main thread. */
    static void remember(Context context, String videoId, @Nullable String title, @Nullable String artist,
                         @Nullable String art, @Nullable String duration) {
        if (videoId.equals(sLastRemembered)) return;
        sLastRemembered = videoId;
        if (duration != null && !duration.isEmpty()) rememberDuration(videoId, duration);
        // Issue #340: YouTube Music's History is the account's YouTube History, so Settings' "Don't save" stops it too.
        if (syncingHistory(context) && com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData.instance(context).isHistorySaved()) { // as music.youtube.com does
            Context app = context.getApplicationContext();
            WORKER.execute(() -> {
                try {
                    MusicApi.addToHistory(app, videoId);
                    android.util.Log.d("MeeTune", "History synced: " + videoId);
                } catch (Exception e) {
                    android.util.Log.w("MeeTune", "History sync failed: " + e.getMessage());
                }
            });
        }
        try {
            org.json.JSONArray old = new org.json.JSONArray(prefs(context).getString("history", "[]"));
            org.json.JSONArray now = new org.json.JSONArray();
            org.json.JSONObject entry = new org.json.JSONObject().put("v", videoId).put("t", title).put("a", artist).put("art", art);
            if (duration != null && !duration.isEmpty()) entry.put("d", duration);
            now.put(entry);
            for (int i = 0; i < old.length() && now.length() < HISTORY_MAX; i++) {
                org.json.JSONObject o = old.optJSONObject(i);
                if (o != null && !videoId.equals(o.optString("v"))) now.put(o);
            }
            prefs(context).edit().putString("history", now.toString()).apply();
            Runnable changed = sHistoryChanged;
            if (changed != null) MAIN.post(changed);
        } catch (org.json.JSONException ignored) {
        }
    }

    static List<MusicApi.Shelf> history(Context context) {
        MusicApi.Shelf shelf = new MusicApi.Shelf();
        try {
            org.json.JSONArray saved = new org.json.JSONArray(prefs(context).getString("history", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                org.json.JSONObject o = saved.getJSONObject(i);
                MusicApi.Item item = new MusicApi.Item();
                item.kind = MusicApi.SONG;
                item.videoId = o.optString("v");
                item.title = o.optString("t", null);
                item.artist = o.optString("a", null);
                item.subtitle = item.artist;
                item.art = o.optString("art", null);
                item.duration = o.optString("d", null);
                if (item.duration != null && item.duration.isEmpty()) item.duration = null;
                if (item.duration != null) rememberDuration(item.videoId, item.duration);
                shelf.items.add(item);
            }
        } catch (org.json.JSONException ignored) {
        }
        List<MusicApi.Shelf> shelves = new java.util.ArrayList<>();
        if (!shelf.items.isEmpty()) shelves.add(shelf);
        return shelves;
    }

    /** The playing song as MeeTune knows it; a radio's next song only by its video's title, artist and cover. */
    static MusicApi.Item item(Video video) {
        MusicApi.Item known = ITEMS.get(video.videoId);
        if (known != null) return known;
        MusicApi.Item item = new MusicApi.Item();
        item.videoId = video.videoId;
        item.title = video.getTitle();
        item.subtitle = video.getAuthor();
        item.art = art(video);
        item.playlistId = video.playlistId;
        return item;
    }

    /** Not a browse id: the music player's Equalizer row, MeeTune's Equalizer page on return. */
    static final String EQUALIZER = "meetune:equalizer";

    /** Songs liked from the music player this run (YouTube Music's like, not MeeTube's video like). */
    private static final java.util.Set<String> LIKED = new java.util.HashSet<>();

    /** The song just opened: whether this account already likes it on YouTube Music. */
    public static void checkLike(Activity a, @Nullable String videoId, Runnable changed) {
        if (videoId == null || !MusicApi.signedIn(a)) return;
        run(a, () -> MusicApi.liked(a, videoId), (liked, error) -> {
            if (liked == null) return;
            if (liked) LIKED.add(videoId); else LIKED.remove(videoId);
            changed.run();
        });
    }

    public static boolean liked(@Nullable String videoId) {
        return videoId != null && LIKED.contains(videoId);
    }

    /** The music player's heart: likes the song on YouTube Music, or takes the like back. */
    public static void toggleLike(Activity a, @Nullable String videoId, Runnable changed) {
        if (videoId == null) return;
        if (!MusicApi.signedIn(a)) {
            com.newtube.mobile.ui.common.MobileSnackbar.show(a, R.string.meetune_rate_sign_in);
            return;
        }
        boolean like = !LIKED.contains(videoId);
        if (like) LIKED.add(videoId); else LIKED.remove(videoId);
        changed.run();
        run(a, () -> MusicApi.rate(a, videoId, like ? "like" : "removelike"), (ok, error) -> {
            if (ok == null) { // back as it was
                if (like) LIKED.remove(videoId); else LIKED.add(videoId);
                changed.run();
            }
            com.newtube.mobile.ui.common.MobileSnackbar.show(a, ok == null ? R.string.meetune_rate_failed
                    : like ? R.string.meetune_liked_done : R.string.meetune_unliked);
        });
    }

    static void openOnReturn(String browseId) {
        sOpenOnReturn = browseId;
    }

    @Nullable
    static String takeOpenOnReturn() {
        String browseId = sOpenOnReturn;
        sOpenOnReturn = null;
        return browseId;
    }

    /** A song picked from the music player's Up next stays in the music look. */
    public static void keep(Video video) {
        if (video != null) {
            sVideoId = video.videoId;
            SONGS.add(video.videoId);
        }
    }

    /** Standalone music app: every track plays in the music player. */
    public static boolean isMusic(@Nullable Video video) {
        return video != null;
    }

    /** The player's cover: crisp 1200px square art when known, else video's card image or maxres still. */
    public static String art(Video video) {
        String art = ART.get(video.videoId);
        if (art != null && !art.isEmpty()) return MusicApi.sized(art, 1200);
        if (video.cardImageUrl != null && !video.cardImageUrl.isEmpty()) {
            return MusicApi.sized(video.cardImageUrl, 1200);
        }
        return "https://i.ytimg.com/vi/" + video.videoId + "/maxresdefault.jpg";
    }

    /** True when {@code videoId} is a local phone audio file ({@code local:...}). */
    public static boolean isLocalSong(@Nullable String videoId) {
        return MeeTuneLocal.is(videoId);
    }

    /** Decodes crisp embedded art for a local phone song off the main thread. */
    @Nullable
    public static android.graphics.Bitmap decodeLocalArt(Context context, @Nullable Video video, int maxPx) {
        if (video == null || !MeeTuneLocal.is(video.videoId)) return null;
        String uri = video.localUri != null ? video.localUri : MeeTuneLocal.uri(video.videoId);
        return MeeTuneLocal.decodeHighResArt(context, uri, maxPx);
    }

    @Nullable
    private static java.lang.ref.WeakReference<MeeTuneMiniPill> sPill;
    private static final android.graphics.Rect sPillArt = new android.graphics.Rect();
    private static final android.graphics.Rect sPillText = new android.graphics.Rect();

    @Nullable
    private static MeeTuneMiniPill pill() {
        MeeTuneMiniPill pill = sPill != null ? sPill.get() : null;
        // only when the music player minimizes into MeeTune (not into a MeeTube screen over it)
        return pill != null && com.newtube.mobile.ui.playback.MiniPlayerBridge.getMiniHost() instanceof MeeTuneActivity
                ? pill : null;
    }

    /** Where MeeTune's pill shows its cover (screen pixels) when the player minimizes into it, else null. */
    @Nullable
    public static android.graphics.Rect pillArt() {
        return pill() != null && !sPillArt.isEmpty() ? sPillArt : null;
    }

    /** Where the pill's title and artist sit (screen pixels); valid with {@link #pillArt()}. */
    public static android.graphics.Rect pillText() {
        return sPillText;
    }

    static void setPill(@Nullable MeeTuneMiniPill pill, @Nullable android.graphics.Rect art, @Nullable android.graphics.Rect text) {
        sPill = pill != null ? new java.lang.ref.WeakReference<>(pill) : null;
        if (art != null) sPillArt.set(art); else sPillArt.setEmpty();
        if (text != null) sPillText.set(text); else sPillText.setEmpty();
    }

    /**
     * The music player minimizing at {@code f} (0: back up or handed off, 1: landed). MeeTune's pill
     * comes up after the finger; {@code carried}: the player flies its own cover and name onto it,
     * so the pill's own stay hidden until it lands.
     */
    /** How far the pill's own cover and name have taken over from the player's at flight fraction {@code f}. */
    public static float handoff(float f) {
        return Math.max(0f, Math.min(1f, (f - 0.8f) / 0.2f));
    }

    public static void flyToPill(float f, @Nullable Video video, boolean playing, boolean carried) {
        MeeTuneMiniPill pill = sPill != null ? sPill.get() : null;
        if (pill != null && (f <= 0f || pill() != null)) pill.fly(f, video, playing, carried);
    }

    // ----------------------------------------------------------------------------- settings

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("meetune", Context.MODE_PRIVATE);
    }

    /** MEETUNE(play mode): after a song, Autoplay (the default), Shuffle, Repeat this song or stop. */
    public static final int[] PLAY_MODES = {
            com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.PLAYBACK_MODE_ALL,
            com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.PLAYBACK_MODE_SHUFFLE,
            com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.PLAYBACK_MODE_ONE,
            com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.PLAYBACK_MODE_PAUSE};

    public static int playMode(Context context) {
        return prefs(context).getInt("play_mode", PLAY_MODES[0]);
    }

    public static boolean shuffle(Context context) {
        return playMode(context) == PLAY_MODES[1];
    }

    /** The widget's shuffle: Shuffle on, or back to Autoplay. */
    public static void setShuffle(Context context, boolean on) {
        prefs(context).edit().putInt("play_mode", on ? PLAY_MODES[1] : PLAY_MODES[0]).apply();
        if (on && sVideoId != null) shuffleAfter(sVideoId);
    }

    /** The next mode in {@link #PLAY_MODES}, saved; MeeTube's own Autoplay setting stays as it is. */
    public static int nextPlayMode(Context context) {
        int current = playMode(context);
        int next = PLAY_MODES[0];
        for (int i = 0; i < PLAY_MODES.length; i++) {
            if (PLAY_MODES[i] == current) next = PLAY_MODES[(i + 1) % PLAY_MODES.length];
        }
        prefs(context).edit().putInt("play_mode", next).apply();
        if (next == PLAY_MODES[1] && sVideoId != null) shuffleAfter(sVideoId);
        return next;
    }

    /** The player's blurred cover behind everything (its menu's Ambient blur), on by default. */
    public static boolean ambient(Context context) {
        return prefs(context).getBoolean("ambient", true);
    }

    /** A cover-only song's blurred backdrop pulses with the bass (MeeTunePulse): off unless turned on. */
    public static boolean beatPulse(Context context) {
        return prefs(context).getBoolean("beat_pulse", false);
    }

    public static void setBeatPulse(Context context, boolean on) {
        prefs(context).edit().putBoolean("beat_pulse", on).apply();
    }

    /** How hard the beat pulse hits: 0 soft (default), 1 medium, 2 strong. */
    public static int pulseStrength(Context context) {
        return prefs(context).getInt("pulse_strength", 0);
    }

    public static void setPulseStrength(Context context, int level) {
        prefs(context).edit().putInt("pulse_strength", level).apply();
    }

    /** How often a song's video refreshes the ambient (issue #367): 0 Instant (default), 1 Fast, 2 Normal, 3 Slow. */
    public static int ambientSpeed(Context context) {
        int speed = prefs(context).getInt("ambient_speed", 0);
        return speed >= 0 && speed < 4 ? speed : 0;
    }

    public static void setAmbientSpeed(Context context, int speed) {
        prefs(context).edit().putInt("ambient_speed", speed).apply();
    }

    public static void setAmbient(Context context, boolean on) {
        prefs(context).edit().putBoolean("ambient", on).apply();
    }

    /** MEETUBE(issue #265): songs' own playback speed, 1x unless picked; a video's speed never touches it. */
    public static float speed(Context context) {
        float speed = prefs(context).getFloat("speed", 1f);
        return speed > 0f ? speed : 1f;
    }

    public static void setSpeed(Context context, float speed) {
        prefs(context).edit().putFloat("speed", speed).apply();
    }

    /** Songs play as sound only (the video track off), as YouTube Music does. Always, since its switch went. */
    public static boolean audioOnly(Context context) {
        return true;
    }

    /** Songs open in MeeTune's music player. Always, since its switch went. */
    public static boolean musicPlayer(Context context) {
        return true;
    }

    /**
     * Home's "tap the icon to switch to MeeTune" hint, and MeeTune Home's twin back to MeeTube: each
     * shows until its X closes it or the user first switches that way ({@link #open} / {@link #leave}).
     */
    public static boolean homeHint(Context context) {
        return !prefs(context).getBoolean("home_hint_closed", false);
    }

    public static void closeHomeHint(Context context) {
        prefs(context).edit().putBoolean("home_hint_closed", true).apply();
    }

    static boolean meeTubeHint(Context context) {
        return false; // standalone music app: no YouTube switcher hint
    }

    static void closeMeeTubeHint(Context context) {
        prefs(context).edit().putBoolean("meetube_hint_closed", true).apply();
    }

    /**
     * Pops a switch hint in under its brand pill and keeps it riding there (the pill moves with its
     * bar). A tap on the hint switches ({@code onTap}); its X closes it for good ({@code onClose}).
     */
    public static void showSwitchHint(Activity activity, android.view.View hint, android.view.View brand,
                                      android.view.View blurSource, int closeId, Runnable onTap, Runnable onClose) {
        if (hint.getVisibility() == android.view.View.VISIBLE) return;
        hint.setOnClickListener(v -> {
            hint.setVisibility(android.view.View.GONE);
            onTap.run();
        });
        hint.findViewById(closeId).setOnClickListener(v -> {
            com.newtube.mobile.ui.common.Haptics.click(v);
            onClose.run();
            hint.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(150)
                    .setInterpolator(com.newtube.mobile.ui.common.Motion.STANDARD)
                    .withEndAction(() -> hint.setVisibility(android.view.View.GONE)).start();
        });
        com.newtube.mobile.ui.common.Glass.blur(hint, blurSource);
        float gap = 8 * activity.getResources().getDisplayMetrics().density;
        int[] at = new int[2];
        int[] home = new int[2];
        hint.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (hint.getVisibility() != android.view.View.VISIBLE) {
                    hint.getViewTreeObserver().removeOnPreDrawListener(this);
                    return true;
                }
                brand.getLocationInWindow(at);
                ((android.view.View) hint.getParent()).getLocationInWindow(home);
                float x = at[0] - home[0] - hint.getLeft();
                float y = at[1] - home[1] + brand.getHeight() * brand.getScaleY() + gap - hint.getTop();
                if (hint.getTranslationX() != x || hint.getTranslationY() != y) {
                    hint.setTranslationX(x);
                    hint.setTranslationY(y);
                }
                return true;
            }
        });
        hint.setPivotX(0);
        hint.setPivotY(0);
        hint.setAlpha(0f);
        hint.setScaleX(0.8f);
        hint.setScaleY(0.8f);
        hint.setVisibility(android.view.View.VISIBLE);
        hint.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(400).setDuration(260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.5f)).start();
    }

    /**
     * The glowing "MeeTune →" / "MeeTube →" link at the foot of either side's settings: centred bold
     * text with a soft halo.
     */
    public static android.widget.TextView switchLink(Context context, CharSequence text,
                                                     View.OnClickListener onClick) {
        android.widget.TextView link = new android.widget.TextView(context);
        float dp = context.getResources().getDisplayMetrics().density;
        // White on the dark theme (black on the light one, where white would vanish), glowing its own colour.
        int color = androidx.core.content.ContextCompat.getColor(context, R.color.mobile_color_on_surface);
        link.setText(text);
        link.setTextSize(14);
        link.setTypeface(com.newtube.mobile.ui.common.AppFont.bold(link.getContext()));
        link.setLetterSpacing(0.04f);
        link.setTextColor(color);
        link.setShadowLayer(8 * dp, 0, 0, (color & 0x00FFFFFF) | 0xCC000000);
        link.setGravity(android.view.Gravity.CENTER);
        int pad = Math.round(14 * dp);
        link.setPadding(pad, pad, pad, pad);
        link.setOnClickListener(v -> {
            com.newtube.mobile.ui.common.Haptics.click(v);
            Motion.nudge(v);
            onClick.onClick(v);
        });
        return link;
    }

    /** "MeeTune" beside the heart on Home's brand pill; off, the heart alone. */
    static boolean brandName(Context context) {
        return prefs(context).getBoolean("brand_name", true);
    }

    static void setBrandName(Context context, boolean on) {
        prefs(context).edit().putBoolean("brand_name", on).apply();
    }

    /** The name beside the heart, up to 10 characters (Customization); unset, "MeeTune". */
    static String brandLabel(Context context) {
        return com.newtube.mobile.ui.common.BrandLabel.or(prefs(context).getString("brand_label", null),
                context.getString(R.string.meetune_name));
    }

    static void setBrandLabel(Context context, String label) {
        prefs(context).edit().putString("brand_label", label).apply();
    }

    /** Streaming quality, YouTube Music's three: High (the best sound), Normal, Low. */
    static final int STREAM_HIGH = 0;
    static final int STREAM_NORMAL = 1;
    static final int STREAM_LOW = 2;

    static int streamQuality(Context context) {
        return prefs(context).getInt("stream_quality", STREAM_NORMAL);
    }

    static void setStreamQuality(Context context, int quality) {
        prefs(context).edit().putInt("stream_quality", quality).apply();
    }

    /** Crossfade between songs, 0 (off: gapless, each song to its end) to 12 seconds. */
    /** MEETUNE(issue #272): songs' own player volume, 0.1 to 2.0 (200%: the volume boost). */
    public static float volume(Context context) {
        return Math.max(0.1f, Math.min(2f, prefs(context).getFloat("volume", 1f)));
    }

    public static void setVolume(Context context, float volume) {
        prefs(context).edit().putFloat("volume", Math.max(0.1f, Math.min(2f, volume))).apply();
    }

    public static int crossfadeSeconds(Context context) {
        return Math.max(0, Math.min(12, prefs(context).getInt("crossfade_s", 0)));
    }

    static void setCrossfadeSeconds(Context context, int seconds) {
        prefs(context).edit().putInt("crossfade_s", Math.max(0, Math.min(12, seconds))).apply();
    }

    /** Automix (Beta): crossfades on the beat, the next song's tempo matched to the playing one's. */
    public static boolean automix(Context context) {
        return prefs(context).getBoolean("automix", false);
    }

    static void setAutomix(Context context, boolean on) {
        prefs(context).edit().putBoolean("automix", on).apply();
    }

    /** Changing song by hand eases the old one out and the new one in (on by default). */
    public static boolean smoothSwitch(Context context) {
        return prefs(context).getBoolean("smooth_switch", true);
    }

    static void setSmoothSwitch(Context context, boolean on) {
        prefs(context).edit().putBoolean("smooth_switch", on).apply();
    }

    /** After the first eased skip, the player shows where to turn it off, until its X closes that. */
    public static void smoothSwitchHint(Context context) {
        if (!prefs(context).getBoolean("smooth_hint_due", false)) prefs(context).edit().putBoolean("smooth_hint_due", true).apply();
    }

    public static boolean showSmoothHint(Context context) {
        return smoothSwitch(context) && prefs(context).getBoolean("smooth_hint_due", false)
                && !prefs(context).getBoolean("smooth_hint_closed", true);
    }

    public static void closeSmoothHint(Context context) {
        prefs(context).edit().putBoolean("smooth_hint_closed", true).apply();
    }

    /** The soft glow behind covers; off spares each frame the glow, for smoother scrolling. */
    /** MEETUBE(issue #391): Comments in the player's More menu. */
    public static boolean playerComments(Context context) {
        return prefs(context).getBoolean("player_comments", false);
    }

    static void setPlayerComments(Context context, boolean on) {
        prefs(context).edit().putBoolean("player_comments", on).apply();
    }

    /** The player's Best part pill. */
    public static boolean bestPart(Context context) {
        return prefs(context).getBoolean("best_part", false);
    }

    static void setBestPart(Context context, boolean on) {
        prefs(context).edit().putBoolean("best_part", on).apply();
    }

    /** The player's bottom row buttons: mode, lyrics, queue on by default; cast and comments off by default. */
    public static final String[] PLAYER_BUTTONS = {"mode", "lyrics", "cast", "queue", "comments"};

    public static boolean playerButton(Context context, String name) {
        boolean def = !"cast".equals(name) && !"comments".equals(name);
        return prefs(context).getBoolean("player_button_" + name, def);
    }

    static void setPlayerButton(Context context, String name, boolean on) {
        prefs(context).edit().putBoolean("player_button_" + name, on).apply();
    }

    /** The player's volume slider (issue #402). */
    public static boolean playerVolume(Context context) {
        return prefs(context).getBoolean("player_volume", true);
    }

    static void setPlayerVolume(Context context, boolean on) {
        prefs(context).edit().putBoolean("player_volume", on).apply();
    }

    /** The player's audio quality pill under the volume (issue #402). */
    public static boolean playerFormat(Context context) {
        return prefs(context).getBoolean("player_format", true);
    }

    static void setPlayerFormat(Context context, boolean on) {
        prefs(context).edit().putBoolean("player_format", on).apply();
    }

    /** The heart beside pause on the mini player; off by default. */
    static boolean miniLike(Context context) {
        return prefs(context).getBoolean("mini_like", false);
    }

    static void setMiniLike(Context context, boolean on) {
        prefs(context).edit().putBoolean("mini_like", on).apply();
    }

    static boolean coverGlow(Context context) {
        return prefs(context).getBoolean("cover_glow", false);
    }

    static void setCoverGlow(Context context, boolean on) {
        prefs(context).edit().putBoolean("cover_glow", on).apply();
    }

    /** Songs levelled to the same loudness by YouTube's own value (on by default); off leaves them as recorded. */
    public static boolean loudness(Context context) {
        return prefs(context).getBoolean("loudness", true);
    }

    static void setLoudness(Context context, boolean on) {
        prefs(context).edit().putBoolean("loudness", on).apply();
    }

    /** Home's "Listen again" as Speed dial, pages of 3x3 square tiles as YT Music has it (issue #264). Off: Home as it was. */
    static boolean speedDial(Context context) {
        return prefs(context).getBoolean("speed_dial", false);
    }

    static void setSpeedDial(Context context, boolean on) {
        prefs(context).edit().putBoolean("speed_dial", on).apply();
    }

    /** Streaming quality on mobile data; until picked, the same as on Wi-Fi (what one setting did). */
    static int mobileStreamQuality(Context context) {
        return prefs(context).getInt("stream_quality_mobile", streamQuality(context));
    }

    static void setMobileStreamQuality(Context context, int quality) {
        prefs(context).edit().putInt("stream_quality_mobile", quality).apply();
    }

    /** The phone is on mobile data (or any network it counts by the byte, such as a hotspot). */
    static boolean onMeteredNetwork(Context context) {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        return cm != null && cm.isActiveNetworkMetered();
    }

    /**
     * The most a song's sound may take, in bits a second, for the network it streams on now (read at
     * each song's start): Normal stops at AAC's 128k, Low at Opus' 70k.
     */
    public static int maxAudioBitrate(Context context) {
        int quality = onMeteredNetwork(context) ? mobileStreamQuality(context) : streamQuality(context);
        switch (quality) {
            case STREAM_NORMAL: return 135_000;
            case STREAM_LOW: return 72_000;
            default: return Integer.MAX_VALUE;
        }
    }

    /** What a song's Download takes, always sound only: High (AAC 128 kbps) or Low (AAC 48 kbps). */
    static int downloadQuality(Context context) {
        return prefs(context).getInt("download_quality", 0) == com.newtube.mobile.downloads.DownloadPicker.AUDIO_LOW
                ? com.newtube.mobile.downloads.DownloadPicker.AUDIO_LOW : com.newtube.mobile.downloads.AutoDownload.AUDIO;
    }

    static void setDownloadQuality(Context context, int quality) {
        prefs(context).edit().putInt("download_quality", quality).apply();
    }

    /** Whether a song's Download also saves its lyrics, so they show with no internet. */
    static boolean downloadLyrics(Context context) {
        return prefs(context).getBoolean("download_lyrics", true);
    }

    static void setDownloadLyrics(Context context, boolean on) {
        prefs(context).edit().putBoolean("download_lyrics", on).apply();
    }

    /** Issue #305: History is the account's YouTube Music history (read and written), not only the phone's. */
    static boolean historySync(Context context) {
        return prefs(context).getBoolean("history_sync", true);
    }

    static void setHistorySync(Context context, boolean on) {
        prefs(context).edit().putBoolean("history_sync", on).apply();
    }

    /** History syncs now: switched on, and signed in. */
    static boolean syncingHistory(Context context) {
        return historySync(context) && MusicApi.signedIn(context);
    }

    // ----------------------------------------------------------------------------- layout customization

    /** Home mood filter chips row under the top bar (on by default). */
    public static boolean homeChips(Context context) {
        return prefs(context).getBoolean("layout_home_chips", true);
    }

    static void setHomeChips(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_home_chips", on).apply();
    }

    /** Keep Home mood filter chips visible while scrolling (off by default). */
    public static boolean homeChipsOnScroll(Context context) {
        return prefs(context).getBoolean("layout_home_chips_scroll", false);
    }

    static void setHomeChipsOnScroll(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_home_chips_scroll", on).apply();
    }

    /** Cover art corner style on feeds: 0 sharp (4dp), 1 default (12dp), 2 rounded (20dp). */
    public static int coverRadius(Context context) {
        int v = prefs(context).getInt("layout_cover_radius", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setCoverRadius(Context context, int mode) {
        prefs(context).edit().putInt("layout_cover_radius", mode).apply();
    }

    /** Shelf card scale: 0 compact (0.85x), 1 standard (1.0x), 2 large (1.18x). */
    public static int cardSize(Context context) {
        int v = prefs(context).getInt("layout_card_size", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setCardSize(Context context, int mode) {
        prefs(context).edit().putInt("layout_card_size", mode).apply();
    }

    /** Library grid column count: 2, 3 (default), or 4. */
    public static int libraryColumns(Context context) {
        int v = prefs(context).getInt("layout_library_cols", 3);
        return v >= 2 && v <= 4 ? v : 3;
    }

    static void setLibraryColumns(Context context, int cols) {
        prefs(context).edit().putInt("layout_library_cols", Math.max(2, Math.min(4, cols))).apply();
    }

    /** Show shelf straplines and subtitles on Home/Explore (on by default). */
    public static boolean shelfSubtitles(Context context) {
        return prefs(context).getBoolean("layout_shelf_subtitles", true);
    }

    static void setShelfSubtitles(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_shelf_subtitles", on).apply();
    }

    /** Auto-fold bottom nav bar into compact bubbles while scrolling (off by default). */
    public static boolean navAutoFold(Context context) {
        return prefs(context).getBoolean("layout_nav_auto_fold", false);
    }

    static void setNavAutoFold(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_nav_auto_fold", on).apply();
    }

    /** Player cover artwork framing: 0 full bleed (default), 1 framed card (Apple Music), 2 compact card, 3 wide cinematic, 4 circle/vinyl. */
    public static int playerArtStyle(Context context) {
        int v = prefs(context).getInt("layout_player_art_style", 0);
        return v >= 0 && v <= 4 ? v : 0;
    }

    static void setPlayerArtStyle(Context context, int style) {
        prefs(context).edit().putInt("layout_player_art_style", Math.max(0, Math.min(4, style))).apply();
    }

    /** Player framed cover corner style: 0 sharp (6dp), 1 Apple Music (14dp), 2 rounded (24dp), 3 extra round (34dp). */
    public static int playerArtRadius(Context context) {
        int v = prefs(context).getInt("layout_player_art_radius", 1);
        return v >= 0 && v <= 3 ? v : 1;
    }

    static void setPlayerArtRadius(Context context, int mode) {
        prefs(context).edit().putInt("layout_player_art_radius", mode).apply();
    }

    /** Fade bottom edge of full-bleed cover into backdrop (on by default). */
    public static boolean playerArtFade(Context context) {
        return prefs(context).getBoolean("layout_player_art_fade", true);
    }

    static void setPlayerArtFade(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_art_fade", on).apply();
    }

    /** Full-bleed bottom fade strength: 0 soft (0.70), 1 standard (1.0, default), 2 deep (1.35). */
    public static int playerArtFadeDepth(Context context) {
        int v = prefs(context).getInt("layout_player_art_fade_depth", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setPlayerArtFadeDepth(Context context, int mode) {
        prefs(context).edit().putInt("layout_player_art_fade_depth", Math.max(0, Math.min(2, mode))).apply();
    }

    /** Framed cover elevation shadow: 0 off, 1 soft (default), 2 deep. */
    public static int playerArtShadow(Context context) {
        int v = prefs(context).getInt("layout_player_art_shadow", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setPlayerArtShadow(Context context, int mode) {
        prefs(context).edit().putInt("layout_player_art_shadow", mode).apply();
    }

    /** Apple Music style subtle cover shrink animation when paused in framed modes (on by default). */
    public static boolean playerArtPauseShrink(Context context) {
        return prefs(context).getBoolean("layout_player_art_pause_shrink", true);
    }

    static void setPlayerArtPauseShrink(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_art_pause_shrink", on).apply();
    }

    /** Cover artwork size scale in percent (65..120, default 100). */
    public static int playerArtScale(Context context) {
        int v = prefs(context).getInt("layout_player_art_scale", 100);
        return Math.max(65, Math.min(120, v));
    }

    static void setPlayerArtScale(Context context, int pct) {
        prefs(context).edit().putInt("layout_player_art_scale", Math.max(65, Math.min(120, pct))).apply();
    }

    /** Cover artwork vertical offset in dp (-48..+48, default 48). */
    public static int playerArtOffsetDp(Context context) {
        int v = prefs(context).getInt("layout_player_art_offset", 48);
        return Math.max(-48, Math.min(48, v));
    }

    static void setPlayerArtOffsetDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_art_offset", Math.max(-48, Math.min(48, dp))).apply();
    }

    /** Framed cover horizontal side padding in dp (0 = Auto per style, else 8..56 dp). */
    public static int playerArtSidePadDp(Context context) {
        int v = prefs(context).getInt("layout_player_art_side_pad", 0);
        if (v <= 7) return 0;
        return Math.min(56, v);
    }

    public static int playerArtSidePadResolvedDp(Context context, int artStyle) {
        int custom = playerArtSidePadDp(context);
        if (custom > 0) return custom;
        if (artStyle == 2) return 38; // Compact card (generous, not tiny)
        if (artStyle == 3) return 14; // Wide cinematic
        if (artStyle == 4) return 26; // Vinyl / circle
        return 20; // Framed card (Apple Music exact proportion ~89% width)
    }

    static void setPlayerArtSidePadDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_art_side_pad", dp <= 7 ? 0 : Math.min(56, dp)).apply();
    }

    /** Backdrop scrim darkness: 0 light (15%), 1 balanced (25%), 2 deep (45%), 3 pure dark (70%, default). */
    public static int playerScrim(Context context) {
        int v = prefs(context).getInt("layout_player_scrim", 3);
        return v >= 0 && v <= 3 ? v : 3;
    }

    static void setPlayerScrim(Context context, int mode) {
        prefs(context).edit().putInt("layout_player_scrim", mode).apply();
    }

    /** Show top drag handle pill on Now Playing (on by default). */
    public static boolean playerHandle(Context context) {
        return prefs(context).getBoolean("layout_player_handle", true);
    }

    static void setPlayerHandle(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_handle", on).apply();
    }

    /** Title & artist text alignment: 0 left (default), 1 center. */
    public static int playerTitleAlign(Context context) {
        int v = prefs(context).getInt("layout_player_title_align", 0);
        return v == 1 ? 1 : 0;
    }

    static void setPlayerTitleAlign(Context context, int align) {
        prefs(context).edit().putInt("layout_player_title_align", align).apply();
    }

    /** Title & artist text size: 0 compact, 1 standard (default), 2 large. */
    public static int playerTitleSize(Context context) {
        int v = prefs(context).getInt("layout_player_title_size", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setPlayerTitleSize(Context context, int size) {
        prefs(context).edit().putInt("layout_player_title_size", size).apply();
    }

    /** Show Like heart button beside title (on by default). */
    public static boolean playerLikeButton(Context context) {
        return prefs(context).getBoolean("layout_player_like_btn", true);
    }

    static void setPlayerLikeButton(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_like_btn", on).apply();
    }

    /** Show More (...) button beside title (on by default). */
    public static boolean playerMoreButton(Context context) {
        return prefs(context).getBoolean("layout_player_more_btn", true);
    }

    static void setPlayerMoreButton(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_more_btn", on).apply();
    }

    /** Show inline synced lyric preview line above seek bar (on by default). */
    public static boolean playerInlineLyrics(Context context) {
        return prefs(context).getBoolean("layout_player_inline_lyrics", true);
    }

    static void setPlayerInlineLyrics(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_inline_lyrics", on).apply();
    }

    /** Seek bar thickness: 0 slim (4dp), 1 standard (8dp), 2 thick (12dp, default). */
    public static int playerSeekSize(Context context) {
        int v = prefs(context).getInt("layout_player_seek_size", 2);
        return v >= 0 && v <= 2 ? v : 2;
    }

    static void setPlayerSeekSize(Context context, int size) {
        prefs(context).edit().putInt("layout_player_seek_size", size).apply();
    }

    /** Show elapsed and remaining/total timestamps under seek bar (on by default). */
    public static boolean playerTimestamps(Context context) {
        return prefs(context).getBoolean("layout_player_times", true);
    }

    static void setPlayerTimestamps(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_times", on).apply();
    }

    /** Right timestamp mode: false remaining (-1:20, default), true total duration (3:56). */
    public static boolean playerTimeTotal(Context context) {
        return prefs(context).getBoolean("layout_player_time_total", false);
    }

    static void setPlayerTimeTotal(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_time_total", on).apply();
    }

    /** Play/Pause button style: 0 clean glyph (default), 1 solid white circle, 2 glass circle, 3 accent circle. */
    public static int playerPlayStyle(Context context) {
        int v = prefs(context).getInt("layout_player_play_style", 0);
        return v >= 0 && v <= 3 ? v : 0;
    }

    static void setPlayerPlayStyle(Context context, int style) {
        prefs(context).edit().putInt("layout_player_play_style", style).apply();
    }

    /** Transport controls scale: 0 compact, 1 standard (default), 2 large. */
    public static int playerTransportSize(Context context) {
        int v = prefs(context).getInt("layout_player_transport_size", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setPlayerTransportSize(Context context, int size) {
        prefs(context).edit().putInt("layout_player_transport_size", size).apply();
    }

    /** Controls vertical spacing density: 0 compact (default), 1 balanced, 2 spacious. */
    public static int playerDensity(Context context) {
        int v = prefs(context).getInt("layout_player_density", 0);
        return v >= 0 && v <= 2 ? v : 0;
    }

    static void setPlayerDensity(Context context, int mode) {
        prefs(context).edit().putInt("layout_player_density", mode).apply();
    }

    /** Now Playing button surface style: 0 follow global Liquid glass (default), 1 always Liquid glass, 2 tinted matte, 3 minimal bare icons. */
    public static int playerButtonSurface(Context context) {
        int v = prefs(context).getInt("layout_player_btn_surface", 0);
        return v >= 0 && v <= 3 ? v : 0;
    }

    static void setPlayerButtonSurface(Context context, int style) {
        prefs(context).edit().putInt("layout_player_btn_surface", style).apply();
    }

    /** Player lyrics text scale: 0 compact (0.85x), 1 standard (1.0x), 2 large (1.2x), 3 extra large (1.38x). */
    public static int lyricsSize(Context context) {
        int v = prefs(context).getInt("layout_lyrics_size", 1);
        return v >= 0 && v <= 3 ? v : 1;
    }

    static void setLyricsSize(Context context, int mode) {
        prefs(context).edit().putInt("layout_lyrics_size", mode).apply();
    }

    /** Lyrics page text alignment: 0 left (default), 1 center. */
    public static int lyricsAlign(Context context) {
        int v = prefs(context).getInt("layout_lyrics_align", 0);
        return v == 1 ? 1 : 0;
    }

    static void setLyricsAlign(Context context, int align) {
        prefs(context).edit().putInt("layout_lyrics_align", align).apply();
    }

    /** Lyrics page line spacing: 0 compact, 1 standard (default), 2 relaxed. */
    public static int lyricsSpacing(Context context) {
        int v = prefs(context).getInt("layout_lyrics_spacing", 1);
        return v >= 0 && v <= 2 ? v : 1;
    }

    static void setLyricsSpacing(Context context, int mode) {
        prefs(context).edit().putInt("layout_lyrics_spacing", mode).apply();
    }

    // Fine-grained position & size sliders for Title, Inline Lyrics, Play/Pause & Controls

    /** Overall Now Playing controls UI scale in percent (75..115, default 105). */
    public static int playerUiScale(Context context) {
        int v = prefs(context).getInt("layout_player_ui_scale", 105);
        return Math.max(75, Math.min(115, v));
    }

    static void setPlayerUiScale(Context context, int pct) {
        prefs(context).edit().putInt("layout_player_ui_scale", Math.max(75, Math.min(115, pct))).apply();
    }

    /** Controls bottom lift offset in dp (0..80, default 0). */
    public static int playerControlsOffset(Context context) {
        int v = prefs(context).getInt("layout_player_controls_offset", 0);
        return Math.max(0, Math.min(80, v));
    }

    static void setPlayerControlsOffset(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_controls_offset", Math.max(0, Math.min(80, dp))).apply();
    }

    /** Controls horizontal side margin in dp (8..44, default 35). */
    public static int playerSidePadding(Context context) {
        int v = prefs(context).getInt("layout_player_side_pad", 35);
        return Math.max(8, Math.min(44, v));
    }

    static void setPlayerSidePadding(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_side_pad", Math.max(8, Math.min(44, dp))).apply();
    }

    /** Gap between title/lyrics and seek bar in dp (0..36, default 10). */
    public static int playerSeekGapDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_seek_gap")) {
            return Math.max(0, Math.min(36, p.getInt("layout_player_seek_gap", 10)));
        }
        return playerArtStyle(context) != 0 ? 8 : 10;
    }

    static void setPlayerSeekGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_seek_gap", Math.max(0, Math.min(36, dp))).apply();
    }

    /** Gap above volume bar in dp (0..32, default 0). */
    public static int playerVolumeGapDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_volume_gap")) {
            return Math.max(0, Math.min(32, p.getInt("layout_player_volume_gap", 0)));
        }
        return playerArtStyle(context) != 0 ? 4 : 0;
    }

    static void setPlayerVolumeGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_volume_gap", Math.max(0, Math.min(32, dp))).apply();
    }

    /** Gap above audio quality pill in dp (0..28, default 10, or 6 in framed mode when unset). */
    public static int playerInfoGapDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_info_gap")) {
            return Math.max(0, Math.min(28, p.getInt("layout_player_info_gap", 10)));
        }
        int d = playerDensity(context);
        int base = playerArtStyle(context) != 0 ? 6 : 10;
        return d == 0 ? Math.max(2, base - 4) : d == 2 ? base + 8 : base;
    }

    static void setPlayerInfoGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_info_gap", Math.max(0, Math.min(28, dp))).apply();
    }

    /** Gap above bottom action buttons row in dp (0..32, default 20, or 8 in framed mode when unset). */
    public static int playerBottomGapDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_bottom_gap")) {
            return Math.max(0, Math.min(32, p.getInt("layout_player_bottom_gap", 20)));
        }
        return playerArtStyle(context) != 0 ? 8 : 20;
    }

    static void setPlayerBottomGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_bottom_gap", Math.max(0, Math.min(32, dp))).apply();
    }

    /** Gap between song title and artist subtitle in dp (0..14, default 2). */
    public static int playerTitleArtistGapDp(Context context) {
        int v = prefs(context).getInt("layout_player_title_artist_gap", 2);
        return Math.max(0, Math.min(14, v));
    }

    static void setPlayerTitleArtistGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_title_artist_gap", Math.max(0, Math.min(14, dp))).apply();
    }

    /** Size of header Like & More circular buttons in dp (28..48, default 40). */
    public static int playerHeaderBtnDp(Context context) {
        int v = prefs(context).getInt("layout_player_header_btn_dp", 40);
        return Math.max(28, Math.min(48, v));
    }

    static void setPlayerHeaderBtnDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_header_btn_dp", Math.max(28, Math.min(48, dp))).apply();
    }

    /** Title pop bounce animation on play/pause (on by default). */
    public static boolean playerTitleBounce(Context context) {
        return prefs(context).getBoolean("layout_player_title_bounce", true);
    }

    static void setPlayerTitleBounce(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_title_bounce", on).apply();
    }

    /** Timestamp text size in sp (10..18, default 15). */
    public static int playerTimeSp(Context context) {
        int v = prefs(context).getInt("layout_player_time_sp", 15);
        return Math.max(10, Math.min(18, v));
    }

    static void setPlayerTimeSp(Context context, int sp) {
        prefs(context).edit().putInt("layout_player_time_sp", Math.max(10, Math.min(18, sp))).apply();
    }

    /** Bottom row circular action buttons size in dp (34..58, default 50). */
    public static int playerBottomBtnDp(Context context) {
        int v = prefs(context).getInt("layout_player_bottom_btn_dp", 50);
        return Math.max(34, Math.min(58, v));
    }

    static void setPlayerBottomBtnDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_bottom_btn_dp", Math.max(34, Math.min(58, dp))).apply();
    }

    /** Soft radial glow feedback when tapping Play/Pause and Focus arrow (on by default). */
    public static boolean playerTapGlow(Context context) {
        return prefs(context).getBoolean("layout_player_tap_glow", true);
    }

    static void setPlayerTapGlow(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_tap_glow", on).apply();
    }

    /** Show Focus collapse arrow when Volume or Audio pill is enabled (off by default). */
    public static boolean playerFocusArrow(Context context) {
        return prefs(context).getBoolean("layout_player_focus_arrow", false);
    }

    static void setPlayerFocusArrow(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_player_focus_arrow", on).apply();
    }

    /** Inline lyrics max visible lines: 1 (compact single-line) or 2 (default). */
    public static int playerInlineLyricsLines(Context context) {
        int v = prefs(context).getInt("layout_player_inline_lines", 2);
        return v == 1 ? 1 : 2;
    }

    static void setPlayerInlineLyricsLines(Context context, int lines) {
        prefs(context).edit().putInt("layout_player_inline_lines", lines == 1 ? 1 : 2).apply();
    }

    /** Inline lyrics text opacity in percent (45..100, default 100). */
    public static int playerInlineLyricsAlpha(Context context) {
        int v = prefs(context).getInt("layout_player_inline_alpha", 100);
        return Math.max(45, Math.min(100, v));
    }

    static void setPlayerInlineLyricsAlpha(Context context, int pct) {
        prefs(context).edit().putInt("layout_player_inline_alpha", Math.max(45, Math.min(100, pct))).apply();
    }

    /** Full-screen lyrics inactive lines opacity in percent (20..70, default 20). */
    public static int lyricsInactiveAlpha(Context context) {
        int v = prefs(context).getInt("layout_lyrics_inactive_alpha", 20);
        return Math.max(20, Math.min(70, v));
    }

    static void setLyricsInactiveAlpha(Context context, int pct) {
        prefs(context).edit().putInt("layout_lyrics_inactive_alpha", Math.max(20, Math.min(70, pct))).apply();
    }

    /** Exact song title text size in sp (14..34, default 22 or mapped from old preset). */
    public static int playerTitleSp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_title_sp")) {
            return Math.max(14, Math.min(34, p.getInt("layout_player_title_sp", 22)));
        }
        int preset = playerTitleSize(context);
        return preset == 0 ? 18 : preset == 2 ? 26 : 22;
    }

    static void setPlayerTitleSp(Context context, int sp) {
        prefs(context).edit().putInt("layout_player_title_sp", Math.max(14, Math.min(34, sp))).apply();
    }

    /** Exact artist subtitle text size in sp (11..24, default 16 or mapped from old preset). */
    public static int playerArtistSp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_artist_sp")) {
            return Math.max(11, Math.min(24, p.getInt("layout_player_artist_sp", 16)));
        }
        int preset = playerTitleSize(context);
        return preset == 0 ? 14 : preset == 2 ? 18 : 16;
    }

    static void setPlayerArtistSp(Context context, int sp) {
        prefs(context).edit().putInt("layout_player_artist_sp", Math.max(11, Math.min(24, sp))).apply();
    }

    /** Title block vertical lift in dp (-24..48, default 15 — lifts title higher over artwork). */
    public static int playerTitleOffset(Context context) {
        int v = prefs(context).getInt("layout_player_title_offset", 15);
        return Math.max(-24, Math.min(48, v));
    }

    static void setPlayerTitleOffset(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_title_offset", Math.max(-24, Math.min(48, dp))).apply();
    }

    /** Inline lyrics placement: 0 below title, 1 above title (default), 2 below seek bar, 3 below playback controls. */
    public static int playerInlineLyricsPos(Context context) {
        int v = prefs(context).getInt("layout_player_inline_pos", 1);
        return v >= 0 && v <= 3 ? v : 1;
    }

    static void setPlayerInlineLyricsPos(Context context, int pos) {
        prefs(context).edit().putInt("layout_player_inline_pos", Math.max(0, Math.min(3, pos))).apply();
    }

    /** Inline lyrics alignment: 0 follow title (default), 1 left, 2 center. */
    public static int playerInlineLyricsAlign(Context context) {
        int v = prefs(context).getInt("layout_player_inline_align", 0);
        return v >= 0 && v <= 2 ? v : 0;
    }

    static void setPlayerInlineLyricsAlign(Context context, int align) {
        prefs(context).edit().putInt("layout_player_inline_align", Math.max(0, Math.min(2, align))).apply();
    }

    /** Exact inline lyrics text size in sp (0 = Auto, else 11..32 sp, default 20 sp). */
    public static int playerInlineLyricsSp(Context context) {
        int v = prefs(context).getInt("layout_player_inline_sp", 20);
        if (v == 0) return 0;
        return Math.max(11, Math.min(32, v));
    }

    static void setPlayerInlineLyricsSp(Context context, int sp) {
        prefs(context).edit().putInt("layout_player_inline_sp", sp <= 10 ? 0 : Math.min(32, sp)).apply();
    }

    /** Inline lyrics top spacing offset in dp (-14..36, default -14). */
    public static int playerInlineLyricsGap(Context context) {
        int v = prefs(context).getInt("layout_player_inline_gap", -14);
        return Math.max(-14, Math.min(36, v));
    }

    static void setPlayerInlineLyricsGap(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_inline_gap", Math.max(-14, Math.min(36, dp))).apply();
    }

    /** Exact Play / Pause button size in dp (52..144, auto-sized to 76dp in framed Apple Music modes, 110dp in full bleed). */
    public static int playerPlaySizeDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_play_dp")) {
            return Math.max(52, Math.min(144, p.getInt("layout_player_play_dp", 110)));
        }
        if (playerArtStyle(context) != 0) return 76;
        int preset = playerTransportSize(context);
        return preset == 0 ? 84 : preset == 2 ? 116 : 110;
    }

    static void setPlayerPlaySizeDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_play_dp", Math.max(52, Math.min(144, dp))).apply();
    }

    /** Exact Previous / Next button size in dp (40..116, auto-sized to 58dp in framed Apple Music modes, 76dp in full bleed). */
    public static int playerSkipSizeDp(Context context) {
        android.content.SharedPreferences p = prefs(context);
        if (p.contains("layout_player_skip_dp")) {
            return Math.max(40, Math.min(116, p.getInt("layout_player_skip_dp", 76)));
        }
        if (playerArtStyle(context) != 0) return 58;
        int preset = playerTransportSize(context);
        return preset == 0 ? 64 : preset == 2 ? 92 : 76;
    }

    static void setPlayerSkipSizeDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_skip_dp", Math.max(40, Math.min(116, dp))).apply();
    }

    /** Horizontal inset of Prev/Play/Next row in dp (0..64, default 0 — larger brings buttons closer together). */
    public static int playerTransportInsetDp(Context context) {
        int v = prefs(context).getInt("layout_player_transport_inset", 0);
        return Math.max(0, Math.min(64, v));
    }

    static void setPlayerTransportInsetDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_transport_inset", Math.max(0, Math.min(64, dp))).apply();
    }

    /** Vertical spacing above Play / Pause row in dp (-16..36, default -16). */
    public static int playerTransportGapDp(Context context) {
        int v = prefs(context).getInt("layout_player_transport_gap", -16);
        return Math.max(-16, Math.min(36, v));
    }

    static void setPlayerTransportGapDp(Context context, int dp) {
        prefs(context).edit().putInt("layout_player_transport_gap", Math.max(-16, Math.min(36, dp))).apply();
    }

    /**
     * Applies a curated 1-tap Now Playing layout preset:
     * 0 = Classic Full Bleed, 1 = Apple Music, 2 = Compact Studio, 3 = Minimal Focus.
     */
    static void applyPlayerPreset(Context context, int preset) {
        resetPlayerLayout(context);
        if (preset == 1) { // Apple Music: big framed card (~90% width), pause-shrink, crisp compact controls
            prefs(context).edit()
                    .putInt("layout_player_art_style", 1)
                    .putInt("layout_player_art_radius", 1)
                    .putInt("layout_player_art_shadow", 2)
                    .putBoolean("layout_player_art_pause_shrink", true)
                    .putInt("layout_player_art_scale", 100)
                    .putInt("layout_player_art_side_pad", 18)
                    .putInt("layout_player_side_pad", 24)
                    .putInt("layout_player_title_sp", 20)
                    .putInt("layout_player_artist_sp", 15)
                    .putInt("layout_player_seek_gap", 8)
                    .putInt("layout_player_seek_size", 1)
                    .putInt("layout_player_play_dp", 66)
                    .putInt("layout_player_skip_dp", 48)
                    .putInt("layout_player_transport_inset", 14)
                    .putInt("layout_player_transport_gap", 0)
                    .putInt("layout_player_volume_gap", 3)
                    .putInt("layout_player_info_gap", 5)
                    .putInt("layout_player_bottom_gap", 6)
                    .putInt("layout_player_bottom_btn_dp", 40)
                    .putInt("layout_player_inline_lines", 1)
                    .putInt("layout_player_inline_gap", -4)
                    .apply();
        } else if (preset == 2) { // Compact Studio: tight spacing, 88% scale, big cover room
            prefs(context).edit()
                    .putInt("layout_player_art_style", 1)
                    .putInt("layout_player_art_radius", 2)
                    .putInt("layout_player_art_shadow", 1)
                    .putInt("layout_player_ui_scale", 88)
                    .putInt("layout_player_side_pad", 20)
                    .putInt("layout_player_seek_size", 0)
                    .putInt("layout_player_seek_gap", 8)
                    .putInt("layout_player_play_dp", 68)
                    .putInt("layout_player_skip_dp", 52)
                    .putInt("layout_player_volume_gap", 2)
                    .putInt("layout_player_info_gap", 4)
                    .putInt("layout_player_bottom_gap", 6)
                    .putInt("layout_player_bottom_btn_dp", 38)
                    .putInt("layout_player_inline_lines", 1)
                    .apply();
        } else if (preset == 3) { // Minimal Focus: centered title, bare icons, big framed card
            prefs(context).edit()
                    .putInt("layout_player_art_style", 1)
                    .putInt("layout_player_art_radius", 2)
                    .putInt("layout_player_art_shadow", 2)
                    .putBoolean("layout_player_handle", false)
                    .putInt("layout_player_title_align", 1)
                    .putInt("layout_player_btn_surface", 3)
                    .putInt("layout_player_play_style", 1)
                    .putInt("layout_player_play_dp", 76)
                    .putInt("layout_player_skip_dp", 54)
                    .putInt("layout_player_transport_inset", 18)
                    .putInt("layout_player_seek_gap", 12)
                    .putInt("layout_player_bottom_gap", 10)
                    .putInt("layout_player_inline_lines", 1)
                    .apply();
        }
    }

    /** Resets all Now Playing layout position, size, and style overrides back to defaults. */
    static void resetPlayerLayout(Context context) {
        prefs(context).edit()
                .remove("layout_player_art_style")
                .remove("layout_player_art_radius")
                .remove("layout_player_art_fade")
                .remove("layout_player_art_fade_depth")
                .remove("layout_player_art_shadow")
                .remove("layout_player_art_pause_shrink")
                .remove("layout_player_art_scale")
                .remove("layout_player_art_offset")
                .remove("layout_player_art_side_pad")
                .remove("layout_player_scrim")
                .remove("layout_player_ui_scale")
                .remove("layout_player_handle")
                .remove("layout_player_title_align")
                .remove("layout_player_title_size")
                .remove("layout_player_title_sp")
                .remove("layout_player_artist_sp")
                .remove("layout_player_title_artist_gap")
                .remove("layout_player_title_offset")
                .remove("layout_player_title_bounce")
                .remove("layout_player_header_btn_dp")
                .remove("layout_player_like_btn")
                .remove("layout_player_more_btn")
                .remove("layout_player_inline_lyrics")
                .remove("layout_player_inline_pos")
                .remove("layout_player_inline_align")
                .remove("layout_player_inline_lines")
                .remove("layout_player_inline_sp")
                .remove("layout_player_inline_gap")
                .remove("layout_player_inline_alpha")
                .remove("layout_player_seek_size")
                .remove("layout_player_seek_gap")
                .remove("layout_player_times")
                .remove("layout_player_time_total")
                .remove("layout_player_time_sp")
                .remove("layout_player_play_style")
                .remove("layout_player_transport_size")
                .remove("layout_player_play_dp")
                .remove("layout_player_skip_dp")
                .remove("layout_player_transport_inset")
                .remove("layout_player_transport_gap")
                .remove("layout_player_volume_gap")
                .remove("layout_player_info_gap")
                .remove("layout_player_bottom_gap")
                .remove("layout_player_bottom_btn_dp")
                .remove("layout_player_tap_glow")
                .remove("layout_player_focus_arrow")
                .remove("layout_player_density")
                .remove("layout_player_controls_offset")
                .remove("layout_player_side_pad")
                .remove("layout_player_btn_surface")
                .remove("layout_lyrics_size")
                .remove("layout_lyrics_align")
                .remove("layout_lyrics_spacing")
                .remove("layout_lyrics_inactive_alpha")
                .apply();
    }

    /** Show artist subtitle line on mini player pill (on by default). */
    public static boolean miniArtist(Context context) {
        return prefs(context).getBoolean("layout_mini_artist", true);
    }

    static void setMiniArtist(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_mini_artist", on).apply();
    }

    /** Mini player cover shape: 0 rounded square (default), 1 circle, 2 sharp. */
    public static int miniArtShape(Context context) {
        int v = prefs(context).getInt("layout_mini_art_shape", 0);
        return v >= 0 && v <= 2 ? v : 0;
    }

    static void setMiniArtShape(Context context, int shape) {
        prefs(context).edit().putInt("layout_mini_art_shape", shape).apply();
    }

    /** Compact mini player height (48dp instead of 56dp, off by default). */
    public static boolean miniCompact(Context context) {
        return prefs(context).getBoolean("layout_mini_compact", false);
    }

    static void setMiniCompact(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_mini_compact", on).apply();
    }

    /** Show X close button on mini player pill (on by default). */
    public static boolean miniCloseButton(Context context) {
        return prefs(context).getBoolean("layout_mini_close_btn", true);
    }

    static void setMiniCloseButton(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_mini_close_btn", on).apply();
    }

    /** Swipe down on mini player pill to stop and dismiss playback (on by default). */
    public static boolean miniSwipeDismiss(Context context) {
        return prefs(context).getBoolean("layout_mini_swipe_dismiss", true);
    }

    static void setMiniSwipeDismiss(Context context, boolean on) {
        prefs(context).edit().putBoolean("layout_mini_swipe_dismiss", on).apply();
    }

    /** Mini player seek/progress style: 0 YouTube Music (default), 1 Neon glow ring, 2 Bottom bar, 3 Off. */
    public static final int MINI_PROGRESS_YTM = 0;
    public static final int MINI_PROGRESS_NEON = 1;
    public static final int MINI_PROGRESS_BAR = 2;
    public static final int MINI_PROGRESS_OFF = 3;

    public static int miniProgressStyle(Context context) {
        int v = prefs(context).getInt("layout_mini_progress_style", MINI_PROGRESS_YTM);
        return v >= 0 && v <= 3 ? v : MINI_PROGRESS_YTM;
    }

    static void setMiniProgressStyle(Context context, int style) {
        prefs(context).edit().putInt("layout_mini_progress_style", Math.max(0, Math.min(3, style))).apply();
    }
}
