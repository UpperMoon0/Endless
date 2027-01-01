package com.nstut.endless.neoforge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class XaeroArchiveTest {
    @TempDir Path dir;

    private static class Pixel implements XaeroPixelHeight {
        int y, top;
        Pixel(int y, int top) { this.y = y; this.top = top; }
        public int endless$upperWords() { return (y & 0xffff0000) | (top >>> 16); }
        public int getHeight() { return y; }
        public int getTopHeight() { return top; }
        public void setHeight(int value) { y = value; }
        public void setTopHeight(int value) { top = value; }
    }

    private Path write(Pixel... pixels) throws IOException {
        Path file = dir.resolve("0_0.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            var nativeEntry = new ZipEntry("region.xaero");
            zip.putNextEntry(nativeEntry);
            zip.write(42);
            var writer = new XaeroArchive(nativeEntry);
            for (var pixel : pixels) writer.save(pixel);
            zip.closeEntry();
            writer.finish(zip);
        }
        return file;
    }

    @Test void legacyReadersSeeTheSameFirstEntryAndCorrectionsFollowPixelOrder() throws IOException {
        Pixel[] pixels = {new Pixel(-2048, -2048), new Pixel(1_000_000, 1_065_536),
            new Pixel(12, 14), new Pixel(-1_000_000, -999_999), new Pixel(64, 320)};
        var file = write(pixels);
        try (var zip = new ZipInputStream(Files.newInputStream(file))) {
            assertEquals("region.xaero", zip.getNextEntry().getName());
            assertArrayEquals(new byte[]{42}, zip.readAllBytes());
        }
        var reader = XaeroArchive.read(file.toFile());
        assertNotNull(reader);
        for (var p : pixels) {
            int ground = p.y << 20 >> 20;
            var loaded = new Pixel(ground, p.y == p.top ? ground : p.top & 255);
            reader.restore(loaded);
            assertEquals(p.y, loaded.y);
            assertEquals(p.top, loaded.top);
        }
    }

    @Test void nativeOnlyAndStaleExtensionsAreIgnored() throws IOException {
        assertNull(XaeroArchive.read(write(new Pixel(2047, 2047)).toFile()));
        var file = write(new Pixel(6_000_000, 6_000_001));
        byte[] correction;
        try (var zip = new ZipFile(file.toFile())) {
            correction = zip.getInputStream(zip.getEntry("endless/heights-v1")).readAllBytes();
        }
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("region.xaero"));
            zip.write(43);
            zip.putNextEntry(new ZipEntry("endless/heights-v1"));
            zip.write(correction);
        }
        assertNull(XaeroArchive.read(file.toFile()));
    }
}
