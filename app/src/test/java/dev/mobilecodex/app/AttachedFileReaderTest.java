package dev.mobilecodex.app;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.*;
import static org.junit.Assert.*;
import static dev.mobilecodex.app.core.Json.*;

public class AttachedFileReaderTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final String ID = "01234567-89ab-cdef-0123-456789abcdef";
    private static final String ROOT = "attachment://" + ID;

    @Test public void restrictsIdsToExplicitUserAttachments() throws Exception {
        assertEquals(ID, AttachedFileReader.id(ROOT+"/src/Main.java"));
        assertTrue(AttachedFileReader.authorized(array(obj("id", ID)), ID));
        assertFalse(AttachedFileReader.authorized(array(obj("id","another")), ID));
        assertThrows(IOException.class, () -> AttachedFileReader.id("attachment://../../private"));
    }

    private static void entry(ZipOutputStream zip, String path, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
    @Test public void listsZipDirectoriesAndReadsMembersWithoutExtracting() throws Exception {
        File archive = folder.newFile("source.zip");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            entry(zip,"src/Main.java","class Main {}");
            entry(zip,"build.gradle","plugins {}");
            entry(zip,"../outside.txt","not exposed");
        }
        var root = AttachedFileReader.access(archive,ROOT,true).getJSONArray("entries");
        assertEquals(2, root.length());
        assertEquals(ROOT+"/src",root.getJSONObject(0).getString("path"));
        assertEquals("directory",root.getJSONObject(0).getString("type"));
        var result = AttachedFileReader.access(archive,ROOT+"/src",true).getJSONArray("entries");
        assertEquals(ROOT+"/src/Main.java",result.getJSONObject(0).getString("path"));
        assertEquals("class Main {}",AttachedFileReader.access(archive,ROOT+"/src/Main.java",false).getString("text"));
        assertThrows(IOException.class, () -> AttachedFileReader.access(archive,ROOT+"/../outside.txt",false));
        assertEquals(1, folder.getRoot().list().length);
    }

    @Test public void textPreviewIsBoundedAndDoesNotSplitUtf8() throws Exception {
        File file = folder.newFile("source.txt");
        Files.write(file.toPath(), ("a".repeat(65535)+"€tail").getBytes(StandardCharsets.UTF_8));
        var result = AttachedFileReader.access(file,ROOT,false);
        assertTrue(result.getBoolean("truncated"));
        assertEquals(65535,result.getString("text").length());
        Files.write(file.toPath(),new byte[]{0,1,2});
        assertThrows(IOException.class, () -> AttachedFileReader.access(file,ROOT,false));
    }
}
