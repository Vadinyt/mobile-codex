package dev.mobilecodex.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import static dev.mobilecodex.app.core.Json.*;

/** Exact, bounded, revocable grants. The normal mutation/version and writer-slot checks still apply. */
final class RememberedFileApproval {
    static final String POLICY="remember-exact";
    static final String KEY="rememberedFileApprovals";
    private static final long TTL=7L*24*60*60*1000;
    private static final int LIMIT=32;

    static String fingerprint(String chat,String project,String account,String permission,JSONObject member,JSONObject params) {
        try {
            if (chat.isBlank()||project.isBlank()||account.isBlank()||member==null||
                !POLICY.equals(member.optString("approvalMode"))||!"write".equals(member.optString("mode"))||
                "read-only".equals(permission)) return "";
            String tool=params.optString("title"),detail=params.optString("detail");
            // Only fully displayed file operations. Never remember shell, phone, deletion, moves or external calls.
            if (!Set.of("mobile_create","mobile_write","mobile_mkdir").contains(tool)||detail.length()>12000) return "";
            JSONObject args=new JSONObject(detail);
            if (!(args.opt("path") instanceof String path)||path.isBlank()) return "";
            if ("mobile_mkdir".equals(tool) && args.length()!=1) return "";
            if ("mobile_create".equals(tool) && (args.length()!=2||!(args.opt("content") instanceof String))) return "";
            if ("mobile_write".equals(tool) && (args.length()!=3||!(args.opt("content") instanceof String)||
                !args.optString("expectedSha256").matches("[a-fA-F0-9]{64}"))) return "";
            byte[] data=array(chat,project,account,permission,member.optString("id"),member.optString("provider"),
                member.optString("model"),member.optString("effort"),member.optString("nativeSession"),tool,detail).toString().getBytes(StandardCharsets.UTF_8);
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex=new StringBuilder(64);
            for(byte b:digest)hex.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
            return hex.toString();
        } catch(Exception invalid) { return ""; }
    }
    static boolean contains(JSONObject owner,String fingerprint,long now) {
        if(owner==null||fingerprint.isBlank())return false;
        JSONArray list=owner.optJSONArray(KEY);
        if(list==null)return false;
        for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);
            if(row!=null && fingerprint.equals(row.optString("hash")) && valid(row,now))return true;
        }
        return false;
    }
    private static boolean valid(JSONObject row,long now){
        long at=row.optLong("at",0);
        return at>0&&at<=now&&now-at<TTL;
    }
    static void remember(JSONObject owner,String fingerprint,long now) throws Exception {
        if(owner==null||fingerprint.isBlank())return;
        JSONArray old=owner.optJSONArray(KEY),next=new JSONArray();
        if(old!=null)for(int i=Math.max(0,old.length()-(LIMIT-1));i<old.length();i++){
            JSONObject row=old.optJSONObject(i);
            if(row!=null&&valid(row,now)&&!fingerprint.equals(row.optString("hash")))next.put(row);
        }
        next.put(obj("hash",fingerprint,"at",now));
        owner.put(KEY,next);
    }
}
