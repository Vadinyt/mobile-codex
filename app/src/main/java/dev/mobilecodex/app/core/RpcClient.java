package dev.mobilecodex.app.core;

import static dev.mobilecodex.app.core.Texts.t;
import dev.mobilecodex.app.core.DiagnosticFailure.RpcTransportClosed;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Bidirectional JSONL JSON-RPC, including server-initiated approval/tool calls. */
public final class RpcClient implements AutoCloseable {
    public interface Listener {
        void notification(String method, JSONObject params);
        void request(Object id, String method, JSONObject params);
        void disconnected(Throwable error);
        default void catalogRead(String method, int bytes, long millis) {}
    }
    // Only a requested marketplace catalogue may exceed the ordinary frame budget.
    static final int FRAME_LIMIT = 8 * 1024 * 1024;
    static final int MARKETPLACE_LIMIT = 256 * 1024 * 1024;
    private static boolean catalogMethod(String method) {
        return method.equals("plugin/list") || method.equals("plugin/search") || method.equals("plugin/installed");
    }
    private record Pending(String method, CompletableFuture<JSONObject> result) {}
    private record Frame(String text, int bytes, long started) {}
    private static final class FrameLimit extends IOException {
        FrameLimit(int limit) { super(limit == FRAME_LIMIT ? t("Codex 응답이 8 MiB 제한을 초과했습니다.") : "Codex marketplace response exceeded the 256 MiB wire limit."); }
    }
    private final InputStream input;
    private final byte[] readBuffer = new byte[8192];
    private int readOffset, readCount;
    private volatile int frameBytes;
    private volatile long lastFrameByteNanos;
    /** Numeric-only diagnostics; never include RPC payloads or credentials. */
    public String frameProgress() {
        long last = lastFrameByteNanos;
        return "partialFrameBytes=" + frameBytes + " lastByteAgeMs="
            + (last == 0 ? -1 : (System.nanoTime() - last) / 1_000_000);
    }
    private final Writer output;
    private final Listener listener;
    private final AtomicLong ids = new AtomicLong(1);
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Object transportLock = new Object();
    private volatile boolean closed;
    private final StartupDiagnostics diagnostics;
    private volatile IOException closeError = new RpcTransportClosed(t("Codex 연결이 종료되었습니다."), null);

