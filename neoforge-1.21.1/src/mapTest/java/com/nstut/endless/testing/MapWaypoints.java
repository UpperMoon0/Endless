package com.nstut.endless.testing;

import journeymap.client.waypoint.ClientWaypointImpl;
import journeymap.common.waypoint.WaypointScope;
import journeymap.common.waypoint.WaypointStore;
import java.util.stream.StreamSupport;
import net.minecraft.core.BlockPos;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.common.minimap.waypoints.Waypoint;

public final class MapWaypoints {
    public static void check(boolean create) throws Exception {
        var pixel = new xaero.map.region.MapBlock();
        var alias = new xaero.map.region.MapBlock();
        for (int y : new int[]{64, -64, -8_000_000, 1_000_000, 7_999_999}) {
            pixel.prepareForWriting(y);
            if (pixel.getHeight() != y || pixel.getTopHeight() != y)
                throw new IllegalStateException("Map pixel reset at " + y);
            pixel.setHeight(y);
            pixel.setTopHeight(y + 1);
            alias.prepareForWriting(y + 65536);
            alias.setTopHeight(y + 65537);
            if (pixel.getHeight() != y || pixel.getTopHeight() != y + 1 || pixel.equalsSlopesExcluded(alias))
                throw new IllegalStateException("Map height alias at " + y);
        }
        System.out.println("ENDLESS_XAERO_PIXEL_PASS");
        var session = BuiltInHudModules.MINIMAP.getCurrentSession();
        var world = session.getWorldManager().getCurrentWorld();
        var set = world.getCurrentWaypointSet();
        var store = WaypointStore.getInstance();
        var factory = Class.forName("journeymap.api.client.waypoint.ClientWaypointFactoryImpl")
            .getMethod("createWaypoint", String.class, BlockPos.class, String.class,
                String.class, boolean.class, boolean.class);
        for (int y : new int[]{64, 4160, -1_000_000, 1_000_000, 6_000_000}) {
            var name = "Endless" + y;
            if (create) {
                set.add(new Waypoint(0, y, 0, name, "E", 1), false);
                var point = (ClientWaypointImpl) factory.invoke(null, "journeymap", new BlockPos(0, y, 0),
                    name, "minecraft:overworld", false, true);
                store.save(point, true, WaypointScope.self());
            }
            var xaero = StreamSupport.stream(set.getWaypoints().spliterator(), false)
                .filter(w -> name.equals(w.getName())).toList();
            if (xaero.size() != 1 || xaero.getFirst().getY() != y)
                throw new IllegalStateException("Xaero waypoint mismatch " + y);
            int matches = 0;
            // The client API lives inside JourneyMap's nested runtime JAR.
            for (Object point : store.getAll()) {
                if (!name.equals(point.getClass().getMethod("getName").invoke(point))) continue;
                if ((int) point.getClass().getMethod("getY").invoke(point) != y)
                    throw new IllegalStateException("JourneyMap waypoint mismatch " + y);
                if (!(boolean) point.getClass().getMethod("isTeleportReady").invoke(point))
                    throw new IllegalStateException("JourneyMap rejected same-dimension waypoint at " + y);
                matches++;
            }
            if (matches != 1) throw new IllegalStateException("JourneyMap count " + matches + " at " + y);
        }
        for (int y : new int[]{-8_000_001, 8_000_000, 64}) {
            String dimension = y == 64 ? "minecraft:the_nether" : "minecraft:overworld";
            Object invalid = factory.invoke(null, "journeymap", new BlockPos(0, y, 0),
                "control", dimension, false, true);
            if ((boolean) invalid.getClass().getMethod("isTeleportReady").invoke(invalid))
                throw new IllegalStateException("JourneyMap allowed invalid destination " + dimension + " Y=" + y);
        }
        System.out.println("ENDLESS_JOURNEY_READY_PASS create=" + create);
        if (create) session.getWorldManagerIO().saveWorld(world);
        System.out.println("ENDLESS_WAYPOINT_PASS create=" + create + " points=5");
    }
}
