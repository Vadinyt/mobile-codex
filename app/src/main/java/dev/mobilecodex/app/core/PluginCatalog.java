package dev.mobilecodex.app.core;

import org.json.JSONArray;
import org.json.JSONObject;

/** Compact catalogue for the tools UI; full metadata remains available via plugin/read. */
public final class PluginCatalog {
    private PluginCatalog() {}
    public static JSONObject compact(JSONObject result) throws org.json.JSONException {
        JSONArray markets = result.optJSONArray("marketplaces");
        JSONArray search = result.optJSONArray("data");
        if (search != null) for (int i = 0; i < search.length(); i++) {
            JSONObject row = search.optJSONObject(i);
            JSONObject plugin = row == null ? null : row.optJSONObject("plugin");
            if (plugin != null) trimInterface(plugin);
        }
        if (markets == null) return result;
        for (int i = 0; i < markets.length(); i++) {
            JSONObject market = markets.optJSONObject(i);
            if (market == null) continue;
            trimInterface(market);
            JSONArray plugins = market.optJSONArray("plugins");
            if (plugins != null) for (int j = 0; j < plugins.length(); j++) {
                JSONObject plugin = plugins.optJSONObject(j);
                if (plugin != null) trimInterface(plugin);
            }
        }
        return result;
    }
    private static void trimInterface(JSONObject entry) throws org.json.JSONException {
        JSONObject source = entry.optJSONObject("interface");
        if (source == null) return;
        JSONObject display = new JSONObject();
        for (String key : new String[]{"displayName", "shortDescription"})
            if (source.has(key)) display.put(key, source.get(key));
        entry.put("interface", display);
    }
}
