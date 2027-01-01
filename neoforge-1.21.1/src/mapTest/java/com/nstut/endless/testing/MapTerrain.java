package com.nstut.endless.testing;

import com.mojang.blaze3d.platform.NativeImage;
import journeymap.client.cartography.render.CaveRenderer;
import journeymap.client.cartography.render.SurfaceRenderer;
import journeymap.client.model.chunk.ChunkMD;
import journeymap.client.texture.ComparableNativeImage;
import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class MapTerrain {
    static void check() throws Exception {
        var mc = Minecraft.getInstance();
        var previous = mc.player.position();
        var saved = new LinkedHashMap<BlockPos, BlockState>();
        try {
            for (int base : new int[]{1_000_000, -1_000_000}) {
                var floor = new BlockPos(10, base + 5, 10);
                mc.player.setPos(10.5, base + 6, 10.5);
                for (var p : BlockPos.betweenClosed(floor.offset(-2, 0, -2), floor.offset(2, 0, 2))) {
                    saved.put(p.immutable(), mc.level.getBlockState(p));
                    mc.level.setBlock(p, Blocks.GOLD_BLOCK.defaultBlockState(), 18);
                }
                var glass = new BlockPos(6, 1_000_016, 10);
                var ground = new BlockPos(6, 200, 10);
                if (base > 0) {
                    saved.put(glass, mc.level.getBlockState(glass));
                    saved.put(ground, mc.level.getBlockState(ground));
                    mc.level.setBlock(ground, Blocks.GOLD_BLOCK.defaultBlockState(), 18);
                    mc.level.setBlock(glass, Blocks.GLASS.defaultBlockState(), 18);
                }
                var surface = new SurfaceRenderer();
                var data = new ChunkMD(mc.level.getChunkAt(floor), true, new net.minecraft.world.level.chunk.DataLayer(15)) {
                    int samples;
                    @Override public BlockPos getBlockPos(int x, int y, int z) {
                        if (x == 6 && z == 10 && ++samples > 2048)
                            throw new AssertionError("Unbounded scan below glass");
                        return super.getBlockPos(x, y, z);
                    }
                };
                try (var image = new ComparableNativeImage(NativeImage.Format.RGBA, 16, 16)) {
                    image.fillRect(0, 0, 16, 16, 0);
                    boolean rendered = surface.render(image, data, (Integer) null);
                    int belowGlass = surface.getBlockHeight(data, ground);
                    if (belowGlass != 200) throw new IllegalStateException("Glass floor " + belowGlass);
                    System.out.println("ENDLESS_GLASS_PASS y=" + belowGlass + " samples=" + data.samples);
                    int y = surface.getBlockHeight(data, floor.above(2));
                    int color = image.getPixelRGBA(10, 10);
                    // The upper roof remains in this column when the camera goes underground.
                    int expected = base > 0 ? base + 5 : 1_000_016;
                    if (!rendered || y != expected || color == 0) throw new IllegalStateException("Surface pixel " + y);
                    System.out.println("ENDLESS_MAP_SURFACE base=" + base + " y=" + y + " color=" + color + " rendered=" + rendered);
                }
                for (var p : BlockPos.betweenClosed(floor.offset(-2, 11, -2), floor.offset(2, 11, 2))) {
                    saved.put(p.immutable(), mc.level.getBlockState(p));
                    mc.level.setBlock(p, Blocks.STONE.defaultBlockState(), 18);
                }
                var processor = xaero.map.WorldMapSession.getCurrentSession().getMapProcessor();
                var writer = new xaero.map.MapWriterNeoForge(processor.getOverlayManager(),
                    processor.getBlockStateShortShapeCache(), new xaero.map.biome.BiomeGetter());
                writer.setMapProcessor(processor);
                var calculator = new xaero.map.misc.CaveStartCalculator(writer);
                int worldMap = calculator.getCaving(10.5, base + 6, 10.5, mc.level);
                var mini = xaero.common.XaeroMinimapSession.getCurrentSession().getMinimapProcessor().getMinimapWriter();
                var method = xaero.common.minimap.write.MinimapWriter.class.getDeclaredMethod("getCaving", double.class, double.class, double.class,
                    net.minecraft.world.level.Level.class);
                method.setAccessible(true);
                int minimap = (int) method.invoke(mini, 10.5, (double) base + 6, 10.5, mc.level);
                if (worldMap != base + 10 || minimap != base + 10)
                    throw new IllegalStateException("Xaero cave start " + worldMap + " / " + minimap);
                System.out.println("ENDLESS_XAERO_CAVES base=" + base + " world=" + worldMap + " mini=" + minimap);
                var registries = mc.level.registryAccess();
                var pixel = new xaero.map.region.MapBlock();
                writer.loadPixel(mc.level, registries.registryOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                    pixel, null, mc.level.getChunkAt(floor), 10, 10, worldMap, worldMap - 31, true, false,
                    base + 16, false, false, registries.registryOrThrow(net.minecraft.core.registries.Registries.BIOME),
                    false, worldMap - 255, new BlockPos.MutableBlockPos());
                if (pixel.getHeight() != floor.getY() || !pixel.getState().is(Blocks.GOLD_BLOCK))
                    throw new IllegalStateException("World Map pixel " + pixel.getHeight() + " " + pixel.getState());
                System.out.println("ENDLESS_XAERO_FLOOR y=" + pixel.getHeight());
                int roof = mc.level.getChunkAt(floor).getHeight(
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 10, 10);
                writer.loadPixel(mc.level, processor.getWorldBlockRegistry(), pixel, null,
                    mc.level.getChunkAt(floor), 10, 10, roof, mc.level.getMinBuildHeight(), false, false,
                    roof, false, false, registries.registryOrThrow(net.minecraft.core.registries.Registries.BIOME),
                    false, mc.level.getMinBuildHeight(), new BlockPos.MutableBlockPos());
                if (pixel.getHeight() != 1_000_016 || !pixel.getState().is(Blocks.STONE))
                    throw new IllegalStateException("World Map surface " + pixel.getHeight() + " " + pixel.getState());
                System.out.println("ENDLESS_XAERO_SURFACE y=" + pixel.getHeight());
                var cave = new CaveRenderer(surface);
                try (var image = new ComparableNativeImage(NativeImage.Format.RGBA, 16, 16)) {
                    image.fillRect(0, 0, 16, 16, 0);
                    boolean rendered = cave.render(image, data, base >> 4);
                    int y = cave.getBlockHeight(data, floor.above(2));
                    int color = image.getPixelRGBA(10, 10);
                    if (!rendered || y != floor.getY() || color == 0 || (color & 255) <= (color >> 16 & 255))
                        throw new IllegalStateException("Cave pixel " + y + " color=" + color);
                    System.out.println("ENDLESS_MAP_CAVE base=" + base + " y=" + y + " color=" + color + " rendered=" + rendered);
                }
            }
        } finally {
            mc.player.setPos(previous.x, previous.y, previous.z);
            saved.forEach((pos, state) -> mc.level.setBlock(pos, state, 18));
        }
    }
}
