package com.nstut.endless.testing;

import journeymap.client.waypoint.ClientWaypointImpl;
import journeymap.common.waypoint.WaypointScope;
import journeymap.common.waypoint.WaypointStore;
import java.util.stream.StreamSupport;
import net.minecraft.core.BlockPos;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.common.minimap.waypoints.Waypoint;

public final class MapWaypoints {
    private static int step;
    private static final int[] DESTINATIONS = {1_000_000, -1_000_000, 1_000_000, -1_000_000, 32_767};

    /** Use the same actions as the two waypoint lists, with their persisted records. */
    public static boolean travel() throws Exception {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (step > 0 && Math.abs(mc.player.getY() - DESTINATIONS[step - 1]) > 2) return false;
        if (step == DESTINATIONS.length) {
            System.out.println("ENDLESS_MAP_TRAVEL_PASS xaero=2 journey=2 worldMapY=32767");
            return true;
        }
        var name = "Endless" + DESTINATIONS[step];
        System.out.println("ENDLESS_MAP_TRAVEL step=" + step + " destination=" + name);
        if (step == 4) {
            var processor = xaero.map.WorldMapSession.getCurrentSession().getMapProcessor();
            new xaero.map.teleport.MapTeleporter().teleport(null, processor.getMapWorld(), 0, 32_767, 0, null);
        } else if (step < 2) {
            var session = BuiltInHudModules.MINIMAP.getCurrentSession();
            var world = session.getWorldManager().getCurrentWorld();
            var point = StreamSupport.stream(world.getCurrentWaypointSet().getWaypoints().spliterator(), false)
                .filter(w -> name.equals(w.getName())).findFirst().orElseThrow();
            session.getWaypointSession().getTeleport().teleportToWaypoint(point, world, null);
        } else {
            for (Object point : WaypointStore.getInstance().getAll()) {
                if (!name.equals(point.getClass().getMethod("getName").invoke(point))) continue;
                new journeymap.client.command.CmdTeleportWaypoint((ClientWaypointImpl) point).run();
                step++;
                return false;
            }
            throw new IllegalStateException("Missing destination " + name);
        }
        step++;
        return false;
    }

    public static void check(boolean create) throws Exception {
        // Load the context-menu actions too. Some client classes only resolve on the first right click.
        for (String type : new String[]{"xaero.map.gui.GuiMap", "xaero.map.gui.GuiMap$4", "xaero.map.gui.GuiMap$5",
                "xaero.map.gui.GuiMap$6", "xaero.map.gui.GuiMap$10", "xaero.map.mods.SupportXaeroMinimap",
                "xaero.common.gui.GuiAddWaypoint", "xaero.map.file.worldsave.WorldDataReader",
                "xaero.map.region.texture.BranchRegionTexture", "xaero.map.region.MapPixel"})
            Class.forName(type, false, MapWaypoints.class.getClassLoader());
        MapTerrain.check();
        MapArchive.check(create);
        System.out.println("ENDLESS_MAP_TERRAIN_PASS create=" + create);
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
