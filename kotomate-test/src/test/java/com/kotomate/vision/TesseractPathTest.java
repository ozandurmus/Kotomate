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

    @Test
    void parsesTsvWordsAndScalesBoxesBack() {
        String tsv = "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\n"
                + "4\t1\t1\t1\t1\t0\t30\t15\t240\t30\t-1\t\n"
                + "5\t1\t1\t1\t1\t1\t30\t15\t240\t30\t91.2\tCRMxMELKOR\n"
                + "5\t1\t1\t1\t2\t1\t30\t171\t270\t30\t88.0\tJulianDraxlar\n"
                + "5\t1\t1\t1\t2\t2\t310\t171\t30\t30\t10.0\t \n";
        var words = TesseractCliChatReader.parseTsv(tsv, 3);
        assertEquals(2, words.size());
        assertEquals(new OcrWord("CRMxMELKOR", 10, 5, 80, 10, "1.1.1"), words.get(0));
        assertEquals("1.1.2", words.get(1).line());
        assertEquals(57, words.get(1).y());
    }
}
