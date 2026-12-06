package com.kotomate.vision;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

/** A quoted or malformed PATH entry (seen on Windows) must not crash start-up. */
class TesseractPathTest {

    @TempDir
    Path dir;

    @Test
    void skipsBadEntriesAndAcceptsQuotedOnes() throws Exception {
        Path bin = Files.createDirectories(dir.resolve("my tools"));
        Path exe = Files.createFile(bin.resolve("tesseract"));
        if (Files.getFileAttributeView(exe, java.nio.file.attribute.PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(exe, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        String path = "\u0000bad;;\"" + dir.resolve("missing") + "\";\"" + bin + "\"";
        assertEquals(exe.toString(), TesseractCliChatReader.findOnPath(path, ";", "tesseract"));
    }

    @Test
    void nothingFoundIsNull() {
        assertNull(TesseractCliChatReader.findOnPath("\"C:\\Program Files\\Calibre2\";\u0000", ";", "tesseract"));
        assertNull(TesseractCliChatReader.findOnPath(null, ";", "tesseract"));
        assertDoesNotThrow(TesseractCliChatReader::resolveBinary);
    }
}
