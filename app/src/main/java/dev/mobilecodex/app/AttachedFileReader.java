package dev.mobilecodex.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import static dev.mobilecodex.app.core.Json.*;

/** Read-only, virtual attachment paths. No archive member is ever extracted to disk. */
final class AttachedFileReader {
    static final String PREFIX = "attachment://";
    private static final int TEXT_BYTES = 64 * 1024, LIST_LIMIT = 250;
    private static final long ARCHIVE_BYTES = 128L * 1024 * 1024;

    static boolean virtual(String path) { return path.startsWith(PREFIX); }

    static String id(String path) throws IOException {
        if (!virtual(path) || path.length() > 4096) throw new IOException("Invalid attachment path");
        String rest = path.substring(PREFIX.length());
        String id = rest.split("/", 2)[0];
        if (!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IOException("Invalid attachment ID");
        return id;
    }

    static boolean authorized(JSONArray files, String id) {
        if (files == null) return false;
        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.optJSONObject(i);
            if (file != null && id.equals(file.optString("id"))) return true;
        }
        return false;
    }

    private static boolean safeEntry(String name) {
        if (name.isEmpty() || name.length() > 3000 || name.startsWith("/") || name.contains("\\") || name.indexOf('\0') >= 0) return false;
        for (String part : name.split("/")) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return true;
    }

    static JSONObject access(File file, String path, boolean list) throws Exception {
        String base = PREFIX + id(path);
        String entry = path.length() == base.length() ? "" : path.substring(base.length() + 1);
        if (!entry.isEmpty() && !safeEntry(entry)) throw new IOException("Invalid archive entry");
        boolean zip = file.getName().toLowerCase(Locale.ROOT).endsWith(".zip");
        if (!zip) {
            if (list || !entry.isEmpty()) throw new IOException("This attachment is not a ZIP archive. Read its attachment path directly.");
            try (InputStream input = new FileInputStream(file)) { return read(input, path); }
        }
        if (file.length() > ARCHIVE_BYTES) throw new IOException("ZIP exceeds the 128 MiB inspection limit; use a project folder instead.");
        try (ZipFile archive = new ZipFile(file)) {
            if (archive.size() > 100000) throw new IOException("ZIP contains too many entries.");
            if (!list) {
                if (entry.isEmpty()) throw new IOException("List the ZIP first, then read one of its entry paths.");
                ZipEntry member = archive.getEntry(entry);
                if (member == null || member.isDirectory()) throw new IOException("Archive file not found");
                try (InputStream input = archive.getInputStream(member)) { return read(input, path); }
            }
            String prefix = entry.isEmpty() ? "" : entry + "/";
            LinkedHashMap<String, Boolean> children = new LinkedHashMap<>();
            boolean truncated = false;
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry member = entries.nextElement();
                String name = member.getName();
                if (!safeEntry(name) || !name.startsWith(prefix) || name.length() <= prefix.length()) continue;
                String rest = name.substring(prefix.length());
                int slash = rest.indexOf('/');
                String child = slash < 0 ? rest : rest.substring(0, slash);
                if (child.isEmpty()) continue;
                if (!children.containsKey(child) && children.size() >= LIST_LIMIT) { truncated = true; break; }
                children.merge(child, slash >= 0 || member.isDirectory(), (a, b) -> a || b);
            }
            JSONArray result = new JSONArray();
            int chars = 0;
            for (Map.Entry<String, Boolean> child : children.entrySet()) {
                JSONObject row = obj("name", child.getKey(), "path", base + "/" + prefix + child.getKey(),
                    "type", child.getValue() ? "directory" : "file");
                chars += row.toString().length();
                if (chars > 120000) { truncated = true; break; }
                result.put(row);
            }
            return obj("path", path, "entries", result, "truncated", truncated);
        }
    }

    private static JSONObject read(InputStream input, String path) throws Exception {
        byte[] bytes = new byte[TEXT_BYTES + 1];
        int total = 0, count;
        while (total < bytes.length && (count = input.read(bytes, total, bytes.length - total)) != -1) total += count;
        boolean truncated = total > TEXT_BYTES;
        int length = Math.min(total, TEXT_BYTES);
        // Keep a UTF-8 preview valid when the byte limit splits a code point.
        if (truncated) while (length > 0 && (bytes[length] & 0xC0) == 0x80) length--;
        for (int i = 0; i < length; i++) if (bytes[i] == 0) throw new IOException("Binary attachment; text inspection is not supported.");
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, length)).toString();
        return obj("path", path, "text", text, "truncated", truncated);
    }
}
