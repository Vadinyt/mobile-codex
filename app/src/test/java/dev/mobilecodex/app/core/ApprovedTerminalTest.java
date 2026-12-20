package dev.mobilecodex.app.core;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;

public class ApprovedTerminalTest {
    @Test public void onlyLocalWriteTurnWithEnabledLinuxIsEligible() throws Exception {
        var args = obj("command", "pwd");
        assertEquals("pwd", ApprovedTerminal.validate(args,"workspace-write",true,true,false,false));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(args,"read-only",true,true,false,false));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(args,"workspace-write",false,true,false,false));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(args,"workspace-write",true,false,false,false));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(args,"workspace-write",true,true,true,false));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(args,"workspace-write",true,true,false,true));
        assertThrows(IOException.class, () -> ApprovedTerminal.validate(obj("command","pwd","approved",true),"workspace-write",true,true,false,false));
    }
    @Test public void approvalShowsExactCommandAndNoSandboxClaim() {
        String command = "pwd\nls -la";
        String message = ApprovedTerminal.warning("/storage/project",command);
        assertTrue(message.contains("OUTSIDE"));
        assertTrue(message.contains("does not isolate"));
        assertTrue(message.contains("/storage/project"));
        assertTrue(message.endsWith(command));
    }
}
