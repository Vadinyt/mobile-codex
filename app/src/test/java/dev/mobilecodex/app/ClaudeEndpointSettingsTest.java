package dev.mobilecodex.app;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;

public class ClaudeEndpointSettingsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    @Test public void savesWithoutReturningTokenAndKeepsUnrelatedSettings() throws Exception {
        var root = folder.getRoot();
        Path settings = ProviderInstructions.target(root, "claude").resolveSibling("settings.json");
        Files.createDirectories(settings.getParent());
        Files.write(settings, "{\"env\":{\"OTHER\":\"keep\"},\"other\":123}".getBytes(StandardCharsets.UTF_8));
        var config = new ClaudeEndpointSettings(root);
        var status = config.save("https://gateway.example.com", "secret-test-token", false);
        assertTrue(status.getBoolean("configured"));
        assertFalse(status.toString().contains("secret-test-token"));
        var persisted = parse(new String(Files.readAllBytes(settings), StandardCharsets.UTF_8));
        assertEquals("secret-test-token", persisted.getJSONObject("env").getString("ANTHROPIC_AUTH_TOKEN"));
        assertEquals("keep", persisted.getJSONObject("env").getString("OTHER"));
        assertEquals(123, persisted.getInt("other"));
        assertFalse(config.save("", "", true).getBoolean("configured"));
        assertEquals("keep", parse(new String(Files.readAllBytes(settings), StandardCharsets.UTF_8)).getJSONObject("env").getString("OTHER"));
    }
    @Test public void rejectsUnsafeEndpoint() {
        for (String endpoint : new String[]{"http://example.com", "https://user:token@example.com", "https://example.com?q=token"})
            assertThrows(java.io.IOException.class, () -> ClaudeEndpointSettings.validateBase(endpoint));
    }
}
