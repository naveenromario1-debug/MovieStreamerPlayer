package com.moviestreamer.player;

import android.content.Context;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.text.Html;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Talks to the Movie Streamer server: HTTP + Basic auth, /playlist.m3u, SSDP discovery. */
class Net {
    static class AuthException extends IOException {
        AuthException() { super("Password required or wrong"); }
    }

    static String auth(String pw) {
        if (pw == null || pw.isEmpty()) return null;
        // Movie Streamer only checks the password, the user name is ignored.
        return "Basic " + Base64.encodeToString(("movie:" + pw).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private static String get(String url, String pw) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        String a = auth(pw);
        if (a != null) c.setRequestProperty("Authorization", a);
        try {
            int code = c.getResponseCode();
            if (code == 401 || code == 403) throw new AuthException();
            if (code != 200) throw new IOException("Server answered HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                return o.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    static List<Movie> loadMovies(Server s) throws IOException {
        List<Movie> l = parseM3u(get(s.base() + "/playlist.m3u", s.password), s.base());
        if (l.isEmpty()) l = parseHtml(get(s.base() + "/", s.password), s.base());
        return l;
    }

    private static String resolve(String base, String u) {
        if (u.startsWith("http://") || u.startsWith("https://")) return u;
        return base + (u.startsWith("/") ? "" : "/") + u;
    }

    private static String nameFromUrl(String u) {
        String seg = Uri.parse(u).getLastPathSegment();
        return seg == null ? u : seg;
    }

    static List<Movie> parseM3u(String body, String base) {
        List<Movie> l = new ArrayList<>();
        String title = null;
        for (String raw : body.split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                int i = line.indexOf(',');
                title = i >= 0 ? line.substring(i + 1).trim() : null;
            } else if (!line.startsWith("#")) {
                String url = resolve(base, line);
                l.add(new Movie(title == null || title.isEmpty() ? nameFromUrl(url) : title, url));
                title = null;
            }
        }
        return l;
    }

    static List<Movie> parseHtml(String html, String base) {
        List<Movie> l = new ArrayList<>();
        Matcher m = Pattern.compile("<a href=['\"]([^'\"]*?/video/[^'\"]*)['\"][^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
        while (m.find()) {
            String t = Html.fromHtml(m.group(2), Html.FROM_HTML_MODE_LEGACY).toString().trim();
            String url = resolve(base, m.group(1));
            l.add(new Movie(t.isEmpty() ? nameFromUrl(url) : t, url));
        }
        return l;
    }

    /** SSDP search; returns Movie Streamer servers found on the Wi-Fi network. */
    static List<Server> discover(Context ctx, int ms) {
        Map<String, Server> found = new LinkedHashMap<>();
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = wm.createMulticastLock("msplayer");
        lock.setReferenceCounted(false);
        lock.acquire();
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(400);
            byte[] q = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            long end = System.currentTimeMillis() + ms;
            long nextSend = 0;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextSend) {
                    sock.send(new DatagramPacket(q, q.length, group, 1900));
                    nextSend = System.currentTimeMillis() + 1200;
                }
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    sock.receive(p);
                    String r = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    if (!r.toLowerCase().contains("moviestreamer")) continue;
                    Matcher m = Pattern.compile("(?im)^LOCATION:\\s*(\\S+)").matcher(r);
                    if (!m.find()) continue;
                    URL loc = new URL(m.group(1));
                    int port = loc.getPort() > 0 ? loc.getPort() : 80;
                    String id = loc.getHost() + ":" + port;
                    if (found.containsKey(id)) continue;
                    String name = "Movie Streamer";
                    try {
                        Matcher n = Pattern.compile("<friendlyName>(.*?)</friendlyName>").matcher(get(m.group(1), null));
                        if (n.find()) name = n.group(1);
                    } catch (Exception ignored) { }
                    found.put(id, new Server(name, loc.getHost(), port));
                } catch (java.net.SocketTimeoutException ignored) { }
            }
        } catch (Exception ignored) {
        } finally {
            lock.release();
        }
        return new ArrayList<>(found.values());
    }
}
