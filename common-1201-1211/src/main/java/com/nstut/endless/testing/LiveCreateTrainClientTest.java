package com.nstut.endless.testing;

import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import static com.nstut.endless.testing.LiveCreateClientSyncTest.field;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** Require native train graph packets and actual client passenger movement at every origin. */
public final class LiveCreateTrainClientTest {
    private static final Set<Integer> passed = new HashSet<>();
    private static java.util.UUID vehicle;
    private static Vec3 first;
    private static boolean done;
    private static java.util.UUID acknowledged;
    private static int ticks, lastButtonAt = -100;
    private LiveCreateTrainClientTest() {}
    private static boolean movingVisual;
    private static boolean stationVerified;

    // Observe naturally recreated Flywheel instances. The client never places
    // or queues these block entities, which were saved by the previous JVM.
    private static boolean stationReady(Minecraft mc, int y) throws ReflectiveOperationException {
        var pos = new net.minecraft.core.BlockPos(84, y + (y < 0 ? -3 : 4), 99);
        var shaft = mc.level.getBlockEntity(pos);
        var pulley = mc.level.getBlockEntity(pos.north(2));
        if (shaft == null || pulley == null) return false;
        var api = Class.forName("dev.engine_room.flywheel.api.visualization.VisualizationManager");
        Object manager = api.getMethod("get", net.minecraft.world.level.LevelAccessor.class).invoke(null, mc.level);
        if (manager == null) return false;
        Object blocks = manager.getClass().getMethod("blockEntities").invoke(manager);
        var storage = blocks.getClass().getMethod("getStorage").invoke(blocks);
        var visuals = (Map<?, ?>) field(storage, "visuals");
        Object shaftVisual = visuals.get(shaft), pulleyVisual = visuals.get(pulley);
        if (shaftVisual == null || pulleyVisual == null) return false;
        var origin = (net.minecraft.core.Vec3i) api.getMethod("renderOrigin").invoke(manager);
        var model = field(shaftVisual, "rotatingModel");
        return ((Number) field(model, "y")).floatValue() == pos.getY() - origin.getY()
            && (long) field(pulleyVisual, "topSection") == SectionPos.of(pos.north(2)).asLong();
    }
    private static Object structure;
    private static int frames;
    private static int[] shown, hidden;
    private static boolean frameVerified;

