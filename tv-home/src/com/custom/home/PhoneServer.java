package com.custom.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A small web server on the home Wi-Fi, so a phone can send notes, photos and settings to the
 * TV. Every request must carry the TV's secret key, which is only shown in the QR code on
 * screen. Nothing goes over the internet.
 */
final class PhoneServer {

    static final int PORT = 8642;
    private static final int MAX_BODY = 12 * 1024 * 1024;
    static final int MAX_PHOTOS = 100;

    private static PhoneServer running;

    private final Context c;
    private ServerSocket socket;
    private Thread acceptor;
    private final ExecutorService workers = Executors.newFixedThreadPool(2);

    private PhoneServer(Context c) { this.c = c.getApplicationContext(); }

    static synchronized void start(Context c) {
        if (running != null) return;
        running = new PhoneServer(c);
        running.open();
    }

    static synchronized void stop() {
        if (running == null) return;
        running.close();
        running = null;
    }

    // ---------------------------------------------------------------- address and key

    static String key(Context c) {
        String k = Store.prefs(c).getString("phone_key", null);
        if (k == null) k = newKey(c);
        return k;
    }

    static String newKey(Context c) {
        String abc = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        Store.prefs(c).edit().putString("phone_key", sb.toString()).apply();
        return sb.toString();
    }

    /** The TV's address on the home network, or null when it isn't connected. */
    static String address() {
        try {
            String fallback = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || !a.isSiteLocalAddress()) continue;
                    String name = ni.getName();
                    if (name.startsWith("wlan") || name.startsWith("eth")) return a.getHostAddress();
                    if (fallback == null) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    static String url(Context c) {
        String ip = address();
        return ip == null ? null : "http://" + ip + ":" + PORT + "/?k=" + key(c);
    }

    // ---------------------------------------------------------------- server

    private void open() {
        acceptor = new Thread(() -> {
            try {
                socket = new ServerSocket(PORT);
                while (!socket.isClosed()) {
                    final Socket s = socket.accept();
                    s.setSoTimeout(20_000);
                    workers.execute(() -> handle(s));
                }
            } catch (Exception ignored) {
                // closed, or the port is busy: the phone page will say the TV can't be reached
            }
        }, "phone-server");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    private void close() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        workers.shutdownNow();
    }

    private static final class Req {
        String method, path;
        final Map<String, String> query = new HashMap<>();
        final Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];

        JSONObject json() throws Exception { return new JSONObject(new String(body, StandardCharsets.UTF_8)); }
    }

    private void handle(Socket s) {
        try (Socket sock = s) {
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();
            Req r = read(in);
            if (r == null) return;
            if (!key(c).equals(r.query.get("k"))) {
                send(out, 403, "text/html; charset=utf-8", page("This link has expired",
                        "Scan the code on the TV again to get a fresh link.").getBytes(StandardCharsets.UTF_8));
                return;
            }
            route(r, out);
        } catch (Throwable ignored) {
            // a phone that drops the connection mid-request is not a problem
        }
    }

