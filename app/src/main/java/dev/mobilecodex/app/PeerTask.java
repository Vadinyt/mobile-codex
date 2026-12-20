package dev.mobilecodex.app;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;
import static dev.mobilecodex.app.core.Json.*;

/** One asynchronous question and one return turn per user message. */
final class PeerTask {
    static final String NAME = "mobile_delegate";
    record Request(String source, String target, String task) {}
    Request request;
    boolean attempted;
    private boolean completed;
    private String phase = "idle";

    static JSONObject tool() {
        return obj("type","function","name",NAME,"deferLoading",false,
            "description","Ask an enabled group participant for one independent review or lookup with user approval. For authorized GitHub or Google Drive reads, ask codex to use its connected tools. Group members see results. After acceptance finish this reply so the app can run the request and call you back. Do not retry denied tasks.",
            "inputSchema",obj("type","object","properties",obj(
                "target",obj("type","string","enum",array("codex","claude","gemini")),
                "task",obj("type","string","minLength",1,"maxLength",2000)),
                "required",array("target","task"),"additionalProperties",false));
    }
    Request validate(String source, JSONObject args, List<String> roster) throws Exception {
        if (attempted || args.length()!=2 || !(args.opt("target") instanceof String target)
                || !Set.of("codex","claude","gemini").contains(target) || source.equals(target)
                || !roster.contains(source) || !roster.contains(target)
                || !(args.opt("task") instanceof String task) || task.isBlank() || task.length()>2000
                || task.indexOf(0)>=0) throw new IOException("Choose one other enabled participant and a task of up to 2000 characters. One request per user message.");
        attempted = true;
        phase = "approval";
        return new Request(source,target,task);
    }
    void accept(Request accepted) {
        request = accepted;
        phase = "queued";
    }
    void completed(String id) {
        if (request != null && id.equals(caller())) completed = true;
    }
    String caller() { return phase.equals("review") ? request.target() : request.source(); }
    String advance() {
        if (request == null || !completed) return null;
        completed = false;
        if (phase.equals("queued")) { phase = "review"; return request.target(); }
        if (phase.equals("review")) { phase = "return"; return request.source(); }
        phase = "done";
        return null;
    }
    String prompt(String id) {
        if (request == null) return "\nIf a peer review is requested, use mobile_delegate when available. Ask codex for authorized GitHub or Google Drive lookups if you lack direct tools. Never claim direct connector access based on a peer's result. Finish the current reply after acceptance.\n";
        if (phase.equals("review") && id.equals(request.target()))
            return "\nApproved peer request from " + request.source() + ". Independently check the current evidence and attachments. Use only authorized read operations. For connector lookups report the tool and result or the actual error. Return findings in this chat. No further delegation. Task: " + request.task() + "\n";
        return "\nThe requested participant replied in the shared transcript. Verify the findings where possible, distinguish reported results from direct checks and answer the user. No further delegation. Original task: " + request.task() + "\n";
    }
    JSONObject status() {
        return request == null ? obj("phase",phase) : obj("phase",phase,"source",request.source(),"target",request.target());
    }
}
