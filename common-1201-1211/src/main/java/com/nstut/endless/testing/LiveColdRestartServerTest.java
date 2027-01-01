package com.nstut.endless.testing;

import com.nstut.endless.compat.create.CreateKineticIdData;
import com.nstut.endless.compat.create.CreateKineticStorageProbe;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.List;
import com.nstut.endless.heights.EndlessHeights;
import com.nstut.endless.vertical.EndlessVerticalEngine;
import com.nstut.endless.vertical.ExtendedPoiStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Two-process persistence test. Phase B runs in a fresh dedicated-server JVM on phase A's world. */
public final class LiveColdRestartServerTest {
    public static final String PHASE_PROPERTY = "endless.liveJoinColdRestartPhase";
    public static final String PHASE_A_PASS = "ENDLESS_COLD_RESTART_PHASE_A_PASS";
    public static final String PHASE_B_PASS = "ENDLESS_COLD_RESTART_PHASE_B_PASS";
    public static final String FAIL_MARKER = "ENDLESS_COLD_RESTART_FAIL";
    public static final String CREATE_PROPERTY = "endless.liveJoinCreateTest";
    public static final String CREATE_KINETIC_PASS = "ENDLESS_CREATE_KINETIC_COLD_RESTART_PASS";

    private static boolean done;
    private static boolean prepared;
    private static boolean createRecovered;
    private static boolean factoryRecovered;
    private static boolean logisticsRecovered;
    private static boolean gantryRecovered;
    private static boolean clockworkRecovered;
    private static boolean cartRecovered;
    private static int ticks;
    private static int fixtureTickEligibleAt = -1;

    private LiveColdRestartServerTest() {}

    public static void tick(MinecraftServer server) {
        String phase = System.getProperty(PHASE_PROPERTY, "").trim();
        if (done || phase.isEmpty()) return;
        if (server.getPlayerList().getPlayers().isEmpty()) {
            if (ticks > 0) {
                done = true;
                System.out.println(FAIL_MARKER + " phase=" + phase + " error=clientDisconnectedBeforeCompletion");
                throw new IllegalStateException("cold-restart client disconnected before server completion");
            }
            return;
        }
        if (Boolean.getBoolean("endless.test.ftb") && phase.equalsIgnoreCase("B")
                && server.getPlayerList().getPlayerByName("EndlessGuest") == null) return;
        ticks++;
        if (ticks < 10) return;
        ServerLevel level = server.overworld();
        try {
            if (!Boolean.getBoolean(CREATE_PROPERTY) && !remoteTicketReady(level, phase)) return;
            if (phase.equalsIgnoreCase("A")) {
                if (!prepared) {
                    forceFixtureChunk(level);
                    prepare(level);
                    prepared = true;
                    return;
                }
                if (!fixtureReady(level)) return;
                verify(level);
                persistCreateExpectedIdsIfRequested(level);
                if (Boolean.getBoolean(CREATE_PROPERTY)) {
                    LiveCreateMovingRestartTest.prepare(level);
                    LiveCreateFactoryRestartTest.prepare(level);
                    LiveCreateLogisticsRestartTest.prepare(level);
                    LiveCreateGantryRestartTest.prepare(level);
                    LiveCreateClockworkRestartTest.prepare(level);
                    LiveCreateCartRestartTest.prepare(level);
                }
                ExtendedPoiStorage.flush(level, new ChunkPos(poiPos()));
                EndlessVerticalEngine.world(level).flushDirty();
                require(server.saveEverything(true, true, true), "dedicated server saveEverything reported failure");
                done = true;
                System.out.println(PHASE_A_PASS + " worldSaved=true");
            } else if (phase.equalsIgnoreCase("B")) {
                if (!prepared) {
                    forceFixtureChunk(level);
                    prepared = true;
                    return;
                }
                if (!fixtureReady(level)) return;
                verify(level);
                if (Boolean.getBoolean(CREATE_PROPERTY)) {
                    // Persistence has passed independently; only now construct
                    // separate legacy-NBT migration and corrupt-storage fixtures.
                    if (!createRecovered) {
                    LiveCreatePositionCodecTest.run(level);
                    LiveCreateChorusTest.run(level);
                    LiveCreateMovingRestartTest.verify(level);
                    createRecovered = true;
                    }
                    if (!clockworkRecovered) clockworkRecovered = LiveCreateClockworkRestartTest.verify(level);
                    if (!factoryRecovered) {
                        if (!LiveCreateFactoryRestartTest.verify(level)) return;
                        factoryRecovered = true;
                    }
                    if (!logisticsRecovered) {
                        if (!LiveCreateLogisticsRestartTest.verify(level)) return;
                        logisticsRecovered = true;
                    }
                    if (!gantryRecovered) {
                        if (!LiveCreateGantryRestartTest.verify(level)) return;
                        gantryRecovered = true;
                    }
                    if (!clockworkRecovered) return;
                    if (!cartRecovered) {
                        if (!LiveCreateCartRestartTest.verify(level)) return;
                        cartRecovered = true;
                    }
                    LiveCreateMigrationTest.run(level);
                    CreateKineticStorageProbe.run(level.getServer().getWorldPath(LevelResource.ROOT)
                        .resolve("endless-live-allocator-probes"));
                    // Require exact persistence and native machine APIs across sparse boundaries.
                    LiveCreateContraptionSerializationTest.run(level);
                    LiveCreateExpandedMachinesTest.run(level);
                }
                done = true;
                System.out.println(PHASE_B_PASS + " freshJvm=true");
            } else {
                throw new IllegalArgumentException("unknown cold-restart phase: " + phase);
            }
        } catch (Throwable t) {
            done = true;
            System.out.println(FAIL_MARKER + " phase=" + phase + " error=" + t);
            t.printStackTrace();
            throw t instanceof RuntimeException ? (RuntimeException) t : new RuntimeException(t);
        }
    }

