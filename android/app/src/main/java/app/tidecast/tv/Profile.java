package app.tidecast.tv;

import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

final class Profile {
    String id = UUID.randomUUID().toString(), name = "", type = "xtream", server = "", user = "", pass = "", url = "";

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("type", type).put("server", server).put("user", user).put("pass", pass).put("url", url);
    }
    static Profile from(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optString("id"); p.name = o.optString("name"); p.type = o.optString("type");
        p.server = o.optString("server"); p.user = o.optString("user"); p.pass = o.optString("pass"); p.url = o.optString("url");
        return p;
    }
}
