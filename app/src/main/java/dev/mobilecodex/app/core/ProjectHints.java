package dev.mobilecodex.app.core;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Read-only project discovery through the selected document-store boundary. */
public final class ProjectHints {
    private ProjectHints() {}
    @FunctionalInterface public interface Listing { JSONObject list(String relativePath) throws Exception; }
    private record Candidate(String path, int depth) {}
    private static final Set<String> MARKERS = Set.of("settings.gradle", "settings.gradle.kts", "pom.xml", "Cargo.toml", "package.json", "pyproject.toml", "go.mod");
    private static final Set<String> SKIP = Set.of("node_modules", "build", "dist", "vendor", "target", "src", "app", "stubs");
    public static JSONArray discover(Listing listing) throws Exception {
        JSONArray matches = new JSONArray();
        ArrayDeque<Candidate> queue = new ArrayDeque<>();
        queue.add(new Candidate("", 0));
        int inspected = 0;
        while (!queue.isEmpty() && inspected++ < 16 && matches.length() < 5) {
            Candidate candidate = queue.removeFirst();
            JSONArray entries;
            try { entries = listing.list(candidate.path()).optJSONArray("entries"); }
            catch (Exception unavailable) { if (candidate.depth() == 0) throw unavailable; else continue; }
            if (entries == null) continue;
            boolean found = false;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry != null && !entry.optBoolean("directory") && MARKERS.contains(entry.optString("name"))) {
                    matches.put(candidate.path().isEmpty() ? "." : candidate.path());
                    found = true; break;
                }
            }
            if (found || candidate.depth() >= 2 || entries.length() > 80) continue;
            for (int i = 0; i < entries.length() && queue.size() < 16; i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry == null || !entry.optBoolean("directory")) continue;
                String name = entry.optString("name");
                if (name.isBlank() || name.startsWith(".") || name.contains("/") || name.contains("\\") || SKIP.contains(name)) continue;
                queue.addLast(new Candidate(candidate.path().isEmpty() ? name : candidate.path()+"/"+name, candidate.depth()+1));
            }
        }
        return matches;
    }
}
