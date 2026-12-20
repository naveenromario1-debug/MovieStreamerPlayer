package com.moviestreamer.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class PlayerActivity extends Activity {
    static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f};
    static final int[] RESIZE = {AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_ZOOM, AspectRatioFrameLayout.RESIZE_MODE_FILL};
    static final String[] RESIZE_NAMES = {"Fit", "Zoom (crop)", "Stretch"};

    ExoPlayer player;
    PlayerView pv;
    Prefs prefs;
    AudioManager am;
    FrameLayout root, lockOv;
    LinearLayout bar;
    TextView titleTv, flash, unlockBtn, autoNextBtn;
    final Handler h = new Handler(Looper.getMainLooper());
    boolean locked, inPip, autoNext = true;
    int resizeIdx;
    List<Movie> list;

    // gesture state
    boolean scrolling, seeking, brightnessSide;
    long seekStart, seekTarget;
    int startVol;
    float startBright;

    final Runnable saver = new Runnable() {
        @Override public void run() { saveProgress(); h.postDelayed(this, 5000); }
    };
    final Runnable hideFlash = () -> flash.setVisibility(View.GONE);
    final Runnable hideUnlock = () -> unlockBtn.setVisibility(View.GONE);

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28)
            getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        prefs = new Prefs(this);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);

        String pw = Session.password;
        int idx = Session.index;
        list = Session.movies;
        Uri link = getIntent().getData();
        if (link != null) {
            list = new ArrayList<>();
            String name = link.getLastPathSegment() == null ? link.toString() : link.getLastPathSegment();
            list.add(new Movie(name, link.toString()));
            idx = 0;
            pw = null;
        } else if (list == null || list.isEmpty()) { finish(); return; }

        buildUi();
        initPlayer(pw, idx);
    }

    // ---------- UI ----------
    TextView btn(String t, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(13);
        v.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#55000000"));
        g.setCornerRadius(dp(16));
        v.setBackground(g);
        v.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        pv = new PlayerView(this);
        pv.setControllerShowTimeoutMs(4000);
        pv.setControllerHideOnTouch(false);
        pv.setShowNextButton(true);
        pv.setShowPreviousButton(true);
        pv.setKeepContentOnPlayerReset(true);
        root.addView(pv, new FrameLayout.LayoutParams(-1, -1));

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xCC000000, 0x00000000}));
        bar.setPadding(dp(12), dp(8), dp(12), dp(24));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←", v -> finish());
        top.addView(back);
        titleTv = new TextView(this);
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(16);
        titleTv.setSingleLine();
        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(top);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(btn("⚡ Speed", v -> speedDialog()));
        row.addView(btn("🔊 Audio", v -> trackDialog(C.TRACK_TYPE_AUDIO, "Audio track")));
        row.addView(btn("💬 Subtitles", v -> trackDialog(C.TRACK_TYPE_TEXT, "Subtitles")));
        row.addView(btn("📂 Add subtitle file", v -> pickSubtitle()));
        row.addView(btn("🖼 Aspect", v -> { resizeIdx = (resizeIdx + 1) % 3; pv.setResizeMode(RESIZE[resizeIdx]); say(RESIZE_NAMES[resizeIdx]); }));
        autoNextBtn = btn("⏭ Auto-next: on", v -> {
            autoNext = !autoNext;
            player.setPauseAtEndOfMediaItems(!autoNext);
            autoNextBtn.setText("⏭ Auto-next: " + (autoNext ? "on" : "off"));
        });
        row.addView(autoNextBtn);
        row.addView(btn("😴 Sleep", v -> sleepDialog()));
        row.addView(btn("🔒 Lock", v -> lock(true)));
        if (Build.VERSION.SDK_INT >= 26) row.addView(btn("🗗 PiP", v -> enterPip()));
        hs.addView(row);
        bar.addView(hs);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        pv.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) vis -> bar.setVisibility(inPip ? View.GONE : vis));

        flash = new TextView(this);
        flash.setTextColor(Color.WHITE);
        flash.setTextSize(22);
        flash.setGravity(Gravity.CENTER);
        flash.setPadding(dp(20), dp(12), dp(20), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xAA000000);
        g.setCornerRadius(dp(14));
        flash.setBackground(g);
        flash.setVisibility(View.GONE);
        root.addView(flash, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        lockOv = new FrameLayout(this);
        lockOv.setClickable(true);
        lockOv.setVisibility(View.GONE);
        lockOv.setOnClickListener(v -> { unlockBtn.setVisibility(View.VISIBLE); h.removeCallbacks(hideUnlock); h.postDelayed(hideUnlock, 2500); });
        unlockBtn = btn("🔓 Tap to unlock", v -> lock(false));
        unlockBtn.setVisibility(View.GONE);
        lockOv.addView(unlockBtn, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START));
        root.addView(lockOv, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        // gestures: tap = show/hide controls, double-tap sides = ±10s, swipe: left=brightness, right=volume, horizontal=seek
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                scrolling = false; seeking = false;
                startVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                startBright = getBrightness();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (pv.isControllerFullyVisible()) pv.hideController(); else pv.showController();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                float x = e.getX(), w = pv.getWidth();
                if (x < w / 3) { player.seekTo(Math.max(0, player.getCurrentPosition() - 10000)); say("⏪ −10s"); }
                else if (x > 2 * w / 3) { player.seekTo(player.getCurrentPosition() + 10000); say("+10s ⏩"); }
                else { if (player.isPlaying()) player.pause(); else player.play(); }
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (!scrolling && player.isPlaying()) { player.setPlaybackSpeed(2f); say("2× while holding"); longHold = true; }
            }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e1 == null) return false;
                float tx = e2.getX() - e1.getX(), ty = e2.getY() - e1.getY();
                if (!scrolling) {
                    scrolling = true;
                    seeking = Math.abs(tx) > Math.abs(ty);
                    brightnessSide = e1.getX() < pv.getWidth() / 2f;
                    seekStart = player.getCurrentPosition();
                }
                if (seeking) {
                    long dur = Math.max(0, player.getDuration());
                    seekTarget = Math.max(0, Math.min(dur, seekStart + (long) (tx / pv.getWidth() * 120000)));
                    long delta = (seekTarget - seekStart) / 1000;
                    say(fmt(seekTarget) + "  (" + (delta >= 0 ? "+" : "") + delta + "s)", 60000);
                } else if (brightnessSide) {
                    float v = Math.max(0.02f, Math.min(1f, startBright - ty / pv.getHeight() * 1.3f));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = v;
                    getWindow().setAttributes(lp);
                    say("☀ " + (int) (v * 100) + "%", 800);
                } else {
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int v = Math.max(0, Math.min(max, Math.round(startVol - ty / pv.getHeight() * max * 1.3f)));
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    say("🔊 " + (int) (v * 100f / max) + "%", 800);
                }
                return true;
            }
        });
        pv.setOnTouchListener((v, ev) -> {
            gd.onTouchEvent(ev);
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                if (seeking && scrolling) player.seekTo(seekTarget);
                if (longHold) { player.setPlaybackSpeed(speed); longHold = false; }
                scrolling = false; seeking = false;
                h.postDelayed(hideFlash, 400);
            }
            return true;
        });
    }

    boolean longHold;
    float speed = 1f;

    float getBrightness() {
        float b = getWindow().getAttributes().screenBrightness;
        if (b >= 0) return b;
        try { return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS) / 255f; }
        catch (Exception e) { return 0.5f; }
    }

    void say(String t) { say(t, 900); }
    void say(String t, long ms) {
        flash.setText(t);
        flash.setVisibility(View.VISIBLE);
        h.removeCallbacks(hideFlash);
        h.postDelayed(hideFlash, ms);
    }

    static String fmt(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    // ---------- player ----------
    void initPlayer(String pw, int idx) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true);
        String a = Net.auth(pw);
        if (a != null) http.setDefaultRequestProperties(Collections.singletonMap("Authorization", a));
        player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http)))
                .setSeekBackIncrementMs(10000)
                .setSeekForwardIncrementMs(10000)
                .build();
        pv.setPlayer(player);

        List<MediaItem> items = new ArrayList<>();
        for (Movie m : list)
            items.add(new MediaItem.Builder().setUri(m.url).setMediaId(m.key)
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(m.title).build()).build());
        long resume = prefs.pos(list.get(idx).key);
        player.setMediaItems(items, idx, resume > 15000 ? resume : 0);
        if (resume > 15000) Toast.makeText(this, "Resuming at " + fmt(resume), Toast.LENGTH_SHORT).show();
        titleTv.setText(list.get(idx).title);

        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                if (item != null && item.mediaMetadata.title != null) titleTv.setText(item.mediaMetadata.title);
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) pv.showController();
            }
            @Override public void onPlaybackStateChanged(int st) {
                if (st == Player.STATE_ENDED) finishedCurrent();
            }
            @Override public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int reason) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && o.mediaItem != null) prefs.clearPos(o.mediaItem.mediaId);
            }
            @Override public void onPlayerError(PlaybackException e) { showError(e); }
        });
        player.prepare();
        player.play();
        h.postDelayed(saver, 5000);
    }

    void finishedCurrent() {
        MediaItem it = player.getCurrentMediaItem();
        if (it != null) prefs.clearPos(it.mediaId);
    }

    void saveProgress() {
        if (player == null) return;
        MediaItem it = player.getCurrentMediaItem();
        long dur = player.getDuration(), p = player.getCurrentPosition();
        if (it == null || dur <= 0 || dur == C.TIME_UNSET) return;
        if (p > dur - 30000) prefs.clearPos(it.mediaId);
        else if (p > 3000) prefs.savePos(it.mediaId, p, dur);
    }

    void showError(PlaybackException e) {
        Throwable c = e.getCause();
        String msg = "Playback error (" + e.getErrorCodeName() + ")";
        if (c instanceof HttpDataSource.InvalidResponseCodeException) {
            int code = ((HttpDataSource.InvalidResponseCodeException) c).responseCode;
            msg = code == 401 ? "Wrong or missing stream password. Go back and update the server password." : "Server answered HTTP " + code;
        } else if (c instanceof HttpDataSource.HttpDataSourceException) {
            msg = "Can't reach the server. Is streaming still running and are you on the same Wi-Fi?";
        }
        new AlertDialog.Builder(this).setTitle("Can't play").setMessage(msg)
                .setPositiveButton("Retry", (d, w) -> { player.prepare(); player.play(); })
                .setNegativeButton("Close", (d, w) -> finish()).show();
    }

    // ---------- feature dialogs ----------
    void speedDialog() {
        String[] n = new String[SPEEDS.length];
        for (int i = 0; i < n.length; i++) n[i] = (SPEEDS[i] == 1f ? "Normal" : SPEEDS[i] + "×");
        new AlertDialog.Builder(this).setTitle("Playback speed").setItems(n, (d, i) -> {
            speed = SPEEDS[i];
            player.setPlaybackSpeed(speed);
            say(n[i]);
        }).show();
    }

    String label(Format f, int type, int n) {
        StringBuilder s = new StringBuilder();
        if (f.label != null) s.append(f.label);
        else if (f.language != null && !"und".equals(f.language)) s.append(new Locale(f.language).getDisplayLanguage());
        else s.append(type == C.TRACK_TYPE_AUDIO ? "Audio " : "Subtitle ").append(n);
        if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) s.append(" · ").append(f.channelCount > 2 ? f.channelCount - 1 + ".1" : f.channelCount == 2 ? "stereo" : "mono");
        return s.toString();
    }

    void trackDialog(int type, String title) {
        List<String> names = new ArrayList<>();
        List<Tracks.Group> groups = new ArrayList<>();
        List<Integer> idxs = new ArrayList<>();
        int n = 0;
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                n++;
                names.add((g.isTrackSelected(i) ? "✓ " : "") + label(g.getTrackFormat(i), type, n));
                groups.add(g); idxs.add(i);
            }
        }
        boolean isText = type == C.TRACK_TYPE_TEXT;
        if (isText) names.add(0, "Off");
        if (names.isEmpty() || (isText && names.size() == 1)) {
            say(isText ? "No subtitles in this video. Use “Add subtitle file”." : "No alternative audio tracks", 1800);
            return;
        }
        new AlertDialog.Builder(this).setTitle(title).setItems(names.toArray(new String[0]), (d, which) -> {
            androidx.media3.common.TrackSelectionParameters.Builder pb = player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(type);
            if (isText && which == 0) pb.setTrackTypeDisabled(type, true);
            else {
                int k = isText ? which - 1 : which;
                pb.setTrackTypeDisabled(type, false).setOverrideForType(new TrackSelectionOverride(groups.get(k).getMediaTrackGroup(), idxs.get(k)));
            }
            player.setTrackSelectionParameters(pb.build());
        }).show();
    }

    void sleepDialog() {
        String[] o = {"Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "End of this movie"};
        new AlertDialog.Builder(this).setTitle("Sleep timer").setItems(o, (d, i) -> {
            h.removeCallbacks(sleepRun);
            if (i == 0) say("Sleep timer off");
            else if (i == 5) { autoNext = false; player.setPauseAtEndOfMediaItems(true); autoNextBtn.setText("⏭ Auto-next: off"); say("Will pause after this movie", 1800); }
            else { h.postDelayed(sleepRun, i * 15L * 60000); say("Pausing in " + i * 15 + " min", 1800); }
        }).show();
    }

    final Runnable sleepRun = () -> { player.pause(); Toast.makeText(this, "Sleep timer: paused", Toast.LENGTH_LONG).show(); };

    void pickSubtitle() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, 7);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 7 || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        String name = "subtitle";
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
        } catch (Exception ignored) { }
        String l = name.toLowerCase(Locale.ROOT), mime;
        if (l.endsWith(".srt")) mime = MimeTypes.APPLICATION_SUBRIP;
        else if (l.endsWith(".vtt")) mime = MimeTypes.TEXT_VTT;
        else if (l.endsWith(".ass") || l.endsWith(".ssa")) mime = MimeTypes.TEXT_SSA;
        else if (l.endsWith(".ttml") || l.endsWith(".xml")) mime = MimeTypes.APPLICATION_TTML;
        else { Toast.makeText(this, "Use an .srt, .vtt, .ass or .ttml file", Toast.LENGTH_LONG).show(); return; }
        MediaItem.SubtitleConfiguration sc = new MediaItem.SubtitleConfiguration.Builder(u)
                .setMimeType(mime).setLanguage("und").setLabel(name).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build();
        int idx = player.getCurrentMediaItemIndex();
        long pos = player.getCurrentPosition();
        MediaItem n = player.getCurrentMediaItem().buildUpon().setSubtitleConfigurations(Collections.singletonList(sc)).build();
        player.replaceMediaItem(idx, n);
        player.seekTo(idx, pos);
        say("Subtitle loaded: " + name, 1800);
    }

    void lock(boolean on) {
        locked = on;
        lockOv.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) { pv.hideController(); say("🔒 Locked", 1200); }
        unlockBtn.setVisibility(View.GONE);
    }

    // ---------- PiP / lifecycle ----------
    void enterPip() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        } catch (Exception e) { Toast.makeText(this, "Picture-in-picture isn't available", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onUserLeaveHint() {
        if (player != null && player.isPlaying() && !locked) enterPip();
    }

    @Override public void onPictureInPictureModeChanged(boolean in, Configuration cfg) {
        super.onPictureInPictureModeChanged(in, cfg);
        inPip = in;
        pv.setUseController(!in);
        bar.setVisibility(View.GONE);
    }

    @Override public void onBackPressed() {
        if (locked) { say("Locked – tap the screen to unlock", 1500); return; }
        super.onBackPressed();
    }

    void hideSystem() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideSystem(); }

    @Override protected void onStop() {
        super.onStop();
        saveProgress();
        if (player != null && !inPip) player.pause();
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (player != null) { saveProgress(); player.release(); player = null; }
        super.onDestroy();
    }
}
