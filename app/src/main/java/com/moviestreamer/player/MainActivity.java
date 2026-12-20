package com.moviestreamer.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final int BG = Color.parseColor("#0F1115"), CARD = Color.parseColor("#181B22"),
            ACCENT = Color.parseColor("#7C5CFF"), MUTED = Color.parseColor("#8B91A1");

    Prefs prefs;
    List<Server> servers;
    Server cur;
    List<Movie> all = new ArrayList<>(), shown = new ArrayList<>();
    GridView grid;
    TextView status, empty, chipAll, chipCont, chipFav, chipSort;
    ProgressBar spin;
    EditText search;
    int filter = 0, sort, colW;
    final ExecutorService io = Executors.newFixedThreadPool(3);
    final Handler ui = new Handler(Looper.getMainLooper());
    final LruCache<String, Bitmap> cache = new LruCache<>(80);
    static final String[] SORTS = {"A–Z", "Z–A", "Recent"};

    int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    TextView chip(String t, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(13);
        v.setPadding(dp(14), dp(8), dp(14), dp(8));
        v.setBackground(round(CARD, 20));
        v.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        sort = prefs.sort();
        int widthDp = (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
        int cols = Math.max(2, widthDp / 190);
        colW = (getResources().getDisplayMetrics().widthPixels - dp(16) * 2 - dp(10) * (cols - 1)) / cols;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(12), dp(16), 0);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Movie Player");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView srv = chip("📡 Servers", v -> showServers());
        srv.setBackground(round(ACCENT, 20));
        head.addView(srv);
        root.addView(head);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(12);
        status.setPadding(0, dp(4), 0, dp(8));
        root.addView(status);

        search = new EditText(this);
        search.setHint("Search movies");
        search.setHintTextColor(MUTED);
        search.setTextColor(Color.WHITE);
        search.setSingleLine();
        search.setBackground(round(CARD, 12));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { applyFilter(); }
            public void afterTextChanged(Editable s) { }
        });
        root.addView(search);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(10), 0, dp(10));
        chipAll = chip("All", v -> { filter = 0; applyFilter(); });
        chipCont = chip("Continue", v -> { filter = 1; applyFilter(); });
        chipFav = chip("★ Favorites", v -> { filter = 2; applyFilter(); });
        chipSort = chip("Sort: " + SORTS[sort], v -> { sort = (sort + 1) % 3; prefs.setSort(sort); applyFilter(); });
        chips.addView(chipAll); chips.addView(chipCont); chips.addView(chipFav); chips.addView(chipSort);
        chips.addView(chip("🎲 Surprise me", v -> surprise()));
        chips.addView(chip("🔗 Play link", v -> playLink()));
        chips.addView(chip("↻ Refresh", v -> load()));
        hs.addView(chips);
        root.addView(hs);

        FrameLayout body = new FrameLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(cols);
        grid.setHorizontalSpacing(dp(10));
        grid.setVerticalSpacing(dp(14));
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, dp(16));
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> play(pos));
        grid.setOnItemLongClickListener((p, v, pos, id) -> { itemMenu(shown.get(pos)); return true; });
        body.addView(grid);
        empty = new TextView(this);
        empty.setTextColor(MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), 0, dp(24), 0);
        body.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        spin = new ProgressBar(this);
        body.addView(spin, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        spin.setVisibility(View.GONE);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        servers = prefs.servers();
        for (Server s : servers) if (s.id().equals(prefs.currentId())) cur = s;
        if (cur == null && !servers.isEmpty()) cur = servers.get(0);
        if (cur == null) {
            empty.setText("No server yet.\nTap “Servers” to scan your Wi-Fi for Movie Streamer.");
            showServers();
        } else load();
    }

    @Override protected void onResume() {
        super.onResume();
        adapter.notifyDataSetChanged();
        if (filter == 1) applyFilter();
    }

    // ---------- servers ----------
    void showServers() {
        List<String> items = new ArrayList<>();
        for (Server s : servers) items.add((s == cur ? "✓ " : "") + s.name + "  (" + s.id() + ")");
        items.add("🔍  Scan Wi-Fi for servers");
        items.add("➕  Add by IP address");
        if (cur != null) items.add("🔑  Change password for current server");
        if (cur != null) items.add("🗑  Remove current server");
        new AlertDialog.Builder(this).setTitle("Servers")
                .setItems(items.toArray(new String[0]), (d, i) -> {
                    int n = servers.size();
                    if (i < n) { setCurrent(servers.get(i)); load(); }
                    else if (i == n) scan();
                    else if (i == n + 1) addManually();
                    else if (i == n + 2) askPassword(false);
                    else { servers.remove(cur); prefs.saveServers(servers); cur = servers.isEmpty() ? null : servers.get(0); all.clear(); applyFilter(); if (cur != null) load(); }
                }).setNegativeButton("Close", null).show();
    }

    void setCurrent(Server s) { cur = s; prefs.setCurrentId(s.id()); }

    void addServer(Server s) {
        for (Server e : servers) if (e.id().equals(s.id())) { setCurrent(e); return; }
        servers.add(s);
        prefs.saveServers(servers);
        setCurrent(s);
    }

    void scan() {
        AlertDialog wait = new AlertDialog.Builder(this).setMessage("Scanning your Wi-Fi…\nMake sure streaming is started in Movie Streamer.").setCancelable(false).show();
        io.execute(() -> {
            List<Server> f = Net.discover(this, 4000);
            ui.post(() -> {
                wait.dismiss();
                if (f.isEmpty()) {
                    Toast.makeText(this, "Nothing found. Add it by IP address instead.", Toast.LENGTH_LONG).show();
                    addManually();
                    return;
                }
                String[] n = new String[f.size()];
                for (int i = 0; i < n.length; i++) n[i] = f.get(i).name + "  (" + f.get(i).id() + ")";
                new AlertDialog.Builder(this).setTitle("Found").setItems(n, (d, i) -> { addServer(f.get(i)); load(); }).show();
            });
        });
    }

    void addManually() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        EditText host = new EditText(this); host.setHint("IP address, e.g. 192.168.1.20");
        EditText port = new EditText(this); port.setHint("Port (shown in Movie Streamer)"); port.setInputType(InputType.TYPE_CLASS_NUMBER); port.setText("8080");
        EditText pw = new EditText(this); pw.setHint("Stream password (if set)"); pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(host); l.addView(port); l.addView(pw);
        new AlertDialog.Builder(this).setTitle("Add server").setView(l)
                .setPositiveButton("Connect", (d, w) -> {
                    String h = host.getText().toString().trim();
                    int p = 8080;
                    if (h.contains(":")) { try { p = Integer.parseInt(h.substring(h.indexOf(':') + 1)); } catch (Exception ignored) { } h = h.substring(0, h.indexOf(':')); }
                    else { try { p = Integer.parseInt(port.getText().toString().trim()); } catch (Exception ignored) { } }
                    if (h.isEmpty()) return;
                    Server s = new Server("Movie Streamer", h, p);
                    s.password = pw.getText().toString();
                    addServer(s);
                    cur.password = s.password;
                    prefs.saveServers(servers);
                    load();
                }).setNegativeButton("Cancel", null).show();
    }

    void askPassword(boolean reload) {
        EditText pw = new EditText(this);
        pw.setHint("Stream password");
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pw.setText(cur.password);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(pw);
        new AlertDialog.Builder(this).setTitle(reload ? "Password required" : "Password").setView(f)
                .setPositiveButton("OK", (d, w) -> { cur.password = pw.getText().toString(); prefs.saveServers(servers); load(); })
                .setNegativeButton("Cancel", null).show();
    }

    // ---------- library ----------
    void load() {
        if (cur == null) return;
        spin.setVisibility(View.VISIBLE);
        empty.setText("");
        status.setText("Connecting to " + cur.id() + "…");
        final Server s = cur;
        io.execute(() -> {
            try {
                List<Movie> l = Net.loadMovies(s);
                ui.post(() -> {
                    if (s != cur) return;
                    spin.setVisibility(View.GONE);
                    all = l;
                    applyFilter();
                });
            } catch (Net.AuthException e) {
                ui.post(() -> { spin.setVisibility(View.GONE); status.setText("Password needed"); askPassword(true); });
            } catch (IOException e) {
                ui.post(() -> {
                    spin.setVisibility(View.GONE);
                    all.clear();
                    applyFilter();
                    status.setText("Can't reach " + s.id());
                    empty.setText("Could not connect.\nCheck that streaming is started in Movie Streamer and that both phones are on the same Wi-Fi.\n\n" + e.getMessage());
                });
            }
        });
    }

    void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown = new ArrayList<>();
        for (Movie m : all) {
            if (!q.isEmpty() && !m.title.toLowerCase(Locale.ROOT).contains(q)) continue;
            if (filter == 1 && !(prefs.progress(m.key) > 0.01f && prefs.progress(m.key) < 0.97f)) continue;
            if (filter == 2 && !prefs.isFav(m.key)) continue;
            shown.add(m);
        }
        Collections.sort(shown, (a, b) -> {
            if (filter == 1 || sort == 2) return Long.compare(prefs.lastPlayed(b.key), prefs.lastPlayed(a.key));
            int c = a.title.compareToIgnoreCase(b.title);
            return sort == 1 ? -c : c;
        });
        for (TextView t : new TextView[]{chipAll, chipCont, chipFav}) t.setBackground(round(CARD, 20));
        (filter == 0 ? chipAll : filter == 1 ? chipCont : chipFav).setBackground(round(ACCENT, 20));
        chipSort.setText("Sort: " + SORTS[sort]);
        if (cur != null && !all.isEmpty()) status.setText(all.size() + " movies · " + cur.name + " · " + cur.id());
        if (shown.isEmpty() && !all.isEmpty()) empty.setText(filter == 1 ? "Nothing in progress yet." : filter == 2 ? "No favorites yet. Long-press a movie." : "No matches.");
        else if (!shown.isEmpty()) empty.setText("");
        else if (cur != null && empty.getText().length() == 0 && spin.getVisibility() != View.VISIBLE) empty.setText("No videos on the server yet.\nAdd some in the Movie Streamer app.");
        adapter.notifyDataSetChanged();
    }

    void play(int pos) {
        Session.movies = new ArrayList<>(shown);
        Session.index = pos;
        Session.password = cur == null ? null : cur.password;
        startActivity(new Intent(this, PlayerActivity.class));
    }

    void surprise() {
        if (shown.isEmpty()) return;
        play(new Random().nextInt(shown.size()));
    }

    void playLink() {
        EditText e = new EditText(this);
        e.setHint("http://…/video.mp4 or .m3u8");
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle("Play a link").setView(f)
                .setPositiveButton("Play", (d, w) -> {
                    String u = e.getText().toString().trim();
                    if (u.isEmpty()) return;
                    Session.movies = null;
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u), this, PlayerActivity.class));
                }).setNegativeButton("Cancel", null).show();
    }

    void itemMenu(Movie m) {
        boolean fav = prefs.isFav(m.key);
        new AlertDialog.Builder(this).setTitle(m.title)
                .setItems(new String[]{fav ? "Remove from favorites" : "★ Add to favorites", "Start from beginning", "Mark as unwatched"}, (d, i) -> {
                    if (i == 0) prefs.toggleFav(m.key);
                    else if (i == 1) { prefs.clearPos(m.key); play(shown.indexOf(m)); return; }
                    else prefs.clearPos(m.key);
                    applyFilter();
                }).show();
    }

    // ---------- thumbnails ----------
    Bitmap thumb(Movie m) {
        File f = new File(getCacheDir(), "t_" + Integer.toHexString(m.key.hashCode()) + ".jpg");
        if (f.exists()) return android.graphics.BitmapFactory.decodeFile(f.getPath());
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            Map<String, String> h = new HashMap<>();
            String a = Net.auth(cur == null ? null : cur.password);
            if (a != null) h.put("Authorization", a);
            r.setDataSource(m.url, h);
            long dur = 0;
            try { dur = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)); } catch (Exception ignored) { }
            Bitmap b = r.getFrameAtTime(Math.max(5000, dur / 10) * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) return null;
            int w = 400, hh = b.getHeight() * w / b.getWidth();
            Bitmap s = Bitmap.createScaledBitmap(b, w, hh, true);
            try (FileOutputStream o = new FileOutputStream(f)) { s.compress(Bitmap.CompressFormat.JPEG, 80, o); } catch (IOException ignored) { }
            return s;
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(round(CARD, 12));
                FrameLayout t = new FrameLayout(MainActivity.this);
                h = new Holder();
                h.img = new ImageView(MainActivity.this);
                h.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.img.setBackgroundColor(Color.parseColor("#232733"));
                t.addView(h.img, new FrameLayout.LayoutParams(-1, -1));
                h.star = new TextView(MainActivity.this);
                h.star.setText("★");
                h.star.setTextColor(Color.parseColor("#FFC107"));
                h.star.setTextSize(18);
                h.star.setPadding(dp(8), dp(4), dp(8), 0);
                t.addView(h.star, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
                h.bar = new View(MainActivity.this);
                h.bar.setBackgroundColor(ACCENT);
                t.addView(h.bar, new FrameLayout.LayoutParams(0, dp(3), Gravity.BOTTOM | Gravity.START));
                card.addView(t, new LinearLayout.LayoutParams(colW, colW * 9 / 16));
                h.title = new TextView(MainActivity.this);
                h.title.setTextColor(Color.WHITE);
                h.title.setTextSize(13);
                h.title.setMaxLines(2);
                h.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.title.setPadding(dp(10), dp(8), dp(10), dp(10));
                h.title.setMinLines(2);
                card.addView(h.title);
                card.setTag(h);
                v = card;
            } else h = (Holder) v.getTag();
            Movie m = shown.get(i);
            h.title.setText(m.title);
            h.star.setVisibility(prefs.isFav(m.key) ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) h.bar.getLayoutParams();
            lp.width = (int) (colW * prefs.progress(m.key));
            h.bar.setLayoutParams(lp);
            h.img.setTag(m.key);
            Bitmap b = cache.get(m.key);
            if (b != null) h.img.setImageBitmap(b);
            else {
                h.img.setImageDrawable(null);
                final ImageView iv = h.img;
                io.execute(() -> {
                    if (!m.key.equals(iv.getTag())) return;
                    Bitmap bm = thumb(m);
                    if (bm != null) {
                        cache.put(m.key, bm);
                        ui.post(() -> { if (m.key.equals(iv.getTag())) iv.setImageBitmap(bm); });
                    }
                });
            }
            return v;
        }
    };

    static class Holder { ImageView img; TextView title, star; View bar; }
}
