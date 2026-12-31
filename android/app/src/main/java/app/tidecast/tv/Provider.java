package app.tidecast.tv;

import android.net.Uri;
import android.util.Base64;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Talks to an Xtream server or reads an M3U playlist. Call from a background thread. */
final class Provider {
    static final String UA = "Tidecast/1.0";

    /** What is known about one movie or series. Any part can be missing. */
    static final class Details {
        String plot = "", cast = "", backdrop = "";
        final List<String> facts = new ArrayList<>();
        List<Item> episodes = new ArrayList<>();
    }

    static final class Show { long start, stop; String title = "", text = ""; }

    /** An error whose message is safe to show: it never contains the login or address. */
    static final class Problem extends IOException { Problem(String m) { super(m); } }

    volatile Source source;
    private final Map<String, List<Item>> cache = new HashMap<>();

    Provider(Source p) { source = p; }

    boolean xtream() { return "xtream".equals(source.type); }

    static String cleanServer(String s) throws Problem {
        s = s.trim();
        if (!s.matches("(?i)https?://.*")) s = "http://" + s;
        try {
            URL u = new URL(s);
            if (u.getHost().isEmpty()) throw new MalformedURLException();
            return u.getProtocol() + "://" + u.getAuthority() + u.getPath().replaceAll("(?i)/(player_api|get)\\.php$", "").replaceAll("/+$", "");
        } catch (MalformedURLException e) { throw new Problem("That server address is not valid."); }
    }

    // ---- HTTP ----
    static InputStream open(String address) throws IOException { return connect(address).getInputStream(); }

    static HttpURLConnection connect(String address) throws IOException {
        try {
            for (int i = 0; i < 6; i++) {
                URL u = new URL(address);
                if (!u.getProtocol().matches("https?")) throw new Problem("Only http and https addresses work.");
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(60000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", UA);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    address = new URL(u, c.getHeaderField("Location")).toString();
                    c.disconnect();
                    continue;
                }
                if (code == 401 || code == 403) throw new Problem("The provider refused this login.");
                if (code != 200) throw new Problem("The provider answered with error " + code + ".");
                return c;
            }
            throw new Problem("The provider redirected too many times.");
        } catch (Problem e) { throw e;
        } catch (MalformedURLException e) { throw new Problem("That address is not valid.");
        } catch (SocketTimeoutException e) { throw new Problem("The server took too long to answer.");
        } catch (IOException e) { throw new Problem("Could not reach the server. Check the address and your connection."); }
    }

    private interface Reading<T> { T read(JsonReader r) throws IOException; }

    private <T> T api(String action, String extra, Reading<T> f) throws IOException {
        String url = source.server + "/player_api.php?username=" + Uri.encode(source.user) + "&password=" + Uri.encode(source.pass)
                + (action == null ? "" : "&action=" + action) + extra;
        try (JsonReader r = new JsonReader(new InputStreamReader(open(url), StandardCharsets.UTF_8))) {
            r.setLenient(true);
            return f.read(r);
        } catch (Problem e) { throw e;
        } catch (IOException | IllegalStateException | NumberFormatException e) { throw new Problem("The provider sent an answer Tidecast does not understand."); }
    }

    private static String str(JsonReader r) throws IOException {
        switch (r.peek()) {
            case STRING: case NUMBER: return r.nextString();
            case BOOLEAN: return r.nextBoolean() ? "1" : "0";
            default: r.skipValue(); return "";
        }
    }

    /** Reads flat objects from a list, or from a map of lists, which some servers send instead. */
    private interface Each { void accept(Map<String, String> fields); }

    private static void each(JsonReader r, Each out) throws IOException {
        JsonToken t = r.peek();
        if (t == JsonToken.BEGIN_ARRAY) {
            r.beginArray();
            while (r.hasNext()) each(r, out);
            r.endArray();
        } else if (t == JsonToken.BEGIN_OBJECT) {
            Map<String, String> m = new HashMap<>();
            r.beginObject();
            while (r.hasNext()) {
                String k = r.nextName();
                JsonToken v = r.peek();
                // Nested containers under numeric keys are more entries; others are details we skip.
                if ((v == JsonToken.BEGIN_OBJECT || v == JsonToken.BEGIN_ARRAY) && k.matches("\\d+")) each(r, out);
                else if (v == JsonToken.BEGIN_OBJECT && k.equals("info")) for (Map.Entry<String, String> e : flat(r).entrySet()) m.put("info." + e.getKey(), e.getValue());
                else m.put(k, str(r));
            }
            r.endObject();
            if (!m.isEmpty()) out.accept(m);
        } else r.skipValue();
    }

