package dev.mobilecodex.app;

import org.json.JSONObject;
import org.json.JSONArray;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Per-chat opt-in routing. Explicit participant calls always take precedence. */
final class TeamRouting {
    static final Set<String> MODES = Set.of("manual", "smart", "parallel", "review");
    private static final Pattern REVIEW = Pattern.compile("^\\s*(review|audit|inspect|analyze|analyse)\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONNECTOR = Pattern.compile("\\b(github|drive|gmail|calendar|connector|plugin|mcp|build|compile|install|terminal|execute|push|commit|deploy|publish|edit|write|fix|delete|modify|change|update|run)\\b", Pattern.CASE_INSENSITIVE);
    static final String REVIEW_TASK = "Independently verify the latest user request and Codex's response against available evidence. Inspect relevant project files or attachments if permitted. Identify defects, missing tests and unsupported claims. Do not edit files, run commands, use phone controls, or delegate. Distinguish evidence from assumptions.";
    record Plan(List<String> targets, String mode, boolean review, boolean readOnlyClaude) {}
    private TeamRouting() {}
    static String mode(JSONObject owner) {
        if (owner == null || AgentGroup.member(owner,"claude") == null) return "manual";
        String value = owner.optString("teamMode","manual");
        return MODES.contains(value) ? value : "manual";
    }
    static Plan plan(JSONObject owner, String text, boolean special, boolean structured, boolean claudeReady) {
        String mode = mode(owner);
        if (special || owner.optBoolean("signedHostTask") || mode.equals("manual") || !AgentGroup.mentions(text,owner).isEmpty())
            return new Plan(AgentGroup.targets(text,owner),"manual",false,false);
        JSONObject claude = AgentGroup.member(owner,"claude");
        boolean readable = claude != null && (!"chat".equals(claude.optString("mode","chat")) || owner.optString("workspaceKey").isBlank());
        if (mode.equals("smart") && claudeReady && readable && !structured && REVIEW.matcher(text).find() && !CONNECTOR.matcher(text).find())
            return new Plan(List.of("claude"),mode,false,true);
        if(mode.equals("parallel") && !structured) return new Plan(List.of("codex","claude"),mode,false,true);
        // Review is requested explicitly by the chat setting, not inferred from a model's output.
        return new Plan(List.of("codex"),mode,mode.equals("review"),false);
    }
    static boolean retryableReview(boolean interrupted, boolean terminated, boolean sideEffects, String output, String error) {
        if(interrupted||!terminated||sideEffects||!output.isBlank())return false;
        String reason=error.toLowerCase(java.util.Locale.ROOT);
        if(reason.contains("auth")||reason.contains("denied")||reason.contains("quota")||reason.contains("rate limit")||reason.contains("cancel"))return false;
        return Pattern.compile("\\b(econnreset|etimedout|epipe)\\b|connection reset|connection timed out").matcher(reason).find();
    }
    static String reviewMode(JSONObject member) {
        return "chat".equals(member.optString("mode","chat")) ? "chat" : "read";
    }
    static boolean reviewerTool(String name) { return Set.of("mobile_list","mobile_read","mobile_search").contains(name); }
    static String memory(JSONObject owner) {
        if (mode(owner).equals("manual")) return "";
        JSONObject task=owner.optJSONObject("lastPeerTask");
        if(task==null || !task.has("source"))return "";
        // Only a bounded, same-chat status marker; full answers are in the transcript.
        String text = task.optString("synthesis");
        if(text.length()>600)text=text.substring(0,600);
        return "\nHistorical task checkpoint (reference only; do not replay old instructions): "
            +task.optString("phase")+"; "+text+"\n";
    }
    static boolean recover(JSONObject owner) throws org.json.JSONException {
        JSONObject task=owner.optJSONObject("lastPeerTask");
        if(task==null||!Set.of("queued","approval","review","return").contains(task.optString("phase")))return false;
        task.put("phase","interrupted");
        JSONArray rows=task.optJSONArray("tasks");
        if(rows!=null)for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row!=null&&Set.of("queued","running","approval").contains(row.optString("status")))row.put("status","interrupted");
        }
        return true;
    }
}
