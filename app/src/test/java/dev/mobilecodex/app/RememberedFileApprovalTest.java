package dev.mobilecodex.app;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;

public class RememberedFileApprovalTest {
    @Test public void grantsAreExactScopedRevocableAndExpire() throws Exception {
        var member=obj("id","claude","provider","claude","model","m","mode","write","approvalMode","remember-exact","nativeSession","one");
        var params=obj("title","mobile_write","detail",obj("path","a.txt","content","hello","expectedSha256","a".repeat(64)).toString());
        String hash=RememberedFileApproval.fingerprint("chat","project","account","workspace-write",member,params);
        assertEquals(64,hash.length());
        var owner=obj();
        long now=1000000;
        RememberedFileApproval.remember(owner,hash,now);
        assertTrue(RememberedFileApproval.contains(owner,hash,now+1));
        assertFalse(RememberedFileApproval.contains(owner,hash,now+7L*24*60*60*1000));
        assertNotEquals(hash,RememberedFileApproval.fingerprint("chat","other","account","workspace-write",member,params));
        assertEquals("",RememberedFileApproval.fingerprint("chat","project","account","read-only",member,params));
        member.put("nativeSession","two");
        assertNotEquals(hash,RememberedFileApproval.fingerprint("chat","project","account","workspace-write",member,params));
        for(String tool:new String[]{"mobile_exec","mobile_delete","mobile_move","mobile_phone_action","mobile_delegate"})
            assertEquals("",RememberedFileApproval.fingerprint("chat","project","account","workspace-write",member,obj("title",tool,"detail","{}")));
        owner.remove(RememberedFileApproval.KEY);
        assertFalse(RememberedFileApproval.contains(owner,hash,now+1));
    }
}
