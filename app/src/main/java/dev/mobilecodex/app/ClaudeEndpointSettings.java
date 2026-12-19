package dev.mobilecodex.app;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import static dev.mobilecodex.app.core.Json.*;

/** A user-selected HTTPS Anthropic gateway, stored only in the private Claude home. */
final class ClaudeEndpointSettings {
    private static final int LIMIT = 64 * 1024;
    private final File files;
    ClaudeEndpointSettings(Context context) { this(context.getFilesDir()); }
    ClaudeEndpointSettings(File files) { this.files = files; }
    private Path target() throws IOException {
        Path path = ProviderInstructions.target(files, "claude").resolveSibling("settings.json");
        if (Files.isSymbolicLink(path)) throw new IOException("Claude settings must not be a symbolic link.");
        return path;
    }
    private JSONObject readSettings(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return new JSONObject();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > LIMIT)
            throw new IOException("Invalid Claude settings file.");
        try (InputStream input = Files.newInputStream(path)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > LIMIT - output.size()) throw new IOException("Claude settings exceed 64 KiB.");
                output.write(buffer, 0, count);
            }
            byte[] raw = output.toByteArray();
            return parse(new String(raw, StandardCharsets.UTF_8));
        } catch (RuntimeException invalid) { throw new IOException("Invalid Claude settings JSON."); }
    }
    JSONObject status() throws IOException {
        JSONObject env = readSettings(target()).optJSONObject("env");
        String base = env == null ? "" : env.optString("ANTHROPIC_BASE_URL");
        // Never return the authorization token (or any other env value).
        boolean configured = env != null && !base.isBlank() && !env.optString("ANTHROPIC_AUTH_TOKEN").isBlank();
        String safeBase = "";
        if (!base.isBlank()) try { safeBase = validateBase(base); } catch (IOException ignored) {}
        return obj("baseUrl", safeBase, "configured", configured);
    }
    static String validateBase(String raw) throws IOException {
        try {
            if (raw == null || raw.length() > 2048 || raw.codePoints().anyMatch(c -> c <= 32 || c == 127)) throw new IllegalArgumentException();
            URI uri = URI.create(raw);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null ||
                uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535)
                throw new IllegalArgumentException();
            return raw;
        } catch (RuntimeException invalid) { throw new IOException("Enter a valid HTTPS gateway URL without credentials, query, or fragment."); }
    }
    JSONObject save(String base, String token, boolean clear) throws Exception {
        Path path = target();
        JSONObject settings = readSettings(path);
        JSONObject env = settings.optJSONObject("env");
        if (env == null) {
            if (settings.has("env")) throw new IOException("Invalid Claude env settings.");
            env = new JSONObject();
        }
        if (clear) {
            env.remove("ANTHROPIC_BASE_URL");
            env.remove("ANTHROPIC_AUTH_TOKEN");
            env.remove("ANTHROPIC_API_KEY");
        } else {
            base = validateBase(base);
            if (token == null || token.isEmpty() || token.length() > 4096 ||
                token.codePoints().anyMatch(c -> c <= 32 || c == 127)) throw new IOException("Enter a valid API token.");
            env.put("ANTHROPIC_BASE_URL", base);
            env.put("ANTHROPIC_AUTH_TOKEN", token);
            env.remove("ANTHROPIC_API_KEY");
        }
        settings.put("env", env);
        byte[] raw = settings.toString(2).getBytes(StandardCharsets.UTF_8);
        if (raw.length > LIMIT) throw new IOException("Claude settings exceed 64 KiB.");
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), ".gateway-", ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.write(temporary, raw);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
        return status();
    }
}
