package app.tidecast.tv;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.json.*;

/** A person using Tidecast: their sources, settings and optional code. */
final class Profile {
    String id = UUID.randomUUID().toString(), name = "", salt = "", hash = "", current = "", start = BrowseActivity.HOME;
    final List<String> sources = new ArrayList<>();
    boolean askOpen = true, askSettings, auto, merge, recent = true, movies = true, series = true, next = true, catchUp = true, sort;

    boolean hasCode() { return !hash.isEmpty(); }

    void setCode(String code) {
        if (code == null) { salt = hash = ""; return; }
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        salt = hex(b);
        hash = digest(code, salt);
    }
    boolean opens(String code) { return MessageDigest.isEqual(digest(code, salt).getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8)); }

    private static String digest(String code, String salt) {
        try {
            PBEKeySpec k = new PBEKeySpec(code.toCharArray(), salt.getBytes(StandardCharsets.UTF_8), 5000, 160);
            return hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(k).getEncoded());
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x));
        return s.toString();
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("salt", salt).put("hash", hash).put("current", current).put("open", start)
                .put("sources", new JSONArray(sources)).put("askOpen", askOpen).put("askSettings", askSettings).put("auto", auto).put("merge", merge)
                .put("recent", recent).put("movies", movies).put("series", series).put("next", next).put("catchUp", catchUp).put("sort", sort);
    }
    static Profile from(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optString("id"); p.name = o.optString("name"); p.salt = o.optString("salt"); p.hash = o.optString("hash");
        p.current = o.optString("current"); 
        // Before version 2 there was no Home, and Live was what everyone started with.
        String old = o.optString("start", Item.LIVE);
        p.start = o.optString("open", old.equals(Item.LIVE) ? BrowseActivity.HOME : old);
        JSONArray a = o.optJSONArray("sources");
        for (int i = 0; a != null && i < a.length(); i++) p.sources.add(a.optString(i));
        p.askOpen = o.optBoolean("askOpen", true); p.askSettings = o.optBoolean("askSettings"); p.auto = o.optBoolean("auto"); p.merge = o.optBoolean("merge");
        p.recent = o.optBoolean("recent", true); p.movies = o.optBoolean("movies", true); p.series = o.optBoolean("series", true);
        p.next = o.optBoolean("next", true); p.catchUp = o.optBoolean("catchUp", true); p.sort = o.optBoolean("sort");
        return p;
    }
}
