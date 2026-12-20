package com.moviestreamer.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

class Prefs {
    private final SharedPreferences main, pos;

    Prefs(Context c) {
        main = c.getSharedPreferences("main", Context.MODE_PRIVATE);
        pos = c.getSharedPreferences("pos", Context.MODE_PRIVATE);
    }

    // ---- servers ----
    List<Server> servers() {
        List<Server> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(main.getString("servers", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Server s = new Server(o.getString("name"), o.getString("host"), o.getInt("port"));
                s.password = o.optString("pw", "");
                l.add(s);
            }
        } catch (Exception ignored) { }
        return l;
    }

    void saveServers(List<Server> l) {
        JSONArray a = new JSONArray();
        try {
            for (Server s : l) {
                JSONObject o = new JSONObject();
                o.put("name", s.name); o.put("host", s.host); o.put("port", s.port); o.put("pw", s.password);
                a.put(o);
            }
        } catch (Exception ignored) { }
        main.edit().putString("servers", a.toString()).apply();
    }

    String currentId() { return main.getString("current", ""); }
    void setCurrentId(String id) { main.edit().putString("current", id).apply(); }

    int sort() { return main.getInt("sort", 0); }
    void setSort(int s) { main.edit().putInt("sort", s).apply(); }

    // ---- favourites ----
    boolean isFav(String key) { return main.getStringSet("favs", new HashSet<>()).contains(key); }
    boolean toggleFav(String key) {
        Set<String> s = new HashSet<>(main.getStringSet("favs", new HashSet<>()));
        boolean now = !s.remove(key);
        if (now) s.add(key);
        main.edit().putStringSet("favs", s).apply();
        return now;
    }

    // ---- watch progress: "pos,dur,timestamp" ----
    void savePos(String key, long p, long dur) {
        pos.edit().putString(key, p + "," + dur + "," + System.currentTimeMillis()).apply();
    }
    void clearPos(String key) { pos.edit().remove(key).apply(); }
    private long[] get(String key) {
        String v = pos.getString(key, null);
        if (v == null) return null;
        try {
            String[] p = v.split(",");
            return new long[]{Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2])};
        } catch (Exception e) { return null; }
    }
    long pos(String key) { long[] g = get(key); return g == null ? 0 : g[0]; }
    long lastPlayed(String key) { long[] g = get(key); return g == null ? 0 : g[2]; }
    float progress(String key) {
        long[] g = get(key);
        return (g == null || g[1] <= 0) ? 0f : Math.min(1f, (float) g[0] / g[1]);
    }
}
