package dev.mobilecodex.app.core;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;

public class ProjectHintsTest {
    private static org.json.JSONObject dir(String name) { return obj("name",name,"directory",true); }
    private static org.json.JSONObject file(String name) { return obj("name",name,"directory",false); }
    @Test public void detectsDoubleNestedGradleProjectWithoutChangingRoot() throws Exception {
        List<String> visited = new ArrayList<>();
        var matches = ProjectHints.discover(path -> {
            visited.add(path);
            return obj("entries",switch(path) {
                case "" -> array(dir("Project"),dir("nano"),file("source.zip"),dir(".git"));
                case "Project" -> array(dir("Project"));
                case "Project/Project" -> array(file("settings.gradle.kts"),dir("app"));
                default -> array();
            });
        });
        assertEquals("[\"Project/Project\"]",matches.toString());
        assertFalse(visited.contains(".git"));
        assertFalse(visited.contains("Project/Project/app"));
    }
    @Test public void rootProjectStopsTraversal() throws Exception {
        assertEquals("[\".\"]",ProjectHints.discover(path -> {
            assertEquals("",path);
            return obj("entries",array(file("settings.gradle"),dir("nested")));
        }).toString());
    }
}
