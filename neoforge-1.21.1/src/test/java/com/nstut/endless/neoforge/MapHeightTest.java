package com.nstut.endless.neoforge;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.io.TempDir;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "endless.map.jars", matches = ".+")
class MapHeightTest {
    @TempDir Path temp;

    private URLClassLoader fixtures() throws Exception {
        var paths = System.getProperty("endless.map.jars").split(File.pathSeparator);
        URL[] urls = new URL[paths.length + 1];
        for (int i = 0; i < paths.length; ++i) urls[i] = new File(paths[i]).toURI().toURL();
        for (String jar : paths) {
            try (ZipFile file = new ZipFile(jar)) {
                var lib = file.getEntry("META-INF/jarjar/xaerolib-neoforge-1.21.1-1.7.3.jar");
                if (lib == null) continue;
                Path nested = temp.resolve("xaerolib.jar");
                try (var input = file.getInputStream(lib)) { Files.copy(input, nested); }
                urls[paths.length] = nested.toUri().toURL();
                break;
            }
        }
        return new URLClassLoader(urls, getClass().getClassLoader());
    }

    @Test void journeyMapWaypointJsonKeepsY() throws Exception {
        try (var loader = fixtures()) {
            var type = loader.loadClass("journeymap.common.waypoint.WaypointPos");
            @SuppressWarnings("unchecked")
            var codec = ((MapCodec<Object>) type.getField("CODEC").get(null)).codec();
            for (int y : new int[]{64, -1_000_000, 1_000_000, 4160}) {
                Object waypoint = type.getConstructor(int.class, int.class, int.class).newInstance(32, y, 32);
                JsonElement encoded = codec.encodeStart(JsonOps.INSTANCE, waypoint).getOrThrow();
                Object reopened = codec.parse(JsonOps.INSTANCE, encoded).getOrThrow();
                assertEquals(y, type.getMethod("getY").invoke(reopened));
            }
        }
    }

    @Test void xaeroMinimapWaypointKeepsY() throws Exception {
        try (var loader = fixtures()) {
            var type = loader.loadClass("xaero.common.minimap.waypoints.Waypoint");
            var ctor = type.getConstructor(int.class, int.class, int.class, String.class, String.class, int.class);
            for (int y : new int[]{64, -1_000_000, 1_000_000, 4160}) {
                var point = ctor.newInstance(32, y, 32, "Test", "T", 1);
                assertEquals(y, type.getMethod("getY").invoke(point));
            }
        }
    }

    @Test void characterizeXaeroWorldMapPixelNarrowing() throws Exception {
        try (var loader = fixtures()) {
            var type = loader.loadClass("xaero.map.region.MapBlock");
            var pixel = type.getConstructor().newInstance();
            for (int y : new int[]{64, -1_000_000, 1_000_000}) {
                type.getMethod("setHeight", int.class).invoke(pixel, y);
                assertEquals((int)(short)y, type.getMethod("getHeight").invoke(pixel));
            }
        }
    }
}
