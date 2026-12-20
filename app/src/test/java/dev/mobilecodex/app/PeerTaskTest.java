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
            task.completed(target,"completed","result");
            assertTrue(task.advanceBatch().isEmpty());
            task.completed(source,"completed","result");
            assertEquals(List.of(target),task.advanceBatch());
            assertTrue(task.prompt(target).contains("Inspect build.gradle"));
            assertTrue(task.advanceBatch().isEmpty());
            task.completed(target,"completed","result");
            assertEquals(List.of(source),task.advanceBatch());
            task.completed(source,"completed","result");
            assertTrue(task.advanceBatch().isEmpty());
            assertThrows(IOException.class, () -> task.validate(source,args,roster));
        }
    }

    @Test public void rejectsUnknownTargetsSelfAndUnapprovedRequests() throws Exception {
        PeerTask task = new PeerTask();
        for (String target : List.of("codex","gemini","external"))
            assertThrows(IOException.class, () -> task.validate("codex",obj("target",target,"task","read"),roster));
        task.validate("codex",obj("target","claude","task","read"),roster);
        task.completed("codex","completed","result");
        assertTrue(task.advanceBatch().isEmpty());
    }

    @Test public void parallelBatchWaitsForBothReviewersEvenWhenOneFails() throws Exception {
        PeerTask task=new PeerTask();
        var request=task.validate("codex",obj("tasks",array(obj("target","claude","task","Review UI"),obj("target","gemini","task","Review tests"))),List.of("codex","claude","gemini"));
        task.accept(request);
        task.completed("codex","completed","");
        assertEquals(List.of("claude","gemini"),task.advanceBatch());
        assertTrue(task.prompt("claude").contains("Review UI"));
        assertFalse(task.prompt("claude").contains("Review tests"));
        task.completed("gemini","failed","Unavailable");
        assertTrue(task.advanceBatch().isEmpty());
        task.completed("claude","completed","Findings");
        assertEquals(List.of("codex"),task.advanceBatch());
        assertTrue(task.prompt("codex").contains("gemini=failed"));
        task.completed("codex","completed","Summary");
        assertEquals("done",task.status().optString("phase"));
        assertTrue(task.advanceBatch().isEmpty());
    }

    @Test public void duplicateTargetsDeclinedAndCancelledNeverDispatch() throws Exception {
        PeerTask task=new PeerTask();
        var row=obj("target","claude","task","Read");
        assertThrows(IOException.class,()->task.validate("codex",obj("tasks",array(row,row)),roster));
        var request=task.validate("codex",row,roster);
        task.declined();
        assertThrows(IllegalStateException.class,()->task.accept(request));
        assertTrue(task.advanceBatch().isEmpty());
        PeerTask cancelled=new PeerTask();
        cancelled.accept(cancelled.validate("codex",row,roster));
        cancelled.completed("codex","completed","");
        assertEquals(List.of("claude"),cancelled.advanceBatch());
        cancelled.finish("cancelled");
        cancelled.completed("claude","completed","late");
        assertEquals("cancelled",cancelled.status().optString("phase"));
        assertTrue(cancelled.advanceBatch().isEmpty());
    }
}
