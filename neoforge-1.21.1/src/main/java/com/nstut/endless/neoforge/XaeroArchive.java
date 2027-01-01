package com.nstut.endless.neoforge;

import java.io.*;
import java.util.zip.*;

/** Sparse corrections in the same atomic region replacement as the native entry.
 * Pixel indices follow Xaero 1.47.0 savePixel/loadPixel order, including empty tiles.
 * A stale or invalid extension must never prevent opening the native region.
 */
public final class XaeroArchive {
    private static final String ENTRY = "endless/heights-v1";
    private static final int LIMIT = 512 * 512;
    private final ZipEntry original;
    private int[] records = new int[12];
    private int size, index, cursor;

    public XaeroArchive(ZipEntry original) {
        this.original = original;
    }

    public void save(XaeroPixelHeight pixel) {
        int y = pixel.getHeight();
        int top = pixel.getTopHeight();
        int i = index++;
        if (y >= -2048 && y < 2048 && (top == y || (top >= 0 && top <= 255))) return;
        if (size == records.length) records = java.util.Arrays.copyOf(records, size * 2);
        records[size++] = i;
        records[size++] = y;
        records[size++] = top;
    }

    public void finish(ZipOutputStream zip) throws IOException {
        if (size == 0 || index > LIMIT) return;
        zip.putNextEntry(new ZipEntry(ENTRY));
        DataOutputStream out = new DataOutputStream(zip);
        out.writeLong(original.getCrc());
        out.writeInt(index);
        for (int i = 0; i < size; i++) out.writeInt(records[i]);
        zip.closeEntry();
    }

    public static XaeroArchive read(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            var entry = zip.getEntry(ENTRY);
            var nativeEntry = zip.getEntry("region.xaero");
            if (entry == null || nativeEntry == null || entry.getSize() < 24
                    || entry.getSize() > 12L * (LIMIT + 1) || entry.getSize() % 12 != 0) return null;
            var crc = new CRC32();
            try (var in = new DataInputStream(new CheckedInputStream(zip.getInputStream(entry), crc))) {
                if (in.readLong() != nativeEntry.getCrc()) return null;
                int count = in.readInt();
                if (count < 1 || count > LIMIT) return null;
                var data = new XaeroArchive(nativeEntry);
                data.size = (int) (entry.getSize() - 12) / 4;
                data.records = new int[data.size];
                int previous = -1;
                for (int i = 0; i < data.size; i += 3) {
                    int id = in.readInt();
                    if (id <= previous || id >= count) return null;
                    data.records[i] = previous = id;
                    data.records[i + 1] = in.readInt();
                    data.records[i + 2] = in.readInt();
                }
                return in.read() == -1 && crc.getValue() == entry.getCrc() ? data : null;
            }
        } catch (IOException ignored) {
            return null;
        }
    }

    public void restore(XaeroPixelHeight pixel) {
        if (cursor >= size || index++ != records[cursor]) return;
        pixel.setHeight(records[cursor + 1]);
        pixel.setTopHeight(records[cursor + 2]);
        cursor += 3;
    }
}
