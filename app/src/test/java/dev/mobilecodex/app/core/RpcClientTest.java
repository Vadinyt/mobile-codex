package dev.mobilecodex.app.core;
import org.junit.Test;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;
public class RpcClientTest {
    private static RpcClient.Listener listener(AtomicReference<String> received) {
        return new RpcClient.Listener() {
            public void notification(String method, JSONObject params) { received.set(method); }
            public void request(Object id, String method, JSONObject params) { received.set(id + ":" + method); }
            public void disconnected(Throwable e) { received.set("closed"); }
        };
    }
    @Test public void routesOutOfOrderResponsesAndPreservesServerIds() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); AtomicReference<String> event = new AtomicReference<>();
        try (RpcClient rpc = new RpcClient(new ByteArrayInputStream(new byte[0]), out, listener(event))) {
            CompletableFuture<JSONObject> a = rpc.request("one", obj()), b = rpc.request("two", obj());
            rpc.accept(obj("id", 2, "result", obj("value", "second")));
            assertEquals("second", b.get().getString("value")); assertFalse(a.isDone());
            rpc.accept(obj("id", "approval-7", "method", "item/commandExecution/requestApproval", "params", obj()));
            assertEquals("approval-7:item/commandExecution/requestApproval", event.get());
            rpc.respond("approval-7", obj("decision", "accept"));
            String[] lines = out.toString(StandardCharsets.UTF_8).strip().split("\n");
            assertEquals("approval-7", parse(lines[2]).getString("id"));
            rpc.accept(obj("id", 1, "error", obj("code", -1, "message", "denied")));
            assertThrows(ExecutionException.class, () -> a.get());
        }
    }
    @Test public void closingFailsOutstandingRequests() {
        RpcClient rpc = new RpcClient(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), listener(new AtomicReference<>()));
        CompletableFuture<JSONObject> pending = rpc.request("turn/start", obj()); rpc.close();
        assertTrue(pending.isCompletedExceptionally()); assertTrue(rpc.request("account/read", obj()).isCompletedExceptionally());
    }
    @Test public void readsJsonLinesFromProcessStream() throws Exception {
        CountDownLatch got = new CountDownLatch(1);
        try (RpcClient rpc = new RpcClient(new ByteArrayInputStream("{\"method\":\"tick\",\"params\":{}}\n".getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream(), new RpcClient.Listener() {
            public void notification(String m, JSONObject p) { if (m.equals("tick")) got.countDown(); }
            public void request(Object id, String m, JSONObject p) {}
            public void disconnected(Throwable e) {}
        })) { rpc.start(); assertTrue(got.await(2, TimeUnit.SECONDS)); }
    }
    @Test public void eofPreservesASafeCauseForOutstandingRequests() throws Exception {
        AtomicReference<Throwable> closed = new AtomicReference<>(); CountDownLatch done = new CountDownLatch(1);
        RpcClient rpc = new RpcClient(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), new RpcClient.Listener() {
            public void notification(String m, JSONObject p) {}
            public void request(Object id, String m, JSONObject p) {}
            public void disconnected(Throwable error) { closed.set(error); done.countDown(); }
        });
        CompletableFuture<JSONObject> request = rpc.request("plugin/list", obj()); rpc.start();
        assertTrue(done.await(2, TimeUnit.SECONDS));
        assertTrue(closed.get().getMessage().contains("실행이 종료"));
        ExecutionException failure = assertThrows(ExecutionException.class, request::get);
        JSONObject diagnostic = DiagnosticFailure.snapshot(failure, new Object());
        assertEquals("transport_closed", diagnostic.getString("errorCode"));
        assertEquals("unknown", diagnostic.getString("stage"));
        assertFalse(diagnostic.has("processAlive"));
    }
    @Test public void failedFlushIsAClosedTransportWithoutLeakingTheStreamError() throws Exception {
        OutputStream output = new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("private /stream"); }
        };
        try (RpcClient rpc = new RpcClient(InputStream.nullInputStream(), output, listener(new AtomicReference<>()))) {
            var request = rpc.request("plugin/list", obj());
            ExecutionException failure = assertThrows(ExecutionException.class, request::get);
            JSONObject diagnostic = DiagnosticFailure.snapshot(failure, new Object());
            assertEquals("transport_closed", diagnostic.getString("errorCode"));
            assertFalse(diagnostic.toString().contains("private"));
            assertTrue(rpc.isClosed());
        }
    }
    @Test public void malformedLineDoesNotDiscardTheNextFramedReply() throws Exception {
        CountDownLatch got = new CountDownLatch(1);
        try (RpcClient rpc = new RpcClient(new ByteArrayInputStream("not json\n{\"method\":\"tick\",\"params\":{}}\n".getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream(), new RpcClient.Listener() {
            public void notification(String m, JSONObject p) { if (m.equals("tick")) got.countDown(); }
            public void request(Object id, String m, JSONObject p) {}
            public void disconnected(Throwable error) {}
        })) { rpc.start(); assertTrue(got.await(2, TimeUnit.SECONDS)); }
    }
    @Test public void oversizedLineReportsTheLimitInsteadOfAGenericDisconnect() throws Exception {
        byte[] input = new byte[8 * 1024 * 1024 + 1]; java.util.Arrays.fill(input, (byte) 'x');
        AtomicReference<Throwable> closed = new AtomicReference<>(); CountDownLatch done = new CountDownLatch(1);
        try (RpcClient rpc = new RpcClient(new ByteArrayInputStream(input), new ByteArrayOutputStream(), new RpcClient.Listener() {
            public void notification(String m, JSONObject p) {}
            public void request(Object id, String m, JSONObject p) {}
            public void disconnected(Throwable error) { closed.set(error); done.countDown(); }
        })) { rpc.start(); assertTrue(done.await(3, TimeUnit.SECONDS)); assertTrue(closed.get().getMessage().contains("8 MiB")); }
    }
    @Test public void closeRaceFailsEveryQueuedRequest() throws Exception {
        RpcClient rpc = new RpcClient(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), listener(new AtomicReference<>()));
        ExecutorService workers = Executors.newFixedThreadPool(4); java.util.ArrayList<Future<CompletableFuture<JSONObject>>> started = new java.util.ArrayList<>();
        for (int i = 0; i < 32; i++) started.add(workers.submit(() -> rpc.request("skills/list", obj())));
        rpc.close();
        for (Future<CompletableFuture<JSONObject>> value : started) assertTrue(value.get().isCompletedExceptionally());
        workers.shutdownNow();
    }
    @Test public void marketplaceResponseAboveEightMiBDoesNotBreakOtherReplies() throws Exception {
        String before = "{\"result\":{\"marketplaces\":[{\"name\":\"remote\",\"plugins\":[{\"id\":\"p@remote\",\"interface\":{\"icon\":\"";
        String after = "\",\"displayName\":\"Café 🐱\"},\"enabled\":true,\"name\":\"p\",\"availability\":\"AVAILABLE\"}]}]},\"id\":1}\n"
            + obj("id", 2, "result", obj("value", "next")).toString() + "\n";
        StartupDiagnostics metrics = new StartupDiagnostics();
        InputStream frames = new SequenceInputStream(java.util.Collections.enumeration(java.util.List.of(
            new ByteArrayInputStream(before.getBytes(StandardCharsets.UTF_8)), repeated(40 * 1024 * 1024),
            new ByteArrayInputStream(after.getBytes(StandardCharsets.UTF_8)))));
        try (RpcClient rpc = new RpcClient(frames, new ByteArrayOutputStream(), listener(new AtomicReference<>()), metrics)) {
            var market = rpc.request("plugin/list", obj());
            var other = rpc.request("skills/list", obj());
            rpc.start();
            JSONObject row = market.get(15, TimeUnit.SECONDS).getJSONArray("marketplaces").getJSONObject(0)
                .getJSONArray("plugins").getJSONObject(0);
            assertEquals("Café 🐱", row.getJSONObject("interface").getString("displayName"));
            assertFalse(row.getJSONObject("interface").has("icon"));
            assertEquals("p@remote", row.getString("id"));
            assertTrue(row.getBoolean("enabled"));
            assertEquals("AVAILABLE", row.getString("availability"));
            assertTrue(metrics.snapshot("", "", true, 0, "").getLong("catalogBytes") > 40 * 1024 * 1024);
            assertEquals("next", other.get(10, TimeUnit.SECONDS).getString("value"));
        }
    }
    private static InputStream repeated(int bytes) {
        return new InputStream() {
            int remaining = bytes;
            @Override public int read() { return remaining-- > 0 ? 'x' : -1; }
            @Override public int read(byte[] dst, int offset, int length) {
                if (remaining <= 0) return -1;
                int n = Math.min(remaining, length);
                java.util.Arrays.fill(dst, offset, offset+n, (byte)'x');
                remaining -= n;
                return n;
            }
        };
    }
    @Test public void oversizedUnrelatedReplyFailsOnlyThatRequestWhileMarketplacePending() throws Exception {
        String large = "é".repeat(RpcClient.FRAME_LIMIT / 2 + 1);
        String frames = obj("id", 2, "result", obj("data", large)).toString() + "\n"
            + obj("id", 1, "result", obj("ok", true)).toString(); // valid final frame without newline
        try (RpcClient rpc = new RpcClient(new ByteArrayInputStream(frames.getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream(), listener(new AtomicReference<>()))) {
            var market = rpc.request("plugin/list", obj());
            var other = rpc.request("skills/list", obj());
            rpc.start();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> other.get(10, TimeUnit.SECONDS));
            assertTrue(failure.getCause().getMessage().contains("8 MiB"));
            assertTrue(market.get(10, TimeUnit.SECONDS).getBoolean("ok"));
        }
    }
    @Test public void marketplaceStillHasAnAbsoluteLimit() throws Exception {
        InputStream frame = repeated(RpcClient.MARKETPLACE_LIMIT + 1);
        try (RpcClient rpc = new RpcClient(frame, new ByteArrayOutputStream(), listener(new AtomicReference<>()))) {
            var market = rpc.request("plugin/list", obj());
            rpc.start();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> market.get(10, TimeUnit.SECONDS));
            assertTrue(failure.getCause().getMessage().contains("256 MiB"));
        }
    }
    @Test public void catalogueProjectionPreservesPluginIdentityAndPolicy() throws Exception {
        JSONObject plugin = obj("id", "example@market", "name", "example", "remotePluginId", "remote_example_123", "installed", true, "enabled", false,
            "availability", "DISABLED_BY_ADMIN", "interface", obj("displayName", "Example", "shortDescription", "Desc", "icon", "large"));
        JSONObject catalog = obj("marketplaces", array(obj("name", "market", "path", "/market", "plugins", array(plugin))));
        JSONObject compact = PluginCatalog.compact(catalog);
        JSONObject row = compact.getJSONArray("marketplaces").getJSONObject(0).getJSONArray("plugins").getJSONObject(0);
        assertEquals("example@market", row.getString("id"));
        assertEquals("remote_example_123", row.getString("remotePluginId"));
        assertEquals("DISABLED_BY_ADMIN", row.getString("availability"));
        assertEquals("Example", row.getJSONObject("interface").getString("displayName"));
        assertFalse(row.getJSONObject("interface").has("icon"));
    }
    @Test public void oversizedSearchPagePreservesCursorAndIdentity() throws Exception {
        String before = "{\"result\":{\"data\":[{\"marketplaceName\":\"remote\",\"marketplacePath\":null,\"plugin\":{\"id\":\"p@remote\",\"name\":\"p\",\"remotePluginId\":\"remote_p_456\",\"installed\":true,\"interface\":{\"logo\":\"";
        String after = "\",\"displayName\":\"Plugin\"},\"availability\":\"AVAILABLE\"}}],\"nextCursor\":\"token\"},\"id\":1}\n"
            + obj("id", 2, "result", obj("value", "next")).toString() + "\n";
        InputStream frames = new SequenceInputStream(java.util.Collections.enumeration(java.util.List.of(
            new ByteArrayInputStream(before.getBytes(StandardCharsets.UTF_8)), repeated(12 * 1024 * 1024),
            new ByteArrayInputStream(after.getBytes(StandardCharsets.UTF_8)))));
        try (RpcClient rpc = new RpcClient(frames, new ByteArrayOutputStream(), listener(new AtomicReference<>()))) {
            var searching = rpc.request("plugin/search", obj());
            var other = rpc.request("skills/list", obj());
            rpc.start();
            JSONObject page = searching.get(15, TimeUnit.SECONDS);
            assertEquals("token", page.getString("nextCursor"));
            JSONObject entry = page.getJSONArray("data").getJSONObject(0);
            assertEquals("remote", entry.getString("marketplaceName"));
            assertTrue(entry.isNull("marketplacePath"));
            JSONObject plugin = entry.getJSONObject("plugin");
            assertEquals("p@remote", plugin.getString("id"));
            assertEquals("remote_p_456", plugin.getString("remotePluginId"));
            assertTrue(plugin.getBoolean("installed"));
            assertEquals("AVAILABLE", plugin.getString("availability"));
            assertEquals("Plugin", plugin.getJSONObject("interface").getString("displayName"));
            assertFalse(plugin.getJSONObject("interface").has("logo"));
            assertEquals("next", other.get(10, TimeUnit.SECONDS).getString("value"));
        }
    }

}
