package com.nstut.endless.testing;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Real client packet and Flywheel-instance regression, enabled only by the live Create harness. */
public final class LiveCreateClientSyncTest {
    private static final float[] SPEEDS = {16, -32, 0, 64};
    private static final List<BlockEntity> SHAFTS = new ArrayList<>();
    private static final List<BlockEntity> ELEVATORS = new ArrayList<>();
    private static Object visualization;
    private static java.lang.reflect.Method renderOrigin;
    private static Object visualManager;
    private static Map<?, ?> visuals;
    private static Constructor<?> packetConstructor;
    private static int stage = -1;
    private static int waiting;
    private static boolean done;

    private LiveCreateClientSyncTest() {}

    public static boolean tick(Minecraft minecraft) {
        if (done) return true;
        try {
            if (visualManager == null) {
                LiveCreateClientInteractionTest.run(minecraft);
                LiveCreateSoundTest.run(minecraft);
                initialize(minecraft);
            }
            float speed = stage < 0 ? 0 : SPEEDS[stage];
            String mismatch = mismatch(speed);
            if (mismatch != null) {
                if (++waiting > 100) throw new IllegalStateException(mismatch);
                return false;
            }
            waiting = 0;
            if (++stage < SPEEDS.length) {
                for (BlockEntity shaft : SHAFTS) {
                    CompoundTag tag = new CompoundTag();
                    tag.putFloat("Speed", SPEEDS[stage]);
                    ClientboundBlockEntityDataPacket packet = (ClientboundBlockEntityDataPacket)
                        packetConstructor.newInstance(shaft.getBlockPos(), shaft.getType(), tag);
                    minecraft.getConnection().handleBlockEntityData(packet);
                }
                return false;
            }
            for (BlockEntity shaft : SHAFTS)
                minecraft.level.setBlock(shaft.getBlockPos(), Blocks.AIR.defaultBlockState(), 18);
            done = true;
            verifyElevators();
            System.out.println("ENDLESS_ELEVATOR_VISUAL_PASS count=" + ELEVATORS.size());
            System.out.println("ENDLESS_FLYWHEEL_LIGHT_POSITION_PASS shafts=" + SHAFTS.size());
            System.out.println("ENDLESS_CREATE_ROTATION_SYNC_PASS shafts=" + SHAFTS.size()
                + " stages=start,reverse,stop,restart denseBoundary=true positiveAndNegativeSparse=true");
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL Create rotation sync: " + failure);
            failure.printStackTrace();
            minecraft.stop();
            done = true;
            return false;
        }
    }