    private static final int REMOTE = 128;
    private static final long REMOTE_KEY = ChunkPos.asLong(REMOTE, REMOTE);
    private static final List<BlockPos> HOPPERS = List.of(
        new BlockPos(2052, 160, 2052), new BlockPos(2052, -1_000_000, 2052),
        new BlockPos(2052, 1_000_000, 2052));
    private static int gridStart = -1;
    private static int started = -1;
    private static boolean released;
    private static boolean revisiting;
    private static boolean ticketDone;

    /** Exercise real hopper transfers and scheduled lamp shutoff away from spawn and the client. */
    private static void ftb(ServerLevel level, BlockPos pos, String operation) throws ReflectiveOperationException {
        Class.forName("com.nstut.endless.testing.FtbTicket")
            .getMethod("check", ServerLevel.class, BlockPos.class, String.class).invoke(null, level, pos, operation);
    }

    private static void c2Terrain(ServerLevel level, boolean seed) {
        var chunk = level.getChunk(REMOTE, REMOTE);
        require(chunk.getSections().length == 40 && chunk.getMinBuildHeight() == -192,
            "unexpected C2Chunk dedicated layout");
        int nonAir = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (!chunk.getBlockState(new BlockPos(REMOTE * 16 + x, 0, REMOTE * 16 + z)).isAir()) nonAir++;
            }
        }
        require(nonAir > 0, "C2Chunk generated only air at Y 0");
        for (int y : new int[]{-193, -192, -65, 320, 447, 448}) {
            BlockPos edge = new BlockPos(2060, y, 2060);
            if (seed) level.setBlockAndUpdate(edge, Blocks.GOLD_BLOCK.defaultBlockState());
            require(level.getBlockState(edge).is(Blocks.GOLD_BLOCK), "lost C2Chunk seam at " + edge);
        }
    }

    private static boolean remoteTicketReady(ServerLevel level, String phase) throws Exception {
        boolean modTicket = Boolean.getBoolean("endless.test.ftb");
        if (ticketDone) return true;
        boolean restart = phase.equalsIgnoreCase("B");
        boolean ae2 = Boolean.getBoolean("endless.test.ae2Grid");
        require(ticks < 900, "remote ticket timeout phase=" + phase + " released=" + released);
        if (released) {
            if (level.getChunkSource().hasChunk(REMOTE, REMOTE)) return false;
            if (!EndlessVerticalEngine.world(level).loadedPageYs(REMOTE, REMOTE).isEmpty()) return false;
            if ((modTicket || ae2) && !revisiting) {
                if (modTicket) ftb(level, HOPPERS.get(0), "reacquire");
                else require(level.setChunkForced(REMOTE, REMOTE, true), "ticket restore failed");
                revisiting = true;
                released = false;
                started = gridStart = -1;
                return false;
            }
            if (Boolean.parseBoolean(System.getenv("ENDLESS_C2_DEDICATED"))) {
                c2Terrain(level, false);
                System.out.println("ENDLESS_C2_REMOTE_PASS phase=B sections=40 evicted=true");
            }
            System.out.println((modTicket ? "ENDLESS_FTB" : "ENDLESS_REMOTE") + "_TICKET_B_PASS unloaded=true");
            ticketDone = true;
            return true;
        }
        if (modTicket) {
            if (ticks == 10) ftb(level, HOPPERS.get(0), restart ? "reload" : "claim");
        } else {
            if (ticks == 10 && !restart) level.setChunkForced(REMOTE, REMOTE, true);
            if (Boolean.parseBoolean(System.getenv("ENDLESS_ACTIVE_CREATE"))
                    && !LiveCreateMovingRestartTest.awaitActive(level, restart)) return false;
            require(level.getForcedChunks().contains(REMOTE_KEY), "remote ticket missing in " + phase);
        }
        require(level.players().stream().noneMatch(p -> p.distanceToSqr(2052, p.getY(), 2052) < 1024 * 1024),
            "player too close to isolate remote ticket");
        if (!level.getChunkSource().isPositionTicking(REMOTE_KEY)) return false;
        if (ae2 && started < 0) {
            var check = Class.forName("com.nstut.endless.testing.AeGrid")
                .getMethod("tick", ServerLevel.class, BlockPos.class, String.class, int.class);
            if (gridStart < 0) {
                gridStart = ticks;
            } else if (!revisiting && ticks == gridStart + 1
                    && !level.getChunkSource().isPositionTicking(ChunkPos.asLong(0, 0))) {
                // Teleporting to the terminal requests its chunk asynchronously.
                // Keep the overall timeout running while the player ticket propagates.
                gridStart = ticks;
                return false;
            }
            for (BlockPos pos : HOPPERS) check.invoke(null, level, pos.south(6), revisiting ? "revisit" : phase, ticks - gridStart);
            if (ticks - gridStart < (revisiting ? 40 : 120)) return false;
        }
        if (started < 0) {
            started = ticks;
            if (Boolean.parseBoolean(System.getenv("ENDLESS_C2_DEDICATED"))) {
                c2Terrain(level, !restart);
                if (!restart) System.out.println("ENDLESS_C2_REMOTE_PASS phase=A sections=40");
            }
            for (BlockPos pos : HOPPERS) {
                if (modTicket) ftb(level, pos, "edit");
                if (!restart) {
                    level.setBlockAndUpdate(pos.below(), Blocks.BARREL.defaultBlockState());
                    level.setBlockAndUpdate(pos, Blocks.HOPPER.defaultBlockState());
                }
                Container hopper = (Container) level.getBlockEntity(pos);
                Container barrel = (Container) level.getBlockEntity(pos.below());
                require(hopper != null && barrel != null && hopper.isEmpty()
                    && barrel.countItem(Items.DIAMOND) == (revisiting ? 2 : restart ? 1 : 0), "bad initial inventory " + pos);
                hopper.setItem(0, new ItemStack(Items.DIAMOND));
                hopper.setChanged();
                BlockPos lamp = pos.offset(3, 0, 0);
                level.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState()
                    .setValue(BlockStateProperties.LIT, true));
                level.scheduleTick(lamp, Blocks.REDSTONE_LAMP, 4);
            }
            return false;
        }
        if (ticks - started < 40) return false;
        for (BlockPos pos : HOPPERS) {
            Container hopper = (Container) level.getBlockEntity(pos);
            Container barrel = (Container) level.getBlockEntity(pos.below());
            require(hopper.isEmpty() && barrel.countItem(Items.DIAMOND) == (revisiting ? 3 : restart ? 2 : 1),
                "remote transfer lost or duplicated an item at " + pos);
            require(!level.getBlockState(pos.offset(3, 0, 0)).getValue(BlockStateProperties.LIT),
                "scheduled lamp tick did not run at " + pos);
        }
        if (restart) {
            if (revisiting) System.out.println("ENDLESS_REVISIT_PASS mod=" + (modTicket ? "ftb" : "ae2")
                + " pagesEvicted=true barrels=3");
            if (modTicket) ftb(level, HOPPERS.get(0), revisiting ? "release" : "pause");
            else require(level.setChunkForced(REMOTE, REMOTE, false), "ticket removal failed");
            released = true;
            return false;
        }
        System.out.println((modTicket ? "ENDLESS_FTB" : "ENDLESS_REMOTE") + "_TICKET_A_PASS");
        ticketDone = true;
        return true;
    }

    private static void forceFixtureChunk(ServerLevel level) {
        level.setChunkForced(0, 0, true);
        if (Boolean.getBoolean(CREATE_PROPERTY)) { level.setChunkForced(2, 2, true); level.setChunkForced(6, 4, true); level.setChunkForced(8, 4, true); }
        require(level.getForcedChunks().contains(fixtureChunkKey()),
            "could not force-load cold-restart fixture chunk 0,0");
    }

    private static boolean fixtureReady(ServerLevel level) {
        long chunkKey = fixtureChunkKey();
        boolean tickEligible = level.areEntitiesLoaded(chunkKey)
            && level.getChunkSource().isPositionTicking(chunkKey)
            && (!Boolean.getBoolean(CREATE_PROPERTY) || (level.areEntitiesLoaded(ChunkPos.asLong(2, 2))
                && level.getChunkSource().isPositionTicking(ChunkPos.asLong(2, 2))
                && level.areEntitiesLoaded(ChunkPos.asLong(6, 4)) && level.getChunkSource().isPositionTicking(ChunkPos.asLong(6, 4))
                && level.areEntitiesLoaded(ChunkPos.asLong(8, 4)) && level.getChunkSource().isPositionTicking(ChunkPos.asLong(8, 4))));
        if (!tickEligible) {
            require(ticks < 610,
                "cold-restart fixture chunk never entered vanilla ticking state" + fixtureChunkStatus(level));
            return false;
        }
        if (fixtureTickEligibleAt < 0) fixtureTickEligibleAt = ticks;

        if (!Boolean.parseBoolean(System.getProperty(CREATE_PROPERTY, "false"))) return true;
        if (createNetworksInitialized(level)) return true;

        require(ticks < fixtureTickEligibleAt + 200,
            "Create generators did not initialize after fixture chunk became tick-eligible" + fixtureChunkStatus(level));
        return false;
    }

    private static boolean createNetworksInitialized(ServerLevel level) {
        try {
            Object motorA = level.getBlockEntity(createMotorA());
            Object motorB = level.getBlockEntity(createMotorB());
            if (motorA == null || motorB == null) return false;
            Class<?> kineticClass = Class.forName("com.simibubi.create.content.kinetics.base.KineticBlockEntity");
            Long networkA = (Long) kineticClass.getField("network").get(motorA);
            Long networkB = (Long) kineticClass.getField("network").get(motorB);
            return networkA != null && networkB != null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not inspect Create kinetic readiness", e);
        }
    }

    private static long fixtureChunkKey() {
        return ChunkPos.asLong(0, 0);
    }

    private static String fixtureChunkStatus(ServerLevel level) {
        long chunkKey = fixtureChunkKey();
        String status = " gameTime=" + level.getGameTime()
            + " entitiesLoaded=" + level.areEntitiesLoaded(chunkKey)
            + " positionTicking=" + level.getChunkSource().isPositionTicking(chunkKey)
            + " shouldTickBlocks=" + level.shouldTickBlocksAt(chunkKey)
            + " forced=" + level.getForcedChunks().contains(chunkKey);
        if (Boolean.getBoolean(CREATE_PROPERTY)) for (int x : new int[] {2, 6, 8}) {
            int z = x == 2 ? 2 : 4; long key = ChunkPos.asLong(x, z);
            status += " chunk=" + x + "," + z + " entitiesLoaded=" + level.areEntitiesLoaded(key)
                + " positionTicking=" + level.getChunkSource().isPositionTicking(key)
                + " forced=" + level.getForcedChunks().contains(key);
        }
        return status;
    }
    private static void prepare(ServerLevel level) {
        require(level.setBlock(glowPos(), Blocks.GLOWSTONE.defaultBlockState(), 3), "cold-restart glowstone write failed");
        // Vanilla tickChunk freezes exposed water at the motion-blocking surface.
        // Sparse altitude makes this source cold even in otherwise warm biomes.
        // Enclose it so weather/flow cannot change the persistence oracle while
        // the real client joins, saves, disconnects and restarts the server.
        for (var direction : net.minecraft.core.Direction.values())
            require(level.setBlock(waterPos().relative(direction), Blocks.STONE.defaultBlockState(), 3),
                "cold-restart water enclosure write failed");
        require(level.setBlock(waterPos(), Blocks.WATER.defaultBlockState(), 3), "cold-restart water write failed");
        require(level.setBlock(chestPos(), Blocks.CHEST.defaultBlockState(), 3), "cold-restart chest write failed");
        require(level.setBlock(powerPos(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3), "cold-restart redstone source write failed");
        require(level.setBlock(lampPos(), Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true), 3),
            "cold-restart lamp write failed");
        require(level.setBlock(poiPos(), Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD), 3),
            "cold-restart POI write failed");
        prepareCreateIfRequested(level);
    }

    private static void verify(ServerLevel level) {
        require(level.getBlockState(glowPos()).is(Blocks.GLOWSTONE), "cold-restart sparse block missing");
        for (var direction : net.minecraft.core.Direction.values())
            require(level.getBlockState(waterPos().relative(direction)).is(Blocks.STONE),
                "cold-restart water enclosure missing direction=" + direction);
        require(level.getFluidState(waterPos()).isSource(),
            "cold-restart sparse fluid missing state=" + level.getBlockState(waterPos()));
        require(level.getBlockState(chestPos()).is(Blocks.CHEST) && level.getBlockEntity(chestPos()) != null,
            "cold-restart sparse block entity missing");
        require(level.getBlockState(powerPos()).is(Blocks.REDSTONE_BLOCK), "cold-restart redstone source missing");
        require(level.getBlockState(lampPos()).is(Blocks.REDSTONE_LAMP)
                && level.getBlockState(lampPos()).getValue(BlockStateProperties.LIT),
            "cold-restart lit redstone lamp state missing");
        require(level.getBrightness(LightLayer.BLOCK, glowPos()) >= 15, "cold-restart sparse light state missing");
        boolean poi = level.getPoiManager().findClosest(
            holder -> holder.is(PoiTypes.HOME), poiPos(), 1, PoiManager.Occupancy.ANY).filter(poiPos()::equals).isPresent();
        require(poi, "cold-restart sparse POI missing");
        verifyCreateIfRequested(level);
    }

    private static void prepareCreateIfRequested(ServerLevel level) {
        if (!Boolean.parseBoolean(System.getProperty(CREATE_PROPERTY, "false"))) return;

        // Allocate one unused position first. If the SavedData mapping were lost
        // between JVMs, phase B would restart at sequence 0 and no longer match
        // the network IDs persisted in the two Create block entities.
        CreateKineticIdData.idFor(level, createSentinelPos());

        Block motor = BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse("create:creative_motor"));
        require(motor != Blocks.AIR, "Create creative motor missing from cold-restart runtime");
        require(createMotorA().asLong() == createMotorB().asLong(),
            "cold-restart Create motor fixtures must collide under vanilla BlockPos#asLong");
        require(level.setBlock(createMotorA(), motor.defaultBlockState(), 3),
            "cold-restart first Create motor write failed");
        require(level.setBlock(createMotorB(), motor.defaultBlockState(), 3),
            "cold-restart second Create motor write failed");
    }

    private static Path expectedIdsFile(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("endless-live-create-expected-ids.txt");
    }

    private static void persistCreateExpectedIdsIfRequested(ServerLevel level) throws IOException {
        if (!Boolean.getBoolean(CREATE_PROPERTY)) return;
        // Independent oracle, not allocator state and not regenerated in phase B.
        // Leave the actual synthetic IDs in the motors' saved NBT unchanged.
        Files.write(expectedIdsFile(level), List.of(
            Long.toString(CreateKineticIdData.idFor(level, createMotorA())),
            Long.toString(CreateKineticIdData.idFor(level, createMotorB())),
            Long.toString(CreateKineticIdData.idFor(level, createSentinelPos()))));
        System.out.println("ENDLESS_CREATE_EXPECTED_IDENTITIES_SAVED independent=true legacyOverwrite=false");
    }

    private static void verifyExpectedIds(ServerLevel level, long networkA, long networkB,
                                         long allocatedA, long allocatedB) {
        if (!"B".equalsIgnoreCase(System.getProperty(PHASE_PROPERTY, ""))) return;
        try {
            List<String> expected = Files.readAllLines(expectedIdsFile(level));
            require(expected.size() == 3, "ENDLESS_CREATE_PERSISTENCE_MISMATCH invalid independent identity checkpoint");
            long expectedA = Long.parseLong(expected.get(0));
            long expectedB = Long.parseLong(expected.get(1));
            long expectedSentinel = Long.parseLong(expected.get(2));
            require(networkA == expectedA && networkB == expectedB
                    && allocatedA == expectedA && allocatedB == expectedB
                    && CreateKineticIdData.idFor(level, createSentinelPos()) == expectedSentinel,
                "ENDLESS_CREATE_PERSISTENCE_MISMATCH phase-A identities changed"
                    + " expected=" + expectedA + "/" + expectedB
                    + " network=" + networkA + "/" + networkB
                    + " allocator=" + allocatedA + "/" + allocatedB);
        } catch (IOException | NumberFormatException e) {
            throw new IllegalStateException("ENDLESS_CREATE_PERSISTENCE_MISMATCH independent identity checkpoint unreadable", e);
        }
    }

    private static void verifyCreateIfRequested(ServerLevel level) {
        if (!Boolean.parseBoolean(System.getProperty(CREATE_PROPERTY, "false"))) return;
        try {
            Object motorA = level.getBlockEntity(createMotorA());
            Object motorB = level.getBlockEntity(createMotorB());
            require(motorA != null && motorB != null,
                "cold-restart Create motor block entities missing");

            Class<?> kineticClass = Class.forName("com.simibubi.create.content.kinetics.base.KineticBlockEntity");
            Long networkA = (Long) kineticClass.getField("network").get(motorA);
            Long networkB = (Long) kineticClass.getField("network").get(motorB);
            require(networkA != null && networkB != null && !networkA.equals(networkB),
                "cold-restart Create generator networks are missing or aliased"
                    + " networkA=" + networkA + " networkB=" + networkB);

            long allocatedA = CreateKineticIdData.idFor(level, createMotorA());
            long allocatedB = CreateKineticIdData.idFor(level, createMotorB());
            verifyExpectedIds(level, networkA, networkB, allocatedA, allocatedB);
            require(networkA.longValue() == allocatedA && networkB.longValue() == allocatedB,
                "cold-restart Create SavedData identity does not match persisted block-entity networks"
                    + " networkA=" + networkA + " allocatedA=" + allocatedA
                    + " networkB=" + networkB + " allocatedB=" + allocatedB);

            Object objectA = kineticClass.getMethod("getOrCreateNetwork").invoke(motorA);
            Object objectB = kineticClass.getMethod("getOrCreateNetwork").invoke(motorB);
            require(objectA != objectB, "cold-restart Create generators resolved to the same KineticNetwork");

            System.out.println(CREATE_KINETIC_PASS
                + " phase=" + System.getProperty(PHASE_PROPERTY, "")
                + " networkA=" + networkA + " networkB=" + networkB);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not verify Create kinetic state during cold restart", e);
        }
    }

    private static int lowerY() { return EndlessHeights.getMinBuildHeight() + 16; }
    private static int upperY() { return EndlessHeights.getMaxBuildHeight() - 17; }
    private static BlockPos glowPos() { return new BlockPos(0, lowerY(), 10); }
    private static BlockPos waterPos() { return new BlockPos(1, upperY(), 10); }
    private static BlockPos chestPos() { return new BlockPos(2, lowerY(), 10); }
    private static BlockPos powerPos() { return new BlockPos(4, upperY(), 10); }
    private static BlockPos lampPos() { return new BlockPos(5, upperY(), 10); }
    private static BlockPos poiPos() { return new BlockPos(6, lowerY(), 10); }
    private static BlockPos createSentinelPos() { return new BlockPos(7, upperY() - 8192, 10); }
    private static BlockPos createMotorA() { return new BlockPos(8, upperY() - 4096, 10); }
    private static BlockPos createMotorB() { return createMotorA().above(4096); }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
