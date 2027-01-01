package com.nstut.endless.testing;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import xaero.map.WorldMapSession;
import xaero.map.file.MapSaveLoad;
import xaero.map.region.MapBlock;
import xaero.map.region.MapRegion;
import xaero.map.region.MapTile;
import xaero.map.region.MapTileChunk;

/** Exercise the native multiplayer ZIP codec without touching the live writer's palettes. */
final class MapArchive {
    static void check(boolean create) throws Exception {
        var processor = WorldMapSession.getCurrentSession().getMapProcessor();
        var registries = Minecraft.getInstance().level.registryAccess();
        var biomes = registries.registryOrThrow(Registries.BIOME);
        var blocks = registries.registryOrThrow(Registries.BLOCK);
        var shapes = processor.getBlockStateShortShapeCache();
        var codec = new MapSaveLoad(processor.getOverlayManager(), null, processor.getMapSaveLoad().getOldFormatSupport(), shapes);
        codec.setMapProcessor(processor);
        var dimension = processor.getMapWorld().getCurrentDimension();
        var region = new MapRegion(processor.getCurrentWorldId(), processor.getCurrentDimId(), "mw$EndlessFixture",
            dimension, 0, 0, Integer.MAX_VALUE, processor.getGlobalVersion(), true, biomes);
        region.setParent(new xaero.map.region.BranchLeveledRegion(region.getWorldId(), region.getDimId(),
            region.getMwId(), dimension, 1, 0, 0, Integer.MAX_VALUE, null));
        region.setHasHadTerrain();
        if (create) {
            var chunk = new MapTileChunk(region, 0, 0);
            var tile = new MapTile(dimension, 0, 0);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int y = height(x, z);
                var pixel = new MapBlock();
                pixel.prepareForWriting(y);
                pixel.write(Blocks.GOLD_BLOCK.defaultBlockState(), y, y + 3, Biomes.PLAINS, (byte) 15, false, false);
                tile.setBlock(x, z, pixel);
            }
            tile.setWorldInterpretationVersion(1);
            tile.setLoaded(true);
            chunk.setTile(0, 0, tile, shapes, processor);
            region.setChunk(0, 0, chunk);
            var save = MapSaveLoad.class.getDeclaredMethod("saveRegion", MapRegion.class, boolean.class, int.class);
            save.setAccessible(true);
            if (!(boolean) save.invoke(codec, region, true, 0)) throw new IllegalStateException("Missing native region");
        } else {
            if (!codec.loadRegion(region, blocks.asLookup(), blocks, registries.registryOrThrow(Registries.FLUID), null, true, 0))
                throw new IllegalStateException("Native map load failed");
            var tile = region.getChunk(0, 0).getTile(0, 0);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int y = height(x, z);
                var pixel = tile.getBlock(x, z);
                if (pixel.getHeight() != y || pixel.getTopHeight() != y + 3 || !pixel.getState().is(Blocks.GOLD_BLOCK))
                    throw new IllegalStateException("Archive pixel " + y + " got " + pixel.getHeight() + "/" + pixel.getTopHeight());
            }
        }
        var texture = region.getChunk(0, 0).getLeafTexture();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int y = height(x, z);
            if (texture.getHeight(x, z) != y || texture.getTopHeight(x, z) != y + 3)
                throw new IllegalStateException("Map cursor expected " + y + " got " + texture.getHeight(x, z)
                    + "/" + texture.getTopHeight(x, z));
        }
        texture.removeHeight(1, 0);
        texture.removeTopHeight(1, 0);
        if (texture.getHeight(1, 0) != Integer.MIN_VALUE || texture.getTopHeight(1, 0) != Integer.MIN_VALUE)
            throw new IllegalStateException("Removed cursor survived");
        texture.putHeight(1, 0, 64);
        texture.putTopHeight(1, 0, 65);
        if (texture.getHeight(1, 0) != 64 || texture.getTopHeight(1, 0) != 65)
            throw new IllegalStateException("Dense overwrite left a correction");
        texture.resetHeights();
        if (texture.getHeight(2, 0) != Integer.MIN_VALUE || texture.getTopHeight(2, 0) != Integer.MIN_VALUE)
            throw new IllegalStateException("Reset cursor survived");
        System.out.println("ENDLESS_MAP_ARCHIVE_PASS create=" + create + " pixels=256");
    }

    private static int height(int x, int z) {
        if (x == 15) return 32_763 + z;
        return (x % 3 == 0 ? 64 : x % 3 == 1 ? 1_000_000 : -1_000_000) + z;
    }
}
