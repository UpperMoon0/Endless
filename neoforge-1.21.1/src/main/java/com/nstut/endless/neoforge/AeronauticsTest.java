package com.nstut.endless.neoforge;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Opt-in packaged test. Simulated owns assembly, Sable owns motion and the plot. */
final class AeronauticsTest {
    private static final BlockPos START = new BlockPos(8, 160, 8);
    private static final int[] HEIGHTS = {324, 1_000_000, -80, -1_000_000, 160};
    private static final String SABLE = "dev.ryanhcode.sable.";
    private static final String PHASE = System.getProperty("endless.test.airborne", "");
    private static Object craft;
    private static BlockPos anchor;
    private static int step;
    private static int ticks;
    private static int waiting;
    private static int negativeSamples;
    private static int stableSamples;
    private static double lastAltitude = Double.NaN;
    private static boolean done;

    private static void verify(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof Container barrel)
                || barrel.countItem(Items.EMERALD) != 7
                || !level.getBlockState(pos.east()).is(BuiltInRegistries.BLOCK.get(
                    ResourceLocation.parse("aeronautics:wooden_propeller")))) {
            throw new IllegalStateException("Lost craft blocks or cargo at " + pos + " barrel=" + level.getBlockState(pos)
                + " propeller=" + level.getBlockState(pos.east()) + " seat=" + level.getBlockState(pos.west()));
        }
    }

    static void tick(ServerLevel level) {
        if (done) return;
        boolean restoring = PHASE.equals("B") && step <= 2;
        if (!restoring && (level.players().isEmpty() || ++ticks % 5 != 0)) return;
        try {
            Class<?> assembly = Class.forName("dev.simulated_team.simulated.util.SimAssemblyHelper");
            Class<?> sub = Class.forName(SABLE + "sublevel.SubLevel");
            // Reflecting all overloads loads ClientLevel on the dedicated server.
            var handle = MethodHandles.publicLookup().findStatic(
                Class.forName(SABLE + "api.sublevel.SubLevelContainer"), "getContainer",
                MethodType.methodType(Class.forName(SABLE + "api.sublevel.ServerSubLevelContainer"), ServerLevel.class));
            Object container = handle.invoke(level);
            Object system = container.getClass().getMethod("physicsSystem").invoke(container);
            Object pipeline = system.getClass().getMethod("getPipeline").invoke(system);
            Class<?> physics = Class.forName(SABLE + "api.physics.PhysicsPipeline");
            Class<?> body = Class.forName(SABLE + "api.physics.PhysicsPipelineBody");

            var file = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("endless-airborne.txt");
            if (craft == null && PHASE.equals("B")) {
                var saved = java.nio.file.Files.readAllLines(file);
                var loaded = (java.util.List<?>) container.getClass().getMethod("getAllSubLevels").invoke(container);
                if (loaded.isEmpty() && ++waiting < 2400) return;
                if (loaded.size() != 1) throw new IllegalStateException("Unexpected sub-level count " + loaded.size());
                craft = loaded.getFirst();
                if (!sub.getMethod("getUniqueId").invoke(craft).toString().equals(saved.getFirst()))
                    throw new IllegalStateException("Craft identity changed");
                anchor = BlockPos.of(Long.parseLong(saved.get(1)));
                step = 2;
                var restored = sub.getMethod("logicalPose").invoke(craft);
                var restoredPos = (Vector3dc) restored.getClass().getMethod("position").invoke(restored);
                if (Math.abs(restoredPos.y() - 1_000_000) > 128)
                    throw new IllegalStateException("Lost airborne position " + restoredPos);
                System.out.println("ENDLESS_AERO_RELOADED id=" + saved.getFirst() + " y=" + restoredPos.y());
            }
            // Gravity resumes before the client finishes loading. Check the original
            // saved pose above, then arrest the fall until the player can board.
            if (restoring) {
                physics.getMethod("resetVelocity", body).invoke(pipeline, craft);
                if (level.players().isEmpty() || ++ticks < 60) return;
            }
            if (craft == null && !level.getChunkSource().isPositionTicking(new net.minecraft.world.level.ChunkPos(START).toLong())) {
                // Create discovers glue through the entity index. Wait for the spawn column to tick.
                ticks = 0;
                return;
            }
            var player = level.players().getFirst();
            if (craft == null) {
                var propeller = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("aeronautics:wooden_propeller")).orElseThrow();
                level.setBlockAndUpdate(START, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(START.east(), propeller.defaultBlockState());
                ((Container) level.getBlockEntity(START)).setItem(0, new ItemStack(Items.EMERALD, 7));
                verify(level, START);
                if (!PHASE.isEmpty()) {
                    player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    player.teleportTo(8.5, 161, 11.5);
                    level.setBlockAndUpdate(START.west(), BuiltInRegistries.BLOCK.getOptional(
                        ResourceLocation.parse("create:red_seat")).orElseThrow().defaultBlockState());
                }
                var glue = Class.forName("com.simibubi.create.content.contraptions.glue.SuperGlueEntity")
                    .getConstructor(Level.class, AABB.class).newInstance(level, new AABB(PHASE.isEmpty() ? START : START.west()).expandTowards(PHASE.isEmpty() ? 1 : 2, 0, 0));
                if (!level.addFreshEntity((Entity) glue)) throw new IllegalStateException("Glue rejected");
                if (!level.getEntitiesOfClass(Entity.class, new AABB(START)).contains(glue))
                    throw new IllegalStateException("Glue missing from the entity index");
                var result = assembly.getMethod("assembleFromSingleBlock", Level.class, BlockPos.class,
                    BlockPos.class, boolean.class, boolean.class).invoke(null, level, START.below(), START, true, true);
                craft = result.getClass().getMethod("subLevel").invoke(result);
                anchor = START.offset((BlockPos) result.getClass().getMethod("offset").invoke(result));
                System.out.println("ENDLESS_AERO_ASSEMBLED plot=" + anchor);
            }
            verify(level, anchor);
            if (!level.isEmptyBlock(START) || !level.isEmptyBlock(START.east())
                    || (boolean) sub.getMethod("isRemoved").invoke(craft))
                throw new IllegalStateException("Duplicated or removed craft");
            var pose = sub.getMethod("logicalPose").invoke(craft);
            var pos = (Vector3dc) pose.getClass().getMethod("position").invoke(pose);
            if (!PHASE.isEmpty()) {
                if (step == 0 || (PHASE.equals("B") && step == 2 && player.getVehicle() == null)) {
                    Class.forName("com.simibubi.create.content.contraptions.actors.seat.SeatBlock")
                        .getMethod("sitDown", Level.class, BlockPos.class, Entity.class)
                        .invoke(null, level, anchor.west(), player);
                }
                var seat = player.getVehicle();
                if (seat == null || !seat.getClass().getName().equals("com.simibubi.create.content.contraptions.actors.seat.SeatEntity")
                        || !seat.hasPassenger(player) || !seat.blockPosition().equals(anchor.west()))
                    throw new IllegalStateException("Lost craft seat step=" + step + " seat=" + seat + " expected=" + anchor.west());
                if (step != 0 && player.distanceToSqr(seat) > 4)
                    throw new IllegalStateException("Passenger detached step=" + step + " seat=" + seat + " player=" + player.position());
                if (step == 2 && PHASE.equals("A")) {
                    if (Math.abs(pos.y() - 1_000_000) > 10) throw new IllegalStateException("Airborne drift " + pos);
                    physics.getMethod("resetVelocity", body).invoke(pipeline, craft);
                    if (ticks == 25) {
                        var id = sub.getMethod("getUniqueId").invoke(craft).toString();
                        java.nio.file.Files.write(file, java.util.List.of(id, Long.toString(anchor.asLong())));
                        if (!level.getServer().saveEverything(true, true, true)) throw new IllegalStateException("Save failed");
                        System.out.println("ENDLESS_AERO_CHECKPOINT id=" + id + " y=" + pos.y());
                    }
                    return;
                }
                if (step == 1 && pos.y() <= 320 || step == 3 && pos.y() >= -64)
                    throw new IllegalStateException("Did not cross terrain seam " + pos);
            }
            if (!PHASE.isEmpty() && step == 4) {
                if (Math.abs(pos.y() + 1_000_000) > 10) throw new IllegalStateException("Negative pose " + pos);
                physics.getMethod("resetVelocity", body).invoke(pipeline, craft);
                if (++negativeSamples < 8) return;
                for (var tile : BlockPos.betweenClosed(START.offset(-4, -1, -4), START.offset(4, -1, 4)))
                    level.setBlockAndUpdate(tile, Blocks.STONE.defaultBlockState());
            }
            if (!PHASE.isEmpty() && step == HEIGHTS.length) {
                if (pos.y() < 159 || pos.y() > 165) throw new IllegalStateException("Missed landing pad " + pos);
                stableSamples = Math.abs(lastAltitude - pos.y()) < 0.025 && Math.abs(pos.y() - 160) < 1
                    ? stableSamples + 1 : 0;
                lastAltitude = pos.y();
                if (stableSamples < 4) return;
                System.out.println("ENDLESS_AERO_LANDED y=" + pos.y() + " seated=true");
            }
            if (step > 0 && (PHASE.isEmpty() || step == HEIGHTS.length) && Math.abs(pos.y() - HEIGHTS[step - 1]) > 2)
                throw new IllegalStateException("Craft drifted to " + pos + " step=" + step);
            if (step == HEIGHTS.length) {
                if (!PHASE.isEmpty()) player.stopRiding();
                assembly.getMethod("disassembleSubLevel", Level.class, sub, BlockPos.class, BlockPos.class,
                    Rotation.class, boolean.class).invoke(null, level, craft, anchor, START, Rotation.NONE, false);
                verify(level, START);
                if (!level.isEmptyBlock(anchor)) throw new IllegalStateException("Cargo duplicated on plot");
                done = true;
                System.out.println("ENDLESS_AERO_ASSEMBLY_PASS disassembled=true cargo=7");
                return;
            }
            physics.getMethod("resetVelocity", body).invoke(pipeline, craft);
            boolean crossing = !PHASE.isEmpty() && (step == 0 || step == 2);
            double target = crossing ? (step == 0 ? 318 : -62) : HEIGHTS[step];
            if (!PHASE.isEmpty() && step == 4) target = 164;
            physics.getMethod("teleport", body, Vector3dc.class, Quaterniondc.class)
                .invoke(pipeline, craft, new Vector3d(pos.x(), target, pos.z()), new Quaterniond());
            if (crossing) physics.getMethod("addLinearAndAngularVelocity", body, Vector3dc.class, Vector3dc.class)
                .invoke(pipeline, craft, new Vector3d(0, step == 0 ? 36 : -36, 0), new Vector3d());
            step++;
        } catch (Throwable e) {
            done = true;
            e.printStackTrace();
            throw new IllegalStateException("ENDLESS_AERO_FAIL step=" + step, e);
        }
    }
}