    private static void initialize(Minecraft minecraft) throws ReflectiveOperationException {
        Class<?> api = Class.forName("dev.engine_room.flywheel.api.visualization.VisualizationManager");
        for (var method : api.getMethods()) {
            if (method.getName().equals("get") && method.getParameterCount() == 1) {
                Object manager = method.invoke(null, minecraft.level);
                if (manager == null) throw new IllegalStateException("Flywheel visualization disabled");
                visualization = manager;
                renderOrigin = api.getMethod("renderOrigin");
                visualManager = manager.getClass().getMethod("blockEntities").invoke(manager);
                break;
            }
        }
        if (visualManager == null) throw new IllegalStateException("No Flywheel manager");
        Object storage = visualManager.getClass().getMethod("getStorage").invoke(visualManager);
        visuals = (Map<?, ?>) field(storage, "visuals");
        packetConstructor = ClientboundBlockEntityDataPacket.class.getDeclaredConstructor(
            BlockPos.class, BlockEntityType.class, CompoundTag.class);
        packetConstructor.setAccessible(true);
        Block shaftBlock = BuiltInRegistries.BLOCK.stream()
            .filter(block -> BuiltInRegistries.BLOCK.getKey(block).toString().equals("create:shaft"))
            .findFirst().orElseThrow(() -> new IllegalStateException("Create shaft missing"));
        Block pulley = BuiltInRegistries.BLOCK.stream()
            .filter(block -> BuiltInRegistries.BLOCK.getKey(block).toString().equals("create:elevator_pulley"))
            .findFirst().orElseThrow();
        for (int y : new int[]{320, 1_000_000, -1_000_000}) {
            var pos = new BlockPos(13, y, 10);
            if (!minecraft.level.getBlockState(pos).isAir()) throw new IllegalStateException("Occupied " + pos);
            minecraft.level.setBlock(pos, pulley.defaultBlockState(), 18);
            var elevator = minecraft.level.getBlockEntity(pos);
            if (elevator == null) throw new IllegalStateException("Missing elevator " + pos);
            ELEVATORS.add(elevator);
            visualManager.getClass().getMethod("queueAdd", Object.class).invoke(visualManager, elevator);
        }
        int[] bottoms = {207, 1_000_207, -1_000_407};
        for (int line = 0; line < bottoms.length; line++) {
            for (int offset = 0; offset < 200; offset++) {
                BlockPos pos = new BlockPos(10 + line, bottoms[line] + offset, 10);
                if (!minecraft.level.getBlockState(pos).isAir())
                    throw new IllegalStateException("Occupied client fixture " + pos);
                minecraft.level.setBlock(pos, shaftBlock.defaultBlockState()
                    .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y), 18);
                BlockEntity shaft = minecraft.level.getBlockEntity(pos);
                if (shaft == null) throw new IllegalStateException("Missing shaft " + pos);
                SHAFTS.add(shaft);
                // Create the initial stopped visual. Never queue an update here:
                // subsequent refreshes must come from the native packet callback.
                visualManager.getClass().getMethod("queueAdd", Object.class).invoke(visualManager, shaft);
            }
        }
    }

    private static void verifyElevators() throws ReflectiveOperationException {
        for (var elevator : ELEVATORS) {
            var visual = visuals.get(elevator);
            var pos = elevator.getBlockPos();
            if (visual == null || (long) field(visual, "topSection") != net.minecraft.core.SectionPos.of(pos).asLong())
                throw new IllegalStateException("Missing or aliased elevator at " + pos);
            var sections = visual.getClass().getDeclaredMethod("getLightSections", float.class);
            sections.setAccessible(true);
            try {
                for (int offset : new int[]{0, 1, 15, 16, 33}) {
                    var captured = (java.util.Set<?>) sections.invoke(visual, (float) offset);
                    for (int dy = 0; dy <= offset; dy++) {
                        var section = net.minecraft.core.SectionPos.of(pos.below(dy));
                        if (!captured.contains(section.asLong()))
                            throw new IllegalStateException("Elevator " + pos + " offset=" + offset + " missing light section " + section);
                    }
                }
            } finally {
                sections.invoke(visual, field(visual, "lastOffset"));
            }
        }
    }

    private static String mismatch(float expected) throws ReflectiveOperationException {
        var origin = (net.minecraft.core.Vec3i) renderOrigin.invoke(visualization);
        float[] offsets = {Float.NaN, Float.NaN, Float.NaN};
        for (int index = 0; index < SHAFTS.size(); index++) {
            BlockEntity shaft = SHAFTS.get(index);
            float logical = ((Number) shaft.getClass().getMethod("getSpeed").invoke(shaft)).floatValue();
            Object visual = visuals.get(shaft);
            if (visual == null) return "No visual at " + shaft.getBlockPos();
            Object instance = field(visual, "rotatingModel");
            var pos = shaft.getBlockPos();
            if (((Number) field(instance, "x")).floatValue() != pos.getX() - origin.getX()
                    || ((Number) field(instance, "y")).floatValue() != pos.getY() - origin.getY()
                    || ((Number) field(instance, "z")).floatValue() != pos.getZ() - origin.getZ())
                return "Flywheel instance shifted at " + pos + " origin=" + origin;
            int light = ((Number) field(instance, "light")).intValue();
            int expectedLight = net.minecraft.client.renderer.LevelRenderer.getLightColor(Minecraft.getInstance().level, pos);
            if (light != expectedLight)
                return "Flywheel light at " + pos + " actual=" + light + " expected=" + expectedLight;
            float rendered = ((Number) field(instance, "rotationalSpeed")).floatValue();
            float offset = ((Number) field(instance, "rotationOffset")).floatValue();
            int line = index / 200;
            if (Float.isNaN(offsets[line])) offsets[line] = offset;
            if (logical != expected || rendered != expected * 6 || offsets[line] != offset)
                return "Shaft " + shaft.getBlockPos() + " expectedRPM=" + expected
                    + " logicalRPM=" + logical + " renderedDegreesPerSecond=" + rendered
                    + " phase=" + offset + " expectedPhase=" + offsets[line];
        }
        return null;
    }

    static Object field(Object object, String name) throws ReflectiveOperationException {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(object);
            } catch (NoSuchFieldException ignored) {
                // Flywheel keeps storage and rotating instances on superclass fields.
            }
        }
        throw new NoSuchFieldException(object.getClass().getName() + "." + name);
    }
}
