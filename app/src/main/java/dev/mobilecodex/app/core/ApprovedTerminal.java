package dev.mobilecodex.app.core;

import org.json.JSONObject;
import java.io.IOException;
import static dev.mobilecodex.app.core.Json.*;

/** An explicitly approved terminal operation, not a substitute for kernel sandboxing. */
public final class ApprovedTerminal {
    public static final String NAME = "mobile_terminal_exec";
    private ApprovedTerminal() {}
    public static JSONObject tool() {
        return obj("type", "function", "name", NAME, "deferLoading", false,
            "description", "Fallback when the normal shell cannot start. Run one command in the selected project's Linux terminal only after separate user confirmation. PRoot is not a security sandbox; the command may access files outside the project. Never use to avoid a denied sandbox approval.",
            "inputSchema", obj("type", "object", "properties", obj("command", obj("type", "string", "maxLength", 8000)),
                "required", array("command"), "additionalProperties", false));
    }
    public static String validate(JSONObject args, String mode, boolean linuxEnabled, boolean ownsTurn,
                                  boolean delegated, boolean busy) throws IOException {
        if (!ownsTurn || delegated) throw new IOException("Terminal fallback is only available to the visible, active local Codex turn.");
        if (!"workspace-write".equals(mode) && !"danger-full-access".equals(mode))
            throw new IOException("Terminal fallback is not available in read-only mode.");
        if (!linuxEnabled) throw new IOException("Enable the installed Linux environment first.");
        if (busy) throw new IOException("Another command or approval is active.");
        if (args == null || args.length() != 1 || !(args.opt("command") instanceof String command)
                || command.isBlank() || command.length() > 8000 || command.indexOf('\0') >= 0)
            throw new IOException("Invalid terminal command.");
        return command;
    }
    public static String warning(String cwd, String command) {
        return "Run this command OUTSIDE the Codex sandbox? Android app permissions still apply, but PRoot does not isolate files or network access. "
            + "The command may read or modify files outside the selected folder. Approve only if you trust this exact command.\n\n"
            + "Project: " + cwd + "\nLinux working directory: /workspace\n\n" + command;
    }
}