    public RpcClient(InputStream input, OutputStream output, Listener listener) {
        this(input, output, listener, new StartupDiagnostics());
    }
    public RpcClient(InputStream input, OutputStream output, Listener listener, StartupDiagnostics diagnostics) {
        this.diagnostics = diagnostics;
        InputStream counted = new FilterInputStream(input) {
            @Override public int read() throws IOException { int value = in.read(); if (value >= 0) diagnostics.bytes(1); return value; }
            @Override public int read(byte[] bytes, int offset, int length) throws IOException { int count = in.read(bytes, offset, length); diagnostics.bytes(count); return count; }
        };
        this.input = counted;
        this.output = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        this.listener = listener;
    }
    public void start() {
        Thread reader = new Thread(this::readLoop, "codex-json-rpc");
        reader.setDaemon(true);
        reader.start();
    }
    public CompletableFuture<JSONObject> request(String method, JSONObject params) {
        return request(method, params, 60);
    }
    public CompletableFuture<JSONObject> request(String method, JSONObject params, long timeoutSeconds) {
        long id = ids.getAndIncrement();
        CompletableFuture<JSONObject> result = new CompletableFuture<>();
        String key = String.valueOf(id);
        synchronized (transportLock) {
            if (closed) { result.completeExceptionally(closedException()); return result; }
            pending.put(key, new Pending(method, result));
        }
        ScheduledFuture<?> timeout;
        try {
            timeout = timer.schedule(() -> {
                Pending value = pending.remove(key);
                if (value != null) value.result().completeExceptionally(new TimeoutException(method + t(" 응답 시간 초과")));
            }, timeoutSeconds, TimeUnit.SECONDS);
        } catch (RejectedExecutionException closedTimer) {
            pending.remove(key); result.completeExceptionally(closedException()); return result;
        }
        result.whenComplete((v, e) -> timeout.cancel(false));
        try { send(Json.obj("id", id, "method", method, "params", params)); }
        catch (IOException e) {
            pending.remove(key);
            result.completeExceptionally(e);
        }
        return result;
    }
    public void notify(String method, JSONObject params) throws IOException {
        send(Json.obj("method", method, "params", params));
    }
    public void respond(Object id, JSONObject result) throws IOException {
        send(Json.obj("id", id, "result", result));
    }
    public void reject(Object id, String message) throws IOException {
        send(Json.obj("id", id, "error", Json.obj("code", -32601, "message", message)));
    }
    private void send(JSONObject value) throws IOException {
        IOException failure = null;
        synchronized (transportLock) {
            if (closed) throw closedException();
            try { output.write(value.toString()); output.write('\n'); output.flush(); diagnostics.written(); }
            catch (IOException e) { failure = new RpcTransportClosed(t("Codex 통신이 끊겼습니다."), e); }
        }
        if (failure != null) { disconnect(failure); throw failure; }
    }
    private void readLoop() {
        Throwable cause = new EOFException(t("Codex 실행이 종료되었습니다."));
        try {
            while (!closed) {
                Frame frame = limitedLine();
                if (frame == null) break;
                String line = frame.text();
                diagnostics.line();
                if (!line.isBlank()) {
                    JSONObject message;
                    // Ignore unframed output, but do not hide failures in protocol handling.
                    try { message = Json.parse(line); }
                    catch (RuntimeException invalidJson) {
                        if (frame.bytes() > FRAME_LIMIT) throw new FrameLimit(FRAME_LIMIT);
                        diagnostics.invalid(); continue;
                    }
                    if (frame.bytes() > FRAME_LIMIT) {
                        // Never accept an oversized unsolicited request or notification.
                        if (!message.optString("method", "").isEmpty()) throw new FrameLimit(FRAME_LIMIT);
                        String key = String.valueOf(message.opt("id"));
                        Pending target = pending.get(key);
                        if (target == null) { diagnostics.unmatched(); continue; }
                        if (!catalogMethod(target.method())) {
                            if (pending.remove(key, target)) target.result().completeExceptionally(new FrameLimit(FRAME_LIMIT));
                            continue;
                        }
                    }
                    Pending request = pending.get(String.valueOf(message.opt("id")));
                    if (request != null && catalogMethod(request.method()) && !message.has("method")) {
                        long millis = (System.nanoTime() - frame.started()) / 1_000_000;
                        diagnostics.catalog(frame.bytes(), millis);
                        listener.catalogRead(request.method(), frame.bytes(), millis);
                    }
                    accept(message);
                }
            }
        } catch (Exception e) { cause = e; }
        disconnect(safeDisconnectCause(cause));
    }
    /** A view ending at one LF. Never expose the next frame to parser read-ahead. */
    private final class LineInput extends InputStream {
        private int size;
        private boolean ended;
        private final byte[] one = new byte[1];
        @Override public int read() throws IOException {
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }
        @Override public int read(byte[] dst, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (ended || readCount < 0) return -1;
            while (readOffset == readCount) {
                readCount = input.read(readBuffer);
                readOffset = 0;
                if (readCount < 0) return -1;
            }
            int begin = readOffset, stop = Math.min(readCount, begin + Math.min(len, readBuffer.length));
            while (readOffset < stop && readBuffer[readOffset] != '\n') readOffset++;
            int count = readOffset - begin;
            if (readOffset < readCount && readBuffer[readOffset] == '\n') {
                readOffset++;
                ended = true;
            }
            if (count == 0) return -1;
            if (size > MARKETPLACE_LIMIT - count) throw new FrameLimit(MARKETPLACE_LIMIT);
            size += count;
            frameBytes = size;
            lastFrameByteNanos = System.nanoTime();
            System.arraycopy(readBuffer, begin, dst, off, count);
            return count;
        }
    }
    private static final class Prefix extends ByteArrayOutputStream {
        Prefix() { super(8192); }
        InputStream replay() { return new ByteArrayInputStream(buf, 0, count); }
    }
    private final byte[] chunk = new byte[8192];
    private Frame limitedLine() throws IOException {
        frameBytes = 0;
        lastFrameByteNanos = 0;
        LineInput line = new LineInput();
        Prefix prefix = new Prefix();
        long started = 0;
        boolean catalog = false;
        int n;
        while ((n = line.read(chunk)) != -1) {
            if (prefix.size() == 0) {
                started = System.nanoTime();
                catalog = pending.values().stream().anyMatch(p -> catalogMethod(p.method()));
            }
            if (line.size > FRAME_LIMIT) {
                if (!catalog) throw new FrameLimit(FRAME_LIMIT);
                // The first 8 MiB may belong to any RPC. Replay them once and
                // stream the remainder directly, even when id follows result.
                InputStream stream = new SequenceInputStream(prefix.replay(),
                    new SequenceInputStream(new ByteArrayInputStream(chunk, 0, n), line));
                try {
                    String projected = CatalogStream.read(stream);
                    return new Frame(projected, line.size, started);
                } catch (FrameLimit limit) { throw limit; }
                catch (IOException invalid) {
                    // Drain up to the wire bound, without logging parser excerpts.
                    while (line.read(chunk) != -1) { }
                    throw new CatalogFailure();
                }
            }
            prefix.write(chunk, 0, n);
        }
        return line.size == 0 && !line.ended ? null : new Frame(prefix.toString("UTF-8"), line.size, started);
    }
    private static final class CatalogFailure extends IOException {
        CatalogFailure() { super("Invalid or oversized marketplace metadata. Refresh Plugins to retry."); }
    }
    public void accept(JSONObject msg) {
        String method = msg.optString("method", "");
        JSONObject params = msg.optJSONObject("params");
        if (params == null) params = new JSONObject();
        Object id = msg.opt("id");
        if (!method.isEmpty()) {
            if (id != null && id != JSONObject.NULL) listener.request(id, method, params);
            else listener.notification(method, params);
            return;
        }
        Pending entry = pending.remove(String.valueOf(id));
        CompletableFuture<JSONObject> target = entry == null ? null : entry.result();
        if (target == null) { diagnostics.unmatched(); return; }
        JSONObject error = msg.optJSONObject("error");
        if (error != null) target.completeExceptionally(new DiagnosticFailure.RpcFailure(error.optString("message", t("Codex 요청 실패")), error));
        else {
            JSONObject result = msg.optJSONObject("result");
            target.complete(result == null ? new JSONObject() : result);
        }
    }
    public boolean isClosed() { return closed; }
    private IOException closedException() {
        IOException error = closeError;
        return error instanceof RpcTransportClosed
            ? new RpcTransportClosed(error.getMessage(), error.getCause())
            : new IOException(error.getMessage(), error.getCause());
    }
    private static IOException safeDisconnectCause(Throwable error) {
        if (error instanceof EOFException) return new RpcTransportClosed(t("Codex 실행이 종료되어 연결이 끊겼습니다."), null);
        if (error instanceof CatalogFailure failure) return failure;
        if (error instanceof FrameLimit limit) return limit;
        return new RpcTransportClosed(t("Codex 통신이 끊겼습니다."), null);
    }
    private void disconnect(IOException error) {
        if (!closeInternal(error)) return;
        listener.disconnected(error);
    }
    private boolean closeInternal(IOException error) {
        synchronized (transportLock) {
            if (closed) return false;
            closed = true; closeError = error;
        }
        timer.shutdownNow();
        pending.values().forEach(f -> f.result().completeExceptionally(closedException()));
        pending.clear();
        // Closing a BufferedReader from another thread can wait on a blocked read.
        // The owner destroys its Process, which closes the underlying pipe.
        try { output.close(); } catch (IOException ignored) {}
        return true;
    }
    @Override public void close() {
        closeInternal(new RpcTransportClosed(t("Codex 연결이 종료되었습니다."), null));
    }
}
