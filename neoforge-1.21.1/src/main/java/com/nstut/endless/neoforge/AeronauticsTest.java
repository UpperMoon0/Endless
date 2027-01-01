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
    private static Object craft;
    private static BlockPos anchor;
    private static int step;
    private static int ticks;
    private static boolean done;

    private static void verify(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof Container barrel)
                || barrel.countItem(Items.EMERALD) != 7
                || !level.getBlockState(pos.east()).is(BuiltInRegistries.BLOCK.get(
                    ResourceLocation.parse("aeronautics:wooden_propeller")))) {
            throw new IllegalStateException("Lost craft blocks or cargo at " + pos);
        }
    }

    static void tick(ServerLevel level) {
        if (done || level.players().isEmpty() || ++ticks % 5 != 0) return;
        try {
            Class<?> assembly = Class.forName("dev.simulated_team.simulated.util.SimAssemblyHelper");
            Class<?> sub = Class.forName(SABLE + "sublevel.SubLevel");
            if (craft == null) {
                var propeller = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("aeronautics:wooden_propeller")).orElseThrow();
                level.setBlockAndUpdate(START, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(START.east(), propeller.defaultBlockState());
                ((Container) level.getBlockEntity(START)).setItem(0, new ItemStack(Items.EMERALD, 7));
                verify(level, START);
                var glue = Class.forName("com.simibubi.create.content.contraptions.glue.SuperGlueEntity")
                    .getConstructor(Level.class, AABB.class).newInstance(level, new AABB(START).expandTowards(1, 0, 0));
                if (!level.addFreshEntity((Entity) glue)) throw new IllegalStateException("Glue rejected");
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
            if (step > 0 && Math.abs(pos.y() - HEIGHTS[step - 1]) > 2)
                throw new IllegalStateException("Craft drifted to " + pos + " step=" + step);
            if (step == HEIGHTS.length) {
                assembly.getMethod("disassembleSubLevel", Level.class, sub, BlockPos.class, BlockPos.class,
                    Rotation.class, boolean.class).invoke(null, level, craft, anchor, START, Rotation.NONE, false);
                verify(level, START);
                if (!level.isEmptyBlock(anchor)) throw new IllegalStateException("Cargo duplicated on plot");
                done = true;
                System.out.println("ENDLESS_AERO_ASSEMBLY_PASS disassembled=true cargo=7");
                return;
            }
            // Reflecting all overloads loads ClientLevel on the dedicated server.
            var handle = MethodHandles.publicLookup().findStatic(
                Class.forName(SABLE + "api.sublevel.SubLevelContainer"), "getContainer",
                MethodType.methodType(Class.forName(SABLE + "api.sublevel.ServerSubLevelContainer"), ServerLevel.class));
            Object container = handle.invoke(level);
            Object system = container.getClass().getMethod("physicsSystem").invoke(container);
            Object pipeline = system.getClass().getMethod("getPipeline").invoke(system);
            Class<?> physics = Class.forName(SABLE + "api.physics.PhysicsPipeline");
            Class<?> body = Class.forName(SABLE + "api.physics.PhysicsPipelineBody");
            physics.getMethod("resetVelocity", body).invoke(pipeline, craft);
            physics.getMethod("teleport", body, Vector3dc.class, Quaterniondc.class)
                .invoke(pipeline, craft, new Vector3d(pos.x(), HEIGHTS[step++], pos.z()), new Quaterniond());
        } catch (Throwable e) {
            done = true;
            e.printStackTrace();
            throw new IllegalStateException("ENDLESS_AERO_FAIL step=" + step, e);
        }
    }
}
