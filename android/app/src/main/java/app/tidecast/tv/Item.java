package app.tidecast.tv;

import java.util.List;

/** One channel, movie, series or episode. */
final class Item {
    static final String LIVE = "live", MOVIES = "movies", SERIES = "series", EPISODE = "episode";
    String kind, id = "", name = "", logo = "", group = "", ext = "mp4", url, show = "";
    int season = 1, number;
    List<Item> episodes;

    String key() { return kind + ":" + (url != null ? url : id); }
    boolean live() { return LIVE.equals(kind); }
}
