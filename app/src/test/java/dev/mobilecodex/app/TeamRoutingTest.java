package dev.mobilecodex.app;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;
import org.junit.Test;
import org.json.*;
import java.util.*;

public class TeamRoutingTest {
    JSONObject chat(String mode) throws Exception {
        return obj("teamMode",mode,"workspaceKey","project","agents",array(
            AgentGroup.newAgent("claude","m","","write"),
            AgentGroup.newAgent("gemini","m","","chat")));
    }
    @Test public void manualAndExplicitCallsKeepExistingSemantics() throws Exception {
        assertEquals(List.of("codex","claude","gemini"),TeamRouting.plan(chat("manual"),"hello",false,false,true).targets());
        for(String mode:List.of("smart","parallel","review")) {
            var p=TeamRouting.plan(chat(mode),"@claude inspect",false,false,true);
            assertEquals(List.of("claude"),p.targets());
            assertFalse(p.review());assertFalse(p.readOnlyClaude());
        }
    }
    @Test public void smartRoutingIsConservativeAndDoesNotLoseStructuredInputs() throws Exception {
        JSONObject c=chat("smart");
        assertEquals(List.of("claude"),TeamRouting.plan(c,"Review: architecture",false,false,true).targets());
        assertTrue(TeamRouting.plan(c,"Review: architecture",false,false,true).readOnlyClaude());
        for(String request:List.of("Implement feature","Review: GitHub repo","Audit: build workflow","Review: fix this"))
            assertEquals(List.of("codex"),TeamRouting.plan(c,request,false,false,true).targets());
        assertEquals(List.of("codex"),TeamRouting.plan(c,"Review: architecture",false,true,true).targets());
        assertEquals(List.of("codex"),TeamRouting.plan(c,"Review: architecture",false,false,false).targets());
    }
    @Test public void automaticModesExcludeLegacyParticipantsAndRespectPermissions() throws Exception {
        var p=TeamRouting.plan(chat("parallel"),"Explain",false,false,true);
        assertEquals(List.of("codex","claude"),p.targets());assertTrue(p.readOnlyClaude());
        var r=TeamRouting.plan(chat("review"),"Implement",false,false,true);
        assertEquals(List.of("codex"),r.targets());assertTrue(r.review());
        assertFalse(TeamRouting.plan(chat("review"),"Host task",true,false,true).review());
        assertEquals("read",TeamRouting.reviewMode(obj("mode","write")));
        assertEquals("chat",TeamRouting.reviewMode(obj("mode","chat")));
        for(String name:List.of("mobile_list","mobile_read","mobile_search"))assertTrue(TeamRouting.reviewerTool(name));
        for(String name:List.of("mobile_exec","mobile_delegate","mobile_write","mobile_phone_screen","mobile_delete"))assertFalse(TeamRouting.reviewerTool(name));
    }
    @Test public void reviewRetriesOnlyConfirmedTerminatedEmptyTransportFailures(){
        assertTrue(TeamRouting.retryableReview(false,true,false,"","ECONNRESET"));
        assertFalse(TeamRouting.retryableReview(true,true,false,"","ECONNRESET"));
        assertFalse(TeamRouting.retryableReview(false,false,false,"","ECONNRESET"));
        assertFalse(TeamRouting.retryableReview(false,true,true,"","ECONNRESET"));
        assertFalse(TeamRouting.retryableReview(false,true,false,"partial","ECONNRESET"));
        assertFalse(TeamRouting.retryableReview(false,true,false,"","auth denied ECONNRESET"));
    }
    @Test public void restoresCheckpointWithoutReplayingAndKeepsLatestRequest() throws Exception {
        JSONObject c=chat("review").put("lastPeerTask",obj("source","codex","phase","review","tasks",array(obj("target","claude","status","running"))));
        assertTrue(TeamRouting.recover(c));
        assertEquals("interrupted",c.getJSONObject("lastPeerTask").optString("phase"));
        assertEquals("interrupted",c.getJSONObject("lastPeerTask").getJSONArray("tasks").getJSONObject(0).optString("status"));
        assertFalse(TeamRouting.recover(c));
        JSONArray messages=array(obj("id","1","role","user","text","LATEST REQUEST"),
            obj("id","2","role","assistant","text","X".repeat(200000)));
        String t=AgentGroup.transcript(messages,0,2,Set.of(),1000);
        assertTrue(t.contains("LATEST REQUEST"));assertTrue(t.contains("Content omitted"));assertTrue(t.length()<=1000);
    }
}
