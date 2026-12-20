package dev.mobilecodex.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import static dev.mobilecodex.app.core.Json.*;

/** One approved batch of independent peer tasks and one synthesis turn per user message. */
final class PeerTask {
    static final String NAME = "mobile_delegate";
    private static final Set<String> AGENTS = Set.of("codex","claude","gemini");
    record Assignment(String target, String task) {}
    record Request(String source, List<Assignment> assignments) {
        List<String> targets() { return assignments.stream().map(Assignment::target).collect(java.util.stream.Collectors.toList()); }
        String target() { return String.join(", ", targets()); }
        String task() { return String.join("\n", assignments.stream().map(a -> a.target()+": "+a.task()).collect(java.util.stream.Collectors.toList())); }
        String taskFor(String id) { return assignments.stream().filter(a -> a.target().equals(id)).findFirst().orElseThrow().task(); }
    }
    Request request;
    boolean attempted;
    private Request proposed;
    private boolean sourceCompleted;
    private String phase = "idle";
    private final Map<String,String> outcomes = new LinkedHashMap<>();
    private final Map<String,String> results = new LinkedHashMap<>();
    private String synthesis = "";

    static JSONObject tool() {
        JSONObject fields = obj("target",obj("type","string","enum",array("codex","claude","gemini")),
            "task",obj("type","string","minLength",1,"maxLength",2000));
        return obj("type","function","name",NAME,"deferLoading",false,
            "description","Ask enabled group participants for independent reviews or lookups with user approval. Use target/task for one peer, or tasks (up to two distinct peers) for parallel review. For authorized GitHub or Google Drive reads, ask codex to use its connected tools. Group members see results. After acceptance finish this reply so the app can run the request and call you back once. Do not retry denied tasks.",
            "inputSchema",obj("type","object","properties",obj("target",fields.opt("target"),"task",fields.opt("task"),
                "tasks",obj("type","array","minItems",1,"maxItems",2,"items",obj("type","object","properties",fields,
                    "required",array("target","task"),"additionalProperties",false))),
                "additionalProperties",false));
    }
    Request validate(String source, JSONObject args, List<String> roster) throws IOException {
        IOException invalid = new IOException("Choose one or two distinct enabled peers and tasks of up to 2000 characters each. One request per user message.");
        if (attempted || !AGENTS.contains(source) || !roster.contains(source)) throw invalid;
        JSONArray list;
        if (args.length()==1 && args.opt("tasks") instanceof JSONArray entries) list = entries;
        else if (args.length()==2 && args.has("target") && args.has("task")) list = array(args);
        else throw invalid;
        if (list.length()<1 || list.length()>2) throw invalid;
        List<Assignment> assignments = new ArrayList<>();
        for (int i=0;i<list.length();i++) {
            JSONObject entry=list.optJSONObject(i);
            if (entry==null || entry.length()!=2 || !(entry.opt("target") instanceof String target)
                || !AGENTS.contains(target) || source.equals(target) || !roster.contains(target)
                || assignments.stream().anyMatch(a -> a.target().equals(target))
                || !(entry.opt("task") instanceof String task) || task.isBlank() || task.length()>2000 || task.indexOf(0)>=0)
                throw invalid;
            assignments.add(new Assignment(target,task));
        }
        attempted=true; phase="approval";
        proposed=new Request(source,List.copyOf(assignments));
        return proposed;
    }
    void accept(Request accepted) {
        if (!phase.equals("approval") || accepted!=proposed) throw new IllegalStateException("Task approval expired");
        request=accepted; phase="queued";
        for (String id:request.targets()) outcomes.put(id,"queued");
    }
    void declined() { if (phase.equals("approval")) phase="declined"; }
    void completed(String id, String outcome, String result) {
        if (request==null) return;
        if (phase.equals("queued") && id.equals(request.source())) {
            sourceCompleted=outcome.equals("completed");
            if (!sourceCompleted) finish("failed");
        } else if (phase.equals("review") && "running".equals(outcomes.get(id))) {
            outcomes.put(id,outcome);
            // Bounded dashboard excerpts; full responses remain in the chat.
            results.put(id,preview(result));
        } else if (phase.equals("return") && id.equals(request.source())) {
            synthesis=preview(result);
            phase=outcome.equals("completed")?"done":"failed";
        }
    }
    private static String preview(String text) {
        if (text==null) return "";
        return text.length()>600?text.substring(0,600)+"…":text;
    }
    List<String> advanceBatch() {
        if (request==null) return List.of();
        if (phase.equals("queued") && sourceCompleted) {
            phase="review";
            outcomes.replaceAll((id,status)->"running");
            return request.targets();
        }
        if (phase.equals("review") && outcomes.values().stream().noneMatch("running"::equals)) {
            phase="return"; return List.of(request.source());
        }
        return List.of();
    }
    void finish(String reason) {
        if (Set.of("done","failed","declined","cancelled","idle").contains(phase)) return;
        phase=reason;
        outcomes.replaceAll((id,status)->Set.of("queued","running").contains(status)?reason:status);
    }
    boolean readyToAdvance() {
        return request!=null && ((phase.equals("queued") && sourceCompleted) ||
            (phase.equals("review") && outcomes.values().stream().noneMatch("running"::equals)));
    }
    String prompt(String id) {
        if (request==null) return "\nFor requested peer tasks use mobile_delegate if available; use tasks for parallel independent work. Ask codex for authorized connector lookups if direct tools are absent. Read tool schemas before calls; correct schema errors once, never retry denied requests. Finish your reply after acceptance.\n";
        if (phase.equals("review") && request.targets().contains(id))
            return "\nApproved peer request from "+request.source()+". Independently inspect current evidence and attachments. Use only authorized read operations. Report actual tools/results or errors. No further delegation. Task: "+request.taskFor(id)+"\n";
        if (phase.equals("return") && id.equals(request.source()))
            return "\nThe peer batch ended. Reviewer execution outcomes: "+outcomes+". Inspect the shared transcript for full responses; an execution completion does not prove a task succeeded. Distinguish reported results from direct checks, disclose failed reviews, and answer the user. No further delegation. Original tasks: "+request.task()+"\n";
        return "";
    }
    JSONObject status() {
        Request visible=request==null?proposed:request;
        if (visible==null) return obj("phase",phase);
        JSONArray rows=new JSONArray();
        for (Assignment a:visible.assignments()) rows.put(obj("target",a.target(),"task",a.task(),
            "status",outcomes.getOrDefault(a.target(),phase),"result",results.getOrDefault(a.target(),"")));
        return obj("phase",phase,"source",visible.source(),"target",visible.target(),"tasks",rows,"synthesis",synthesis);
    }
}