    /** Difference the moving train against the same camera with only its Flywheel structure hidden. */
    public static void endFrame() {
        if (done || structure == null || frameVerified || ++frames % 3 != 0) return;
        var mc = Minecraft.getInstance();
        try {
            int[] samples = new int[256];
            try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                for (int i = 0; i < samples.length; i++) {
                    int x = image.getWidth() * (24 + i % 16) / 64;
                    int y = image.getHeight() * (24 + i / 16) / 64;
                    samples[i] = image.getPixelRGBA(x, y);
                }
            }
            var toggle = Class.forName("dev.engine_room.flywheel.api.instance.Instance").getMethod("setVisible", boolean.class);
            if (shown == null) {
                shown = samples;
                toggle.invoke(structure, false);
            } else if (hidden == null) {
                hidden = samples;
                toggle.invoke(structure, true);
            } else {
                int restored = 0;
                for (int i = 0; i < samples.length; i++) {
                    if (distance(shown[i], samples[i]) <= 24 && distance(hidden[i], samples[i]) >= 80) restored++;
                }
                if (restored >= 64) {
                    frameVerified = true;
                    System.out.println("ENDLESS_TRAIN_FRAME_PASS restored=" + restored + " vehicle=" + vehicle);
                } else {
                    System.out.println("ENDLESS_TRAIN_FRAME_RETRY restored=" + restored);
                    shown = hidden = null;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            done = true;
            System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL carriage frame " + failure);
            failure.printStackTrace();
            mc.stop();
        }
    }

    private static int distance(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
            + Math.abs(((a >> 16) & 255) - ((b >> 16) & 255));
    }

    /** Read the same padded light sections that Create submits to Flywheel each frame. */
    private static boolean visible(Minecraft mc, Entity entity) throws ReflectiveOperationException {
        var api = Class.forName("dev.engine_room.flywheel.api.visualization.VisualizationManager");
        Object manager = api.getMethod("get", net.minecraft.world.level.LevelAccessor.class).invoke(null, mc.level);
        if (manager == null) throw new IllegalStateException("Flywheel disabled for train");
        var entities = api.getMethod("entities").invoke(manager);
        var storage = entities.getClass().getMethod("getStorage").invoke(entities);
        Object visual = ((Map<?, ?>) field(storage, "visuals")).get(entity);
        if (visual == null || field(visual, "structure") == null) return false;
        Object model = field(visual, "structure");
        if (structure != model) {
            structure = model;
            shown = hidden = null;
            frames = 0;
        }
        var box = entity.getBoundingBox();
        int pad = (int) field(visual, "lightPaddingBlocks");
        var min = SectionPos.of((long) field(visual, "minSection"));
        var max = SectionPos.of((long) field(visual, "maxSection"));
        return min.y() == (((int) Math.floor(box.minY) - pad) >> 4)
            && max.y() == (((int) Math.ceil(box.maxY) + pad) >> 4)
            && min.z() <= entity.blockPosition().getZ() >> 4 && max.z() >= entity.blockPosition().getZ() >> 4
            && entity.shouldRender(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    public static void tick(Minecraft mc) {
        if (done || !Boolean.getBoolean(LiveCreateTrainServerTest.PROPERTY) || mc.player == null) return;
        try {
            var entity = mc.player.getVehicle();
            if (++ticks % 200 == 0) System.out.println("ENDLESS_CREATE_TRAIN_CLIENT_WAIT vehicle=" + entity + " player=" + mc.player.position() + " passed=" + passed);
            if (entity == null && "B".equals(LiveCreateTrainServerTest.RESTART)
                    && passed.size() == 1 && acknowledged != null) {
                System.out.println("ENDLESS_TRAIN_RESTART_CLIENT_PASS");
                done = true;
                return;
            }
            if (entity == null && passed.size() == LiveCreateTrainServerTest.HEIGHTS.length && acknowledged != null) { done = true; System.out.println("ENDLESS_CREATE_TRAIN_CLIENT_PASS cases=9"); return; }
            if (entity == null || !entity.getClass().getSimpleName().equals("CarriageContraptionEntity")) return;
            if (!entity.getUUID().equals(vehicle)) {
                vehicle = entity.getUUID();
                first = entity.position();
                movingVisual = frameVerified = false;
                structure = null;
            }
            mc.player.setYRot(180);
            mc.player.setXRot(48);
            boolean travelled = entity.position().distanceTo(first) >= 16;
            int height = java.util.Arrays.stream(LiveCreateTrainServerTest.HEIGHTS).filter(y -> Math.abs(y-entity.getY()) < 4).findFirst().orElseThrow();
            if (!stationVerified && "B".equals(LiveCreateTrainServerTest.RESTART)) {
                if (stationReady(mc, height)) {
                    stationVerified = true;
                    System.out.println("ENDLESS_TRAIN_STATION_VISUAL_PASS y=" + height);
                } else if (travelled) throw new IllegalStateException("Missing station shaft or elevator visual after rejoin at " + height);
            }
            Object carriage = entity.getClass().getMethod("getCarriage").invoke(entity);
            Object train = carriage.getClass().getField("train").get(carriage), graph = train.getClass().getField("graph").get(train);
            if (graph == null) return;
            var nodes = (Set<?>) graph.getClass().getMethod("getNodes").invoke(graph);
            if (nodes.isEmpty()) return;
            for (Object node : nodes) {
                Vec3 location = (Vec3) node.getClass().getMethod("getLocation").invoke(node);
                if (Math.abs(location.y - height) > .01) throw new IllegalStateException("native synchronized graph truncated train height expected="+height+" actual="+location.y);
            }
            if (Math.abs(mc.player.getY()-entity.getY()) > 6) throw new IllegalStateException("client train passenger aliased height");
            if (!movingVisual && entity.position().distanceTo(first) > 1 && visible(mc, entity) && frameVerified && travelled) {
                movingVisual = true;
                System.out.println("ENDLESS_TRAIN_VISUAL_PASS y=" + height + " structure=true lightSections=true");
            }
            if (travelled && !movingVisual) {
                if (entity.position().distanceTo(first) >= 52)
                    throw new IllegalStateException("Missing frame, carriage visual or light bounds at " + height);
                return;
            }
            if (travelled && passed.add(height)) System.out.println("ENDLESS_CREATE_TRAIN_CLIENT_CASE_PASS y="+height+" nativeGraphPacket=true clientRideDistance=16");
            var button = new net.minecraft.core.BlockPos(travelled ? 82 : 83, height + 3, travelled ? 48 : 104);
            if (ticks - lastButtonAt >= 10
                    && mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(button)) < 4.5 && mc.level.getBlockState(button).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON)) {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(button), net.minecraft.core.Direction.UP, button, false));
                acknowledged = entity.getUUID(); lastButtonAt = ticks;
            }
        } catch (Throwable failure) { done = true; System.out.println("ENDLESS_LIVE_JOIN_TEST_FAIL trainWorkflow="+failure); failure.printStackTrace(); mc.stop(); }
    }
}
