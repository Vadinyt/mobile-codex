package dev.mobilecodex.app;

import org.junit.Test;
import java.io.IOException;
import java.util.List;
import static dev.mobilecodex.app.core.Json.*;
import static org.junit.Assert.*;

public class PeerTaskTest {
    private final List<String> roster = List.of("codex","claude");

    @Test public void dispatchesOnceThenReturnsOnlyAfterTheReviewerFinishes() throws Exception {
        for (String source : roster) {
            String target = source.equals("codex") ? "claude" : "codex";
            PeerTask task = new PeerTask();
            var args = obj("target",target,"task","Inspect build.gradle");
            var request = task.validate(source,args,roster);
            task.accept(request);
            task.completed(target);
            assertNull(task.advance());
            task.completed(source);
            assertEquals(target,task.advance());
            assertTrue(task.prompt(target).contains("Inspect build.gradle"));
            assertNull(task.advance());
            task.completed(target);
            assertEquals(source,task.advance());
            task.completed(source);
            assertNull(task.advance());
            assertThrows(IOException.class, () -> task.validate(source,args,roster));
        }
    }

    @Test public void rejectsUnknownTargetsSelfAndUnapprovedRequests() throws Exception {
        PeerTask task = new PeerTask();
        for (String target : List.of("codex","gemini","external"))
            assertThrows(IOException.class, () -> task.validate("codex",obj("target",target,"task","read"),roster));
        task.validate("codex",obj("target","claude","task","read"),roster);
        task.completed("codex");
        assertNull(task.advance());
    }
}
