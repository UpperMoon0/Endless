package com.nstut.endless.testing;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

/** Native station assembly, conductor schedule, passenger travel and disassembly. */
public final class LiveCreateTrainServerTest {
    public static final String PROPERTY = "endless.liveCreateTrains";
    public static final int[] HEIGHTS = {64, -65, 319, -513, 511, -2049, 2047, -1_000_449, 1_000_447};
    static final String RESTART = System.getenv("ENDLESS_TRAIN_RESTART");
    private static int lane = RESTART == null ? 0 : Integer.parseInt(System.getenv("ENDLESS_TRAIN_LANE"));
    private static int step, ticks;
    private static Entity rider;
    private static boolean done;
    private static Object train;
    private static Entity carriage;
    private static net.minecraft.world.phys.Vec3 departure;
    private LiveCreateTrainServerTest() {}
    private static BlockPos origin() { return new BlockPos(80, HEIGHTS[lane], 104); }
    private static BlockPos destination() { return origin().north(56); }
    private static BlockPos signal() { return origin().north(28).east(3); }
    public static void tick(MinecraftServer server) {
        if (done || !Boolean.getBoolean(PROPERTY) || server.getPlayerList().getPlayers().isEmpty()) return;
        ServerLevel level = server.overworld(); var player = server.getPlayerList().getPlayers().get(0);
        try {
            require(++ticks < 800, "native train timed out lane=" + lane + " step=" + step);
            if (ticks % 100 == 0 && train != null) System.out.println("ENDLESS_CREATE_TRAIN_SERVER_WAIT lane=" + lane + " step=" + step + " position=" + carriage.position() + " speed=" + field(train, "speed") + " station=" + call(train, "getCurrentStation") + " destination=" + call(level.getBlockEntity(destination().east(3)), "getStation") + " button=" + level.getBlockState(destination().east(2).above(3)));
            if (step == 0 && "B".equals(RESTART)) {
                Object manager = Class.forName("com.simibubi.create.Create").getField("RAILWAYS").get(null);
                Map<?, ?> trains = (Map<?, ?>) field(manager, "trains");
                require(trains.size() == 1, "expected one persisted train, got " + trains.keySet());
                Object restored = trains.values().iterator().next();
                var cars = (List<?>) field(restored, "carriages");
                require(cars.size() == 1, "carriage count changed");
                carriage = (Entity) call(cars.get(0), "anyAvailableEntity");
                if (carriage == null || ticks < 20) return;
                // A network disconnect dismounts players. The non-player passenger must
                // still be aboard before the returned player can take the free seat.
                var riders = carriage.getPassengers().stream()
                    .filter(e -> e instanceof net.minecraft.world.entity.animal.Pig).toList();
                require(riders.size() == 1, "persisted train passenger count=" + riders.size());
                rider = riders.get(0);
                require(player.distanceToSqr(carriage) < 36, "player rejoined away from carriage");
                if (player.getVehicle() == null)
                    carriage.getClass().getMethod("addSittingPassenger", Entity.class, int.class).invoke(carriage, player, 0);
                require(player.getVehicle() == carriage, "player unable to reboard");
                train = restored;
                Object runtime = field(train, "runtime");
                require(field(runtime, "schedule") != null && (boolean) field(runtime, "paused"),
                    "native schedule was not saved paused");
                require((boolean) call(train, "hasForwardConductor"), "missing recovered conductor");
                departure = carriage.position();
                require(Math.abs(departure.y - HEIGHTS[lane]) < 4, "carriage height drifted on restart");
                step = 8; ticks = 0;
            } else if (step == 8) {
                if (ticks < 40 || !level.getBlockState(origin().east(3).above(3)).getValue(BlockStateProperties.POWERED)) return;
                Object runtime = field(train, "runtime");
                fieldObject(runtime, "paused").setBoolean(runtime, false);
                System.out.println("ENDLESS_TRAIN_RESUMED y=" + HEIGHTS[lane] + " passenger=" + player.getUUID()
                    + " train=" + field(train, "id") + " rider=" + rider.getUUID());
                step = 3; ticks = 0;
            } else if (step == 0) {
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                for (Entity mob : level.getAllEntities()) if (mob instanceof net.minecraft.world.entity.Mob) mob.discard();
                for (int z = 2; z <= 9; z++) level.setChunkForced(5, z, true);
                for (int z = 2; z <= 9; z++) if (!level.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.asLong(5, z))) return;
                for (BlockPos p : BlockPos.betweenClosed(origin().offset(-1, -1, -72), origin().offset(4, 6, 40)))
                    level.setBlock(p, p.getY() == origin().getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 18);
                for (int z = -72; z <= 40; z++) level.setBlock(origin().south(z), value(block("track"), "shape", "zo"), 3);
                station(level, origin()); station(level, destination());
                if ("A".equals(RESTART)) {
                    // Leave real stationary machines beside the track for the next JVM.
                    var shaft = origin().offset(4, HEIGHTS[lane] < 0 ? -3 : 4, -5);
                    level.setBlock(shaft, block("shaft"), 3);
                    level.setBlock(shaft.north(2), block("elevator_pulley"), 3);
                }
                postbox(level, origin().east(4), origin().east(3), "Endless-source-" + HEIGHTS[lane]);
                postbox(level, destination().east(4), destination().east(3), "Endless-mail-" + HEIGHTS[lane]);
                postbox(level, destination().east(4).north(), destination().east(3), "Endless-wrong-" + HEIGHTS[lane]);
                Class<?> packageType = Class.forName("com.simibubi.create.content.logistics.box.PackageItem");
                ItemStack mail = (ItemStack) packageType.getMethod("containing", List.class).invoke(null, List.of(new ItemStack(Items.EMERALD, 7)));
                packageType.getMethod("addAddress", ItemStack.class, String.class).invoke(null, mail, "Endless-mail-" + HEIGHTS[lane]);
                Object sourceInventory = field(level.getBlockEntity(origin().east(4)), "inventory");
                sourceInventory.getClass().getMethod("setStackInSlot", int.class, ItemStack.class).invoke(sourceInventory, 0, mail);
                level.setBlock(origin().east(3).above(2), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(origin().east(3).above(3), Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR), 3);
                level.setBlock(destination().east(2).above(2), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(destination().east(2).above(3), Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR), 3);
                level.setBlock(signal(), block("track_signal"), 3);
                Object signalTarget = field(level.getBlockEntity(signal()), "edgePoint");
                fieldObject(signalTarget, "targetTrack").set(signalTarget, origin().north(28).subtract(signal()));
                fieldObject(signalTarget, "targetDirection").set(signalTarget, Direction.AxisDirection.POSITIVE);
                player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                player.teleportTo(origin().getX()+3.5, origin().getY(), origin().getZ()+.5);
                player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                step = 1; ticks = 0;
            } else if (step == 1 && ticks >= 60) {
                Object station = level.getBlockEntity(origin().east(3));
                require(call(station, "getStation") != null, "native source station has no graph point");
                require((boolean) station.getClass().getMethod("enterAssemblyMode", net.minecraft.server.level.ServerPlayer.class).invoke(station, player), "native train assembly mode refused");
                BlockPos bogey = origin().south().above(), frame = bogey.above();
                level.setBlock(bogey, block("small_bogey").setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z), 3);
                for (BlockPos p : BlockPos.betweenClosed(frame.offset(0, 0, -1), frame.offset(1, 0, 1))) level.setBlock(p, Blocks.SLIME_BLOCK.defaultBlockState(), 18);
                level.setBlock(frame.north().above(), block("controls").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH), 18);
                level.setBlock(frame.above(), value(block("blaze_burner"), "blaze", "smouldering"), 18);
                level.setBlock(frame.east().above(), block("red_seat"), 18);
                // A luminous face in front of the rider stays visible even below the terrain.
                level.setBlock(frame.east().north().above(), Blocks.SEA_LANTERN.defaultBlockState(), 18);
                if (RESTART != null) level.setBlock(frame.east().south().above(), block("blue_seat"), 18);
                level.setBlock(frame.south().above(), Blocks.CHEST.defaultBlockState(), 18);
                ((ChestBlockEntity) level.getBlockEntity(frame.south().above())).setItem(0, new ItemStack(Items.DIAMOND, 7));
                Object manager = Class.forName("com.simibubi.create.Create").getField("RAILWAYS").get(null);
                Map<?, ?> trains = (Map<?, ?>) field(manager, "trains"); var before = java.util.Set.copyOf(trains.keySet());
                station.getClass().getMethod("assemble", java.util.UUID.class).invoke(station, player.getUUID());
                train = trains.entrySet().stream().filter(e -> !before.contains(e.getKey())).map(Map.Entry::getValue).findFirst().orElseThrow(() -> new IllegalStateException("native train assembly failed"));
                require((boolean) call(station, "exitAssemblyMode"), "native assembly mode did not exit");
                step = 6; ticks = 0;
            } else if (step == 6 && ticks >= 10) {
                Object car = ((List<?>) field(train, "carriages")).get(0);
                carriage = (Entity) call(car, "anyAvailableEntity");
                if (carriage == null) { require(ticks < 100, "native carriage missing after normal world initialization"); return; }
                require(carriage.isAlive(), "native carriage died during initialization");
                Object contraption = call(carriage, "getContraption"); require(((List<?>) call(contraption, "getSeats")).size() == (RESTART == null ? 1 : 2), "train passenger seat missing");
                carriage.getClass().getMethod("addSittingPassenger", Entity.class, int.class).invoke(carriage, player, 0);
                require(player.getVehicle() == carriage, "survival train passenger failed to mount");
                if ("A".equals(RESTART)) {
                    var pig = new net.minecraft.world.entity.animal.Pig(net.minecraft.world.entity.EntityType.PIG, level);
                    pig.setNoAi(true);
                    pig.setPersistenceRequired();
                    pig.setPos(carriage.position());
                    require(level.addFreshEntity(pig), "could not spawn passenger");
                    carriage.getClass().getMethod("addSittingPassenger", Entity.class, int.class).invoke(carriage, pig, 1);
                    require(pig.getVehicle() == carriage, "could not seat passenger");
                    rider = pig;
                }
                departure = carriage.position(); step = 2; ticks = 0;
            } else if (step == 2 && ticks >= 40) {
                // Departure waits for a real client use request after the native
                // carriage and graph packets arrive. A slow renderer cannot miss
                // the entire movement and first observe this train at its end.
                if (!level.getBlockState(origin().east(3).above(3)).getValue(BlockStateProperties.POWERED)) return;
                if (postboxMail(level, origin().east(4)) != 0) return;
                require((boolean) call(train, "hasForwardConductor"), "native blaze conductor not detected");
                require(call(level.getBlockEntity(signal()), "getState").toString().equals("GREEN"), "unoccupied native track signal is not green actual=" + call(level.getBlockEntity(signal()), "getState"));
                Object dest = call(level.getBlockEntity(destination().east(3)), "getStation"); require(dest != null, "destination station missing");
                fieldObject(dest, "name").set(dest, "Endless-train-" + HEIGHTS[lane]);
                Object instruction = Class.forName("com.simibubi.create.content.trains.schedule.destination.DestinationInstruction").getConstructor().newInstance();
                ((CompoundTag) call(instruction, "getData")).putString("Text", "Endless-train-" + HEIGHTS[lane]);
                Object entry = Class.forName("com.simibubi.create.content.trains.schedule.ScheduleEntry").getConstructor().newInstance(); fieldObject(entry, "instruction").set(entry, instruction);
                Object schedule = Class.forName("com.simibubi.create.content.trains.schedule.Schedule").getConstructor().newInstance();
                @SuppressWarnings("unchecked") List<Object> entries = (List<Object>) field(schedule, "entries"); entries.add(entry); fieldObject(schedule, "cyclic").setBoolean(schedule, false);
                Object runtime = field(train, "runtime"); runtime.getClass().getMethod("setSchedule", schedule.getClass(), boolean.class).invoke(runtime, schedule, false);
                if ("A".equals(RESTART)) {
                    fieldObject(runtime, "paused").setBoolean(runtime, true);
                    require(server.saveEverything(true, true, true), "train checkpoint failed");
                    done = true;
                    System.out.println("ENDLESS_TRAIN_CHECKPOINT y=" + HEIGHTS[lane] + " passenger=" + player.getUUID()
                        + " train=" + field(train, "id") + " rider=" + rider.getUUID());
                    return;
                }
                step = 3; ticks = 0;
            } else if (step == 3) {
                if (RESTART != null) require(rider.getVehicle() == carriage && rider.isAlive(), "persisted passenger lost");
                require(player.getVehicle() == carriage && carriage.isAlive(), "train lost its survival passenger during travel");
                require(Math.abs(carriage.getY() - HEIGHTS[lane]) < 4 && Math.abs(player.getY()-carriage.getY()) < 6, "train/passenger height changed during native travel");
                require(!(boolean) field(train, "derailed"), "native scheduled train derailed");
                Object dest = call(level.getBlockEntity(destination().east(3)), "getStation");
                if (call(train, "getCurrentStation") != dest || carriage.position().distanceTo(departure) < 40) return;
                if (Math.abs(((Number) field(train, "speed")).doubleValue()) >= .01) return;
                require(call(level.getBlockEntity(signal()), "getState").toString().equals("RED"), "native signal did not mark the occupied destination segment red");
                step = 4; ticks = 0;
            } else if (step == 4) {
                if (!level.getBlockState(destination().east(2).above(3)).getValue(BlockStateProperties.POWERED)) return;
                step = 7; ticks = 0;
            } else if (step == 7 && ticks >= 40) {
                require(postboxMail(level, origin().east(4)) == 0 && postboxMail(level, destination().east(4)) == 7
                    && postboxMail(level, destination().east(4).north()) == 0, "native train postbox route lost, duplicated or misrouted its addressed package");
                player.stopRiding(); require(Math.abs(player.getY() - HEIGHTS[lane]) < 8, "train dismount aliased height");
                require((boolean) train.getClass().getMethod("disassemble", Direction.class, BlockPos.class).invoke(train, Direction.SOUTH, destination().above()), "native arrived train could not disassemble");
                BlockPos chest = destination().south(2).above(3);
                require(level.getBlockEntity(chest) instanceof ChestBlockEntity, "native train disassembly misplaced mounted chest " + chest);
                ChestBlockEntity inventory = (ChestBlockEntity) level.getBlockEntity(chest); int diamonds = 0;
                for (int i = 0; i < inventory.getContainerSize(); i++) { var item = inventory.getItem(i); require(item.isEmpty() || item.is(Items.DIAMOND), "train inventory identity changed"); diamonds += item.getCount(); }
                require(diamonds == 7, "native train lost or duplicated mounted diamonds");
                step = 5; ticks = 0;
            } else if (step == 5 && ticks >= 40) {
                require(call(level.getBlockEntity(signal()), "getState").toString().equals("GREEN"), "native signal did not clear after train disassembly");
                System.out.println("ENDLESS_CREATE_TRAIN_CASE_PASS y=" + HEIGHTS[lane] + " nativeAssembly=true conductorSchedule=true passengerRide=true nativeArrival=true signalOccupiedAndClear=true exactDiamonds=7 nativeDisassembly=true nativePostboxRoute=true mailEmeralds=7 wrongAddressControl=true");
                if ("B".equals(RESTART)) { done = true; return; }
                if (++lane == HEIGHTS.length) { done = true; System.out.println("ENDLESS_CREATE_TRAIN_SERVER_PASS cases=9"); }
                else { step = ticks = 0; train = null; carriage = null; }
            }
        } catch (Throwable failure) { done = true; System.out.println("ENDLESS_HIGH_Y_SERVER_FAIL trainWorkflow=" + failure); failure.printStackTrace(); }
    }
    private static void postbox(ServerLevel level, BlockPos pos, BlockPos station, String address) throws Exception {
        level.setBlock(pos, block("red_postbox"), 3);
        Object box = level.getBlockEntity(pos);
        fieldObject(box, "addressFilter").set(box, address);
        Object target = Class.forName("com.simibubi.create.content.logistics.packagePort.PackagePortTarget$TrainStationFrogportTarget")
            .getConstructor(BlockPos.class).newInstance(station.subtract(pos));
        fieldObject(box, "target").set(box, target);
        call(box, "filterChanged");
    }
    private static int postboxMail(ServerLevel level, BlockPos pos) throws Exception {
        Object inventory = field(level.getBlockEntity(pos), "inventory"); int emeralds = 0, boxes = 0;
        for (int i = 0; i < ((Number) call(inventory, "getSlots")).intValue(); i++) {
            ItemStack box = (ItemStack) inventory.getClass().getMethod("getStackInSlot", int.class).invoke(inventory, i);
            if (box.isEmpty()) continue;
            boxes += box.getCount();
            Class<?> type = Class.forName("com.simibubi.create.content.logistics.box.PackageItem");
            require(("Endless-mail-" + HEIGHTS[lane]).equals(type.getMethod("getAddress", ItemStack.class).invoke(null, box)), "train mail package address changed");
            Object contents = type.getMethod("getContents", ItemStack.class).invoke(null, box);
            for (int slot = 0; slot < ((Number) call(contents, "getSlots")).intValue(); slot++) {
                ItemStack item = (ItemStack) contents.getClass().getMethod("getStackInSlot", int.class).invoke(contents, slot);
                require(item.isEmpty() || item.is(Items.EMERALD), "train mail item identity changed"); emeralds += item.getCount();
            }
        }
        require(boxes <= 1 && (boxes == 0 || emeralds == 7), "native postbox changed exact package contents"); return emeralds;
    }
    private static void station(ServerLevel level, BlockPos track) throws Exception {
        BlockPos pos = track.east(3); level.setBlock(pos, block("track_station"), 3);
        Object behaviour = field(level.getBlockEntity(pos), "edgePoint"); fieldObject(behaviour, "targetTrack").set(behaviour, track.subtract(pos));
    }
    @SuppressWarnings({"unchecked", "rawtypes"}) private static BlockState value(BlockState state, String name, String value) {
        Property property = state.getProperties().stream().filter(p -> p.getName().equals(name)).findFirst().orElseThrow();
        return state.setValue(property, (Comparable) property.getValue(value).orElseThrow());
    }
    private static Object call(Object object, String method) throws Exception { return object.getClass().getMethod(method).invoke(object); }
    private static Object field(Object object, String name) throws Exception { return fieldObject(object, name).get(object); }
    private static Field fieldObject(Object object, String name) throws Exception { for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass()) try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) {} throw new NoSuchFieldException(name); }
    private static BlockState block(String id) { var key = ResourceLocation.tryParse("create:"+id); require(BuiltInRegistries.BLOCK.containsKey(key), "missing pinned block "+id); return BuiltInRegistries.BLOCK.get(key).defaultBlockState(); }
    private static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }
}