    /** The plain values of one object. Of a list, such as backdrop pictures, the first. */
    private static Map<String, String> flat(JsonReader r) throws IOException {
        Map<String, String> m = new HashMap<>();
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return m; }
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            if (r.peek() != JsonToken.BEGIN_ARRAY) { m.put(k, str(r)); continue; }
            r.beginArray();
            String first = r.hasNext() ? str(r) : "";
            while (r.hasNext()) r.skipValue();
            r.endArray();
            m.put(k, first);
        }
        r.endObject();
        return m;
    }

    private static String get(Map<String, String> m, String... keys) {
        for (String k : keys) { String v = m.get(k); if (v != null && !v.isEmpty()) return v; }
        return "";
    }
    private static int num(String s, int d) { try { return Integer.parseInt(s.trim()); } catch (RuntimeException e) { return d; } }

    // ---- loading ----
    volatile long freshAt = System.currentTimeMillis();

    /** Many providers hand out a playlist link that is really a login. A login gives more: series and a guide. */
    static Source loginFromLink(String link) {
        try {
            Uri u = Uri.parse(link);
            String user = u.getQueryParameter("username"), pass = u.getQueryParameter("password");
            if (u.getPath() == null || !u.getPath().matches("(?i).*/(get|player_api)\\.php") || user == null || pass == null) return null;
            Source p = new Source();
            p.server = cleanServer(u.getScheme() + "://" + u.getEncodedAuthority() + u.getEncodedPath());
            p.user = user; p.pass = pass;
            return p;
        } catch (Problem | UnsupportedOperationException e) { return null; }
    }

    void connect() throws IOException {
        if (!xtream()) { for (Map.Entry<String, List<Item>> e : readOther().entrySet()) keep(e.getKey(), e.getValue()); return; }
        Map<String, String> user = new HashMap<>();
        api(null, "", r -> {
            r.beginObject();
            while (r.hasNext()) {
                if (r.nextName().equals("user_info") && r.peek() == JsonToken.BEGIN_OBJECT) {
                    r.beginObject();
                    while (r.hasNext()) user.put(r.nextName(), str(r));
                    r.endObject();
                } else r.skipValue();
            }
            r.endObject();
            return null;
        });
        if (!"1".equals(user.get("auth"))) throw new Problem("Wrong username or password.");
        String status = get(user, "status");
        if (!status.isEmpty() && !status.equals("Active")) throw new Problem("This account is " + status.toLowerCase(Locale.ROOT) + ".");
    }

    /** The list if it is already in memory, else null. Never waits. */
    synchronized List<Item> peek(String kind) { return cache.get(kind); }
    private void keep(String kind, List<Item> list) {
        String id = source.id;
        for (Item i : list) { i.source = id; if (i.episodes != null) for (Item e : i.episodes) e.source = id; }
        synchronized (this) { cache.put(kind, list); }
    }

    private final Object liveLock = new Object(), movieLock = new Object(), seriesLock = new Object();

    /** From memory, else from the copy saved last time, else from the provider. Each kind loads independently. */
    List<Item> load(String kind) throws IOException {
        synchronized (kind.equals(Item.LIVE) ? liveLock : kind.equals(Item.MOVIES) ? movieLock : seriesLock) {
            List<Item> have = peek(kind);
            if (have != null) return have;
            if (!xtream()) return new ArrayList<>();
            List<Item> out = ListCache.read(source, kind);
            if (out != null) freshAt = 0; // good enough to show now, but due a refresh
            else { out = fetchKind(kind); ListCache.write(source, kind, out); }
            keep(kind, out);
            return out;
        }
    }

    /** Loads everything again. The old lists stay in use until the new ones are complete. */
    void refresh() throws IOException {
        if (!xtream()) connect();
        else {
            List<String> kinds;
            synchronized (this) { kinds = new ArrayList<>(cache.keySet()); }
            for (String k : kinds) { List<Item> l = fetchKind(k); keep(k, l); ListCache.write(source, k, l); }
        }
        freshAt = System.currentTimeMillis();
    }

    private List<Item> fetchKind(String kind) throws IOException {
        String cats = kind.equals(Item.LIVE) ? "get_live_categories" : kind.equals(Item.MOVIES) ? "get_vod_categories" : "get_series_categories";
        String list = kind.equals(Item.LIVE) ? "get_live_streams" : kind.equals(Item.MOVIES) ? "get_vod_streams" : "get_series";
        // Both downloads run at the same time.
        java.util.concurrent.FutureTask<Map<String, String>> names = new java.util.concurrent.FutureTask<>(() -> {
            Map<String, String> g = new HashMap<>();
            api(cats, "", r -> { each(r, m -> g.put(get(m, "category_id"), get(m, "category_name"))); return null; });
            return g;
        });
        new Thread(names).start();
        List<Item> out = new ArrayList<>();
        api(list, "", r -> { each(r, m -> {
            Item i = new Item();
            i.kind = kind;
            i.id = get(m, "stream_id", "series_id");
            if (i.id.isEmpty()) return;
            i.name = get(m, "name", "title");
            if (i.name.isEmpty()) i.name = "Untitled";
            i.logo = get(m, "stream_icon", "cover");
            i.group = get(m, "category_id"); // replaced by its name below
            String ext = get(m, "container_extension");
            if (!ext.isEmpty()) i.ext = ext;
            out.add(i);
        }); return null; });
        Map<String, String> groups;
        try { groups = names.get(); }
        catch (java.util.concurrent.ExecutionException e) { if (e.getCause() instanceof IOException) throw (IOException) e.getCause(); throw new Problem("The provider's categories could not be read."); }
        catch (InterruptedException e) { throw new Problem("Loading was interrupted."); }
        for (Item i : out) { String g = groups.get(i.group); i.group = g == null || g.isEmpty() ? "Other" : g; }
        return out;
    }

    private final Map<String, Details> known = new LinkedHashMap<String, Details>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Details> e) { return size() > 80; }
    };
    /** Details that were already fetched, else null. Never waits. */
    Details peek(Item i) { synchronized (known) { return known.get(i.key()); } }

    Details details(Item i) throws IOException {
        Details d = peek(i);
        if (d != null) return d;
        Details out = new Details();
        boolean series = i.kind.equals(Item.SERIES);
        if (i.episodes != null) out.episodes = i.episodes;
        if (xtream() && i.url == null && !i.live()) {
            Map<String, String> m = new HashMap<>();
            api(series ? "get_series_info" : "get_vod_info", (series ? "&series_id=" : "&vod_id=") + Uri.encode(i.id), r -> {
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null; }
                r.beginObject();
                while (r.hasNext()) {
                    String k = r.nextName();
                    if (k.equals("info")) m.putAll(flat(r));
                    else if (k.equals("episodes") && series) each(r, x -> episode(i, x, out.episodes));
                    else r.skipValue();
                }
                r.endObject();
                return null;
            });
            out.plot = get(m, "plot", "description").trim();
            out.cast = get(m, "cast", "actors").trim();
            out.backdrop = get(m, "backdrop_path", "cover_big");
            String year = get(m, "releasedate", "releaseDate", "release_date", "year"), genre = get(m, "genre").trim(), time = length(m);
            if (year.matches("(19|20)\\d\\d.*") && !i.name.contains(year.substring(0, 4))) out.facts.add(year.substring(0, 4));
            try { double n = Double.parseDouble(get(m, "rating")); if (n > 0 && n <= 10) out.facts.add(String.format(Locale.ROOT, "★ %.1f", n)); } catch (NumberFormatException ignored) { }
            if (!time.isEmpty() && !series) out.facts.add(time);
            if (!genre.isEmpty()) out.facts.add(genre);
        }
        sort(out.episodes);
        synchronized (known) { known.put(i.key(), out); }
        return out;
    }
    private static String length(Map<String, String> m) {
        int min = num(get(m, "duration_secs"), 0) / 60;
        String[] t = get(m, "duration").split(":");
        if (min == 0 && t.length == 3) min = num(t[0], 0) * 60 + num(t[1], 0);
        return min <= 0 ? "" : min < 60 ? min + " min" : min / 60 + " h" + (min % 60 > 0 ? " " + min % 60 + " min" : "");
    }
    private static void episode(Item series, Map<String, String> m, List<Item> out) {
        Item e = new Item();
        e.kind = Item.EPISODE;
        e.id = get(m, "id");
        if (e.id.isEmpty()) return;
        e.season = num(get(m, "season"), 1);
        e.number = num(get(m, "episode_num"), 0);
        e.name = get(m, "title");
        if (e.name.isEmpty()) e.name = "Episode " + e.number;
        e.show = series.name; e.source = series.source;
        e.logo = get(m, "info.movie_image"); e.plot = get(m, "info.plot");
        if (!get(m, "container_extension").isEmpty()) e.ext = get(m, "container_extension");
        out.add(e);
    }
    private static void sort(List<Item> eps) {
        Collections.sort(eps, (a, b) -> a.season != b.season ? Integer.compare(a.season, b.season) : Integer.compare(a.number, b.number));
    }

    /** Addresses to try, best first. Raw TS comes first for live because it has less delay than HLS. */
    List<String> sources(Item i) {
        if (i.url != null) return Collections.singletonList(i.url);
        String login = "/" + Uri.encode(source.user) + "/" + Uri.encode(source.pass) + "/" + Uri.encode(i.id) + ".";
        if (i.live()) return Arrays.asList(source.server + "/live" + login + "ts", source.server + "/live" + login + "m3u8");
        return Collections.singletonList(source.server + (i.kind.equals(Item.MOVIES) ? "/movie" : "/series") + login + i.ext);
    }

    List<Show> guide(Item i) throws IOException {
        List<Show> out = new ArrayList<>();
        if (!xtream()) return out;
        long now = System.currentTimeMillis();
        api("get_short_epg", "&limit=6&stream_id=" + Uri.encode(i.id), r -> {
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null; }
            r.beginObject();
            while (r.hasNext()) {
                if (!r.nextName().equals("epg_listings")) { r.skipValue(); continue; }
                each(r, m -> {
                    Show s = new Show();
                    try {
                        s.start = Long.parseLong(get(m, "start_timestamp")) * 1000;
                        s.stop = Long.parseLong(get(m, "stop_timestamp")) * 1000;
                    } catch (NumberFormatException e) { return; }
                    s.title = b64(get(m, "title"));
                    s.text = b64(get(m, "description"));
                    if (s.stop > now) out.add(s);
                });
            }
            r.endObject();
            return null;
        });
        Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out;
    }
    private static String b64(String s) {
        try { return new String(Base64.decode(s, Base64.DEFAULT), StandardCharsets.UTF_8).trim(); } catch (IllegalArgumentException e) { return s; }
    }

    // ---- M3U ----
    private static final Pattern ATTR = Pattern.compile("([\\w-]+)=\"([^\"]*)\"");
    private static final Pattern FILE = Pattern.compile("(?i)\\.(mp4|mkv|avi|mov|m4v|webm)$");
    private static final Pattern EPISODE = Pattern.compile("(?i)^(.*?)[\\s._-]*S(\\d{1,2})\\s*[._-]?\\s*E(\\d{1,4})");

    private Map<String, List<Item>> readOther() throws IOException {
        if (source.type.equals("stream")) return single();
        if (source.type.equals("tuner")) return readTuner();
        HttpURLConnection c = connect(source.url);
        String type = c.getContentType();
        // A link to one stream instead of a list is fine too.
        if (type != null && type.matches("(?i)video/(mp2t|mp4).*")) { c.disconnect(); return single(); }
        return readPlaylist(c.getInputStream());
    }

    private static Map<String, List<Item>> lists(List<Item> live, List<Item> movies, List<Item> series) {
        Map<String, List<Item>> m = new HashMap<>();
        m.put(Item.LIVE, live); m.put(Item.MOVIES, movies); m.put(Item.SERIES, series);
        return m;
    }

    /** One stream address as a single channel, or a movie if it is a video file. */
    private Map<String, List<Item>> single() {
        Item i = new Item();
        boolean file = FILE.matcher(source.url.split("[?#]")[0]).find();
        i.kind = file ? Item.MOVIES : Item.LIVE;
        i.url = source.url; i.name = source.name; i.group = "Channels";
        List<Item> one = new ArrayList<>(Collections.singletonList(i)), none = new ArrayList<>();
        return file ? lists(none, one, new ArrayList<>()) : lists(one, none, new ArrayList<>());
    }

    /** HDHomeRun style network tuners publish their channels as JSON. */
    private Map<String, List<Item>> readTuner() throws IOException {
        List<Item> live = new ArrayList<>();
        try (JsonReader r = new JsonReader(new InputStreamReader(open(source.url), StandardCharsets.UTF_8))) {
            r.setLenient(true);
            each(r, m -> {
                if (get(m, "URL").isEmpty() || !get(m, "DRM").replace("0", "").isEmpty()) return;
                Item i = new Item();
                i.kind = Item.LIVE; i.url = get(m, "URL");
                i.name = (get(m, "GuideNumber") + " " + get(m, "GuideName")).trim();
                i.group = get(m, "HD").equals("1") ? "HD" : "Channels";
                live.add(i);
            });
        } catch (Problem e) { throw e;
        } catch (IOException | IllegalStateException e) { throw new Problem("No tuner answered at that address."); }
        if (live.isEmpty()) throw new Problem("This tuner has no channels. Run a channel scan on it first.");
        return lists(live, new ArrayList<>(), new ArrayList<>());
    }

    private Map<String, List<Item>> readPlaylist(InputStream body) throws IOException {
        List<Item> live = new ArrayList<>(), movies = new ArrayList<>(), series = new ArrayList<>();
        Map<String, Item> shows = new HashMap<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            Item info = null;
            boolean marked = false;
            for (String line; (line = in.readLine()) != null; ) {
                line = line.trim();
                if (line.startsWith("#EXT-X-TARGETDURATION") || line.startsWith("#EXT-X-STREAM-INF")) return single();
                if (line.contains("#EXTM3U")) marked = true;
                else if (line.startsWith("#EXTINF")) {
                    marked = true;
                    info = new Item();
                    info.group = "Other";
                    Matcher m = ATTR.matcher(line);
                    String alt = "";
                    while (m.find()) switch (m.group(1).toLowerCase(Locale.ROOT)) {
                        case "tvg-logo": info.logo = m.group(2); break;
                        case "tvg-name": alt = m.group(2); break;
                        case "group-title": if (!m.group(2).isEmpty()) info.group = m.group(2); break;
                    }
                    String rest = m.replaceAll("");
                    info.name = rest.substring(rest.indexOf(',') + 1).trim();
                    if (info.name.isEmpty()) info.name = alt.isEmpty() ? "Untitled" : alt;
                } else if (line.startsWith("#EXTGRP:") && info != null) info.group = line.substring(8).trim();
                else if (line.matches("(?i)https?://.*")) {
                    if (!marked) throw new Problem("That is not an M3U playlist.");
                    Item i = info != null ? info : new Item();
                    info = null;
                    if (i.name.isEmpty()) { i.name = "Untitled"; i.group = "Other"; }
                    i.url = line;
                    String path = line.split("[?#]")[0];
                    boolean file = FILE.matcher(path).find();
                    Matcher ep = EPISODE.matcher(i.name);
                    boolean isEp = ep.find();
                    if (path.contains("/series/") || (file && isEp)) {
                        String show = isEp && !ep.group(1).isEmpty() ? ep.group(1) : i.name;
                        Item s = shows.get(i.group + "|" + show);
                        if (s == null) {
                            s = new Item();
                            s.kind = Item.SERIES; s.name = show; s.id = i.group + "|" + show; s.group = i.group; s.logo = i.logo;
                            s.episodes = new ArrayList<>();
                            shows.put(s.id, s);
                            series.add(s);
                        }
                        i.kind = Item.EPISODE; i.show = show;
                        i.season = isEp ? num(ep.group(2), 1) : 1;
                        i.number = isEp ? num(ep.group(3), 0) : s.episodes.size() + 1;
                        s.episodes.add(i);
                    } else if (file || path.contains("/movie/")) { i.kind = Item.MOVIES; movies.add(i); }
                    else { i.kind = Item.LIVE; live.add(i); }
                }
            }
        } catch (Problem e) { throw e;
        } catch (IOException e) { throw new Problem("The playlist stopped downloading part way."); }
        if (live.isEmpty() && movies.isEmpty() && series.isEmpty()) throw new Problem("This playlist has no channels in it.");
        for (Item s : series) sort(s.episodes);
        return lists(live, movies, series);
    }
}