    private static Req read(InputStream in) throws Exception {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int prev3 = 0, b;
        while ((b = in.read()) != -1) {
            head.write(b);
            prev3 = (prev3 << 8 | b);
            if ((prev3 & 0xFFFFFFFF) == 0x0D0A0D0A) break;
            if (head.size() > 16 * 1024) return null;
        }
        String[] lines = head.toString("ISO-8859-1").split("\r\n");
        if (lines.length == 0) return null;
        String[] first = lines[0].split(" ");
        if (first.length < 2) return null;
        Req r = new Req();
        r.method = first[0];
        String target = first[1];
        int q = target.indexOf('?');
        r.path = q < 0 ? target : target.substring(0, q);
        if (q >= 0) {
            for (String kv : target.substring(q + 1).split("&")) {
                int e = kv.indexOf('=');
                if (e > 0) r.query.put(URLDecoder.decode(kv.substring(0, e), "UTF-8"), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            }
        }
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) r.headers.put(lines[i].substring(0, colon).trim().toLowerCase(), lines[i].substring(colon + 1).trim());
        }
        String len = r.headers.get("content-length");
        if (len != null) {
            int n = Integer.parseInt(len);
            if (n < 0 || n > MAX_BODY) return null;
            byte[] body = new byte[n];
            int off = 0;
            while (off < n) {
                int k = in.read(body, off, n - off);
                if (k < 0) break;
                off += k;
            }
            r.body = off == n ? body : Arrays.copyOf(body, off);
        }
        return r;
    }

    private void route(Req r, OutputStream out) throws Exception {
        String p = r.path;
        if (p.equals("/") && r.method.equals("GET")) {
            send(out, 200, "text/html; charset=utf-8", asset("phone/index.html"));
        } else if (p.equals("/api/state")) {
            json(out, state());
        } else if (p.equals("/api/note") && r.method.equals("POST")) {
            JSONObject o = r.json();
            String text = clip(o.optString("text"), 280), from = clip(o.optString("from"), 30);
            if (text.trim().isEmpty()) { json(out, err("Write something first")); return; }
            Store.addNote(c, text.trim(), from.trim());
            json(out, ok());
        } else if (p.equals("/api/notes/clear") && r.method.equals("POST")) {
            Store.clearNotes(c);
            json(out, ok());
        } else if (p.equals("/api/photo") && r.method.equals("POST")) {
            json(out, MyPhotos.save(c, r.body) ? ok() : err("That file isn't a photo the TV can read"));
        } else if (p.equals("/api/photos/clear") && r.method.equals("POST")) {
            MyPhotos.clear(c);
            json(out, ok());
        } else if (p.equals("/api/city") && r.method.equals("GET")) {
            String name = clip(r.query.containsKey("q") ? r.query.get("q") : "", 60);
            JSONObject res = Store.getJson("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name="
                    + URLEncoder.encode(name, "UTF-8"));
            JSONArray list = new JSONArray();
            JSONArray found = res.optJSONArray("results");
            for (int i = 0; found != null && i < found.length(); i++) {
                JSONObject f = found.getJSONObject(i);
                String place = f.optString("name");
                String where = f.optString("admin1");
                String country = f.optString("country");
                list.put(new JSONObject().put("name", place)
                        .put("detail", (where.isEmpty() || where.equals(place) ? "" : where + ", ") + country)
                        .put("lat", f.getDouble("latitude")).put("lon", f.getDouble("longitude")));
            }
            json(out, new JSONObject().put("ok", true).put("results", list));
        } else if (p.equals("/api/city") && r.method.equals("POST")) {
            JSONObject o = r.json();
            Store.setCity(c, new Store.City(clip(o.getString("name"), 60), o.getDouble("lat"), o.getDouble("lon")));
            Weather.refresh(c, true);
            json(out, ok());
        } else if (p.equals("/api/countdown") && r.method.equals("POST")) {
            JSONObject o = r.json();
            String date = o.optString("date");
            if (!date.matches("\\d{4}-\\d{2}-\\d{2}")) { json(out, err("Pick a date")); return; }
            Store.setCountdown(c, clip(o.optString("label", "Countdown"), 40), date);
            json(out, ok());
        } else if (p.equals("/api/clocks") && r.method.equals("POST")) {
            JSONObject o = r.json();
            String a = o.optString("a"), b = o.optString("b");
            if (!validZone(a) || !validZone(b)) { json(out, err("Unknown city")); return; }
            Store.setWorldClocks(c, a, b);
            json(out, ok());
        } else {
            send(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean validZone(String id) {
        return !id.isEmpty() && java.util.TimeZone.getTimeZone(id).getID().equals(id);
    }

    private JSONObject state() throws Exception {
        Store.City city = Store.city(c);
        JSONObject o = new JSONObject().put("ok", true)
                .put("city", city.name).put("cityChosen", Store.cityChosen(c))
                .put("photos", MyPhotos.count(c));
        String[] cd = Store.countdown(c);
        if (cd != null) o.put("countdown", new JSONObject().put("label", cd[0]).put("date", cd[1]));
        String[] wc = Store.worldClocks(c);
        o.put("clocks", new JSONArray().put(wc[0]).put(wc[1]));
        JSONArray notes = new JSONArray();
        for (Store.Note n : Store.notes(c)) notes.put(new JSONObject().put("text", n.text).put("from", n.from).put("at", n.at));
        o.put("notes", notes);
        return o;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static JSONObject ok() throws Exception { return new JSONObject().put("ok", true); }

    private static JSONObject err(String m) throws Exception { return new JSONObject().put("ok", false).put("error", m); }

    private static void json(OutputStream out, JSONObject o) throws Exception {
        send(out, 200, "application/json; charset=utf-8", o.toString().getBytes(StandardCharsets.UTF_8));
    }

    private byte[] asset(String name) throws Exception {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws Exception {
        String status = code == 200 ? "OK" : code == 403 ? "Forbidden" : "Not Found";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static String page(String title, String text) {
        return "<!DOCTYPE html><html><head><meta name=viewport content='width=device-width,initial-scale=1'><title>TV</title>"
                + "<style>body{font:17px -apple-system,system-ui,sans-serif;background:#0b0d12;color:#fff;padding:40px 24px}"
                + "p{color:#aab}</style></head><body><h2>" + title + "</h2><p>" + text + "</p></body></html>";
    }

    // ---------------------------------------------------------------- photos from the phone

    static final class MyPhotos {
        private MyPhotos() {}

        static File dir(Context c) {
            File d = new File(c.getFilesDir(), "photos");
            if (!d.exists()) d.mkdirs();
            return d;
        }

        /** Newest first. */
        static File[] list(Context c) {
            File[] f = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
            if (f == null) return new File[0];
            Arrays.sort(f, (a, b) -> b.getName().compareTo(a.getName()));
            return f;
        }

        static int count(Context c) { return list(c).length; }

        /** Scales the photo to at most 2560 pixels wide and stores it. */
        static boolean save(Context c, byte[] data) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (o.outWidth <= 0 || o.outHeight <= 0) return false;
                int sample = 1;
                while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 2560) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (b == null) return false;
                float k = 2560f / Math.max(b.getWidth(), b.getHeight());
                if (k < 1f) {
                    Bitmap s = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
                    if (s != b) b.recycle();
                    b = s;
                }
                File f = new File(dir(c), System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fo = new FileOutputStream(f)) {
                    b.compress(Bitmap.CompressFormat.JPEG, 90, fo);
                }
                b.recycle();
                File[] all = list(c);
                for (int i = MAX_PHOTOS; i < all.length; i++) all[i].delete();
                Store.changed("photos");
                return true;
            } catch (Throwable e) {
                return false;
            }
        }

        static void clear(Context c) {
            for (File f : list(c)) f.delete();
            Store.changed("photos");
        }
    }
}
