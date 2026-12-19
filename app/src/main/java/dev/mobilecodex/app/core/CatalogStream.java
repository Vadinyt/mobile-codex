package dev.mobilecodex.app.core;

import com.fasterxml.jackson.core.*;
import java.io.*;
import java.util.Set;

/** Project the listing schema before building any JSON tree. Omitted strings
 * (including inline artwork) are skipped by the UTF-8 token reader. */
final class CatalogStream {
    private static final JsonFactory JSON = JsonFactory.builder()
        .disable(JsonFactory.Feature.INTERN_FIELD_NAMES)
        .disable(JsonFactory.Feature.CANONICALIZE_FIELD_NAMES)
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(64)
            .maxNameLength(1024).maxStringLength(65536).maxNumberLength(128).build()).build();
    private static final Set<String> SUMMARY = Set.of("id", "name", "installed", "enabled",
        "installPolicy", "authPolicy", "availability", "disabledReason", "version", "remotePluginId",
        "mustShowInstallationInterstitial", "localVersion", "installedAt", "installPolicySource");
    private static final class Output extends ByteArrayOutputStream {
        @Override public void write(byte[] bytes, int offset, int length) {
            if (length > RpcClient.FRAME_LIMIT - count) throw new IllegalArgumentException();
            super.write(bytes, offset, length);
        }
        @Override public void write(int value) {
            if (count >= RpcClient.FRAME_LIMIT) throw new IllegalArgumentException();
            super.write(value);
        }
    }
    static String read(InputStream input) throws IOException {
        Output output = new Output();
        try (JsonParser parser = JSON.createParser(input);
             JsonGenerator writer = JSON.createGenerator(output)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) throw new IOException();
            new CatalogStream().object(parser, writer, "rpc");
            if (parser.nextToken() != null) throw new IOException();
        } catch (IllegalArgumentException invalid) { throw new IOException(); }
        return output.toString("UTF-8");
    }
    private int objects;
    private void object(JsonParser p, JsonGenerator w, String level) throws IOException {
        if (++objects > 30000) throw new IOException();
        w.writeStartObject();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        while (p.nextToken() != JsonToken.END_OBJECT) {
            if (p.currentToken() != JsonToken.FIELD_NAME) throw new IOException();
            String key = p.currentName();
            JsonToken token = p.nextToken();
            if (token == null) throw new IOException();
            String kind = switch (level) {
                case "rpc" -> switch (key) {
                    case "result", "error" -> key;
                    case "id", "method" -> "scalar";
                    default -> "";
                };
                case "result" -> switch (key) {
                    case "marketplaces", "marketplaceLoadErrors" -> key;
                    case "data" -> token == JsonToken.START_ARRAY ? "searchData" : "";
                    case "nextCursor" -> token.isScalarValue() ? "scalar" : "";
                    default -> "";
                };
                case "marketplaces" -> switch (key) {
                    case "plugins", "interface" -> key;
                    case "name", "path" -> "scalar";
                    default -> "";
                };
                case "searchData" -> switch (key) {
                    case "plugin" -> token == JsonToken.START_OBJECT ? "plugin" : "";
                    case "marketplaceName", "marketplacePath" -> token.isScalarValue() ? "scalar" : "";
                    default -> "";
                };
                case "plugins", "plugin" -> key.equals("interface") ? key : SUMMARY.contains(key) ? "scalar" : "";
                case "interface" -> key.equals("displayName") || key.equals("shortDescription") ? "scalar" : "";
                case "error", "marketplaceLoadErrors" -> key.equals("message") || key.equals("code") ? "scalar" : "";
                default -> "";
            };
            if (kind.isEmpty()) { p.skipChildren(); continue; }
            if (!seen.add(key)) throw new IOException();
            w.writeFieldName(key);
            if (token == JsonToken.VALUE_NULL) w.writeNull();
            else if (kind.equals("scalar") && token.isScalarValue()) w.copyCurrentEvent(p);
            else if (kind.equals("plugins") || kind.equals("marketplaces") || kind.equals("marketplaceLoadErrors") || kind.equals("searchData")) {
                if (token != JsonToken.START_ARRAY) throw new IOException();
                w.writeStartArray();
                while (p.nextToken() != JsonToken.END_ARRAY) {
                    if (p.currentToken() == null) throw new IOException();
                    if (p.currentToken() != JsonToken.START_OBJECT) {
                        if (kind.equals("searchData")) { p.skipChildren(); continue; }
                        throw new IOException();
                    }
                    object(p, w, kind);
                }
                w.writeEndArray();
            } else if (token == JsonToken.START_OBJECT && !kind.equals("scalar")) object(p, w, kind);
            else throw new IOException();
        }
        w.writeEndObject();
    }
}
