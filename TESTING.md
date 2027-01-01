# Endless verification

Run `python tools/jenkins.py validate` for the five builds, metadata, packaging and Python tests. The Gradle `testHarness` task supplies its installed distribution to the isolated repository routing test. Direct Python discovery skips that test unless `ENDLESS_TEST_GRADLE` is set.


Jenkins runs the `nstutEndless` shared pipeline from NsTut-CICD. It requires all
five packages, live scenarios and renderer captures on the same clean revision.
Use a fresh checkout for `python3 tools/jenkins.py validate`, then `live`, `render`
and `bundle`. Only verified default-branch version bumps are release candidates. A build, a successful login, or a representation smoke
test alone does not certify real player interaction at large heights.

## Historical renderer acceptance for PR #32 (2026-10-30)

At exact head `ab6577959154aec7c8427f0933c474b40c18240b`, [Renderer smoke](https://github.com/UpperMoon0/Endless/actions/runs/41092617706) and [Validate](https://github.com/UpperMoon0/Endless/actions/runs/41092617620) succeeded. [Live join](https://github.com/UpperMoon0/Endless/actions/runs/41092617749) **failed overall**; this renderer-only evidence is not a release gate pass. The first returned page of live-join jobs cannot establish which later matrix cell failed.

| Minecraft / loader | Native framebuffer backend lanes | Explicit override artifact IDs |
| --- | --- | --- |
| Forge 1.20.1 | Embeddium, Oculus, Oculus 1.7.0 | Oculus `vVuYfukI` |
| Fabric 1.20.1 | Embeddium, Sodium, Iris | Default preview resolution |
| Fabric 1.21.1 | Sodium, Sodium 0.8, Iris | Sodium `SMxNOGZ6` |
| NeoForge 1.21.1 | Embeddium, Sodium, Iris, Sodium 0.8 | Sodium `uMOpc5uV` |
| NeoForge 26.1.2 | Sodium, Iris | Default preview resolution |

These are the exact 15 workflow lanes, not a blanket certification of renderer families. For lanes without an override, the preview build resolves the renderer dependency; do not infer a numeric version from its family name. Preserve per-lane installed-mod versions, SHA-256 provenance, screenshots, measurements, and clean exact-head `pass.json` from the linked run as the pinned evidence record. The runner requires negative/positive sparse-height fixtures, edit/rebuild and reload, and real native framebuffer captures. The checks do **not** establish arbitrary shaderpack/modpack support, sustained performance, or closure of renderer correctness issues #8–#10. The earlier live-join failure is historical, not a current release blocker: at exact head `015e91ded2dbf29135b1138b2e2305a3c8b076f3` on 2026-10-31, [Renderer smoke](https://github.com/UpperMoon0/Endless/actions/runs/41156080316), [Validate](https://github.com/UpperMoon0/Endless/actions/runs/41156080308), and [Live join](https://github.com/UpperMoon0/Endless/actions/runs/41156080300) all completed successfully. These receipts certify only their explicitly exercised scenarios, not all modpacks or renderer correctness issues #8–#10. The default-preview renderer pins in the build scripts are Fabric 1.20.1 Embeddium `kJkE9dfS` (Sodium override `OihdIimA`), Fabric 1.21.1 Sodium `u1OEbNKx`, NeoForge 26.1.2 Sodium `zg4YQ9EL`, and Forge 1.20.1 Embeddium `UTbfe5d1`. These are Modrinth artifact IDs, **not** independently verified numeric release versions or installed-jar SHA-256 hashes; see the [current numeric renderer matrix](docs/Embeddium-Compatibility.md) for the later local artifact checks. Historical Actions results do not certify the current Jenkins revision.

## Layers

| Layer | Coverage | Cost control |
| --- | --- | --- |
| Core | Shared/versioned JUnit storage, codec, config, logical/dense geometry and migration regressions; NeoForge-backed allocator test | `testAllVersions`; loader storage is not mocked |
| Harness | Scenario selection, marker failures, commit receipts, concurrent-run exclusion and failure evidence | Python standard library, no game boots |
| Extended gameplay | Commands, boundaries, blocks/fluids/block entities, POIs, lighting, scheduled mechanics, persistence reload, Waystones, navigation, real client place/break and acknowledged prediction | Shared small fixtures at both edges |
| Million gameplay | The same complete gameplay assertions in `[-1,048,576, 1,048,576)` | Reuses the extended scenario; bounded X/Z and vertical windows |
| Representation envelope | Sparse access, POIs and page packet/storage round trips near ±8,000,000 | Lightweight smoke, no full-height scans |
| Cold restart | Blocks, fluids, block entities, redstone, light and POIs near ±8,000,000 after a fresh server JVM | Two launches reuse only that scenario's saved world |
| Same-JVM rejoin | Automated save/close/reopen in one client JVM on both a migrated legacy Y=1,000,000 save and a fresh +/-8M world at Y=6,000,000; generic block-entity registration, completed render-section membership and visible ordinary solid meshes at distance 12; dense canary preservation | Shell/CI launches the self-driving graphical client; no manual navigation |
| Create compatibility | Pinned Forge 1.20.1 / Create 6.0.8 and NeoForge 1.21.1 / Create 6.0.11: rails, kinetic identity, independent fresh-JVM persistence, connected legacy migration, corrupt-storage refusal, and exact mounted-contraption disk/spawn serialization, client interaction, and machine lifecycle boundary regressions | Two existing scenarios per supported Create target; extra probes stay inside cold restart |
| Compatibility baselines | Vanilla-range Endless server and genuine vanilla server, including stale client range reset | No gameplay compatibility dependencies |

The live matrix contains **62 required cells**, including two active bearing cases, eight two-JVM train cases, a weather comparison and NeoForge FTB, AE2 and C2Chunk restart cells and C2Chunk and map rejoin cells, 18 Fabric/Forge 1.20.1 cells, four Create compatibility/cold-restart cells, eleven native Create gameplay cells, two survival player-workflow cells, two train-workflow cells, three port-runtime cells for Fabric 1.21.1 / NeoForge 1.21.1 / NeoForge 26.1.2, and six same-JVM rejoin cells across all three modern targets. The rejoin pair per modern target covers both the migrated 254-section legacy dense layout at Y=1,000,000 and the exact fresh full-envelope regression at Y=6,000,000 with render distance 12. Each rejoin creates the world, installs multiple vanilla block-entity types, saves and shuts down the integrated server, waits for the exact server thread to release the world lock, reopens the same save in the same client JVM, and requires every block entity to appear in a completed render section without interaction. Block-entity evidence uses full XYZ coordinates rather than vanilla's packed `BlockPos.asLong()` representation. The dense canary must also survive and render again.

The harness launches graphical clients itself. Linux uses `xvfb-run` when `DISPLAY` is absent. On Windows, a service-session runner discovers the active logged-in desktop and launches the self-driving client there with Windows session APIs; no keyboard, mouse, menu navigation, or manual client launch is part of the test. The scenario list in `tools/live_join_test.py` generates both the CI matrix and the receipt requirements, preventing the gate from silently omitting a new scenario.
Jenkins validates and packages once, then schedules eight independently admitted workers. Run
`python tools/jenkins.py plan --workers 8` to inspect the assignments. Each worker runs
`python tools/jenkins.py shard --workers 8 --index N` in its own clean checkout, where N is
zero-based. A worker reuses one loopback port and runs its cases sequentially. The plan
groups by loader to limit dependency setup. Each restart pair, control and native assertion
stays with its case. Scheduling weights are estimates and do not change test timeouts.

Jenkins cancels sibling workers on failure. Standalone `live` and `render` runs still collect
independent failures. The collector checks the commit, worker assignment, all 62 live results,
15 unique pinned renderer receipts and ten captures each before bundling the validated jars.
The 640x360 Overworld captures check chest-colored pixels left of the fixture marker and require those pixels to disappear after removing the chest. This check uses the default textures and disabled shaders. It excludes the Nether and custom shader runs.
The additional Y -1,000,000 and dense Y 192 frames reuse the existing world. Each sparse native snapshot must contain a water source.
The return capture requires a same-client world reopen and the restored chest at Y 321 before renderer reload. Only receipts and jars move to the collector. Each worker archives its own logs and captures.
Successful cases retain process logs. Failed cases also retain extra game diagnostics.

## Compatibility investigations

These are development checks. The full matrix must still pass at the release revision.

| Mod or feature | Reproduction and outcome |
| --- | --- |
| Build limits | Fabric 1.20.1 `far-envelope` placed and reloaded both endpoints. Writes at -8,000,001 and 8,000,000 failed without changing adjacent blocks or their packed aliases. |
| Force-loading | Fabric 1.20.1 `cold-restart` and NeoForge 21.1.228 `ftb-cold-restart` passed locally. The latter uses FTB Chunks 2101.1.25, Teams 2101.1.12, Library 2101.1.41 and Architectury 13.0.12. The owner claimed chunk (128,128) and the FTB protection API allowed editing and interaction. Both tests require exactly one additional diamond per hopper/barrel pair at 160 and +/-1,000,000 in each JVM, lamp shutoff, persistence and unload after ticket release. Before and after restart the owner placed and broke glass through the native item and game-mode paths at all three heights. The FTB API denied edits and interactions to a nonmember NeoForge fake player. After restart, a second client with a distinct offline identity joined. The protection API denied interaction and editing at each height. Its server game mode failed to break the owner’s glass and the owner then removed it. The owner was online throughout this check. The test retains the claim, removes the force ticket, waits for unload and page eviction, then forces the column again and repeats the protection and transfer checks. |
| Nether rain | Fabric Loader 0.16.14, Minecraft 1.20.1. The `weather-compare` case ran two fresh dedicated worlds, with and without Endless 0.10.1, no Waystones, Balm, shaders or weather mods. Nether biomes were dry at 96, 160 and 512. Logging back in at 512 produced a global rain level of 1.0 in both runs. Neither produced precipitation draw calls or rain sound calls there. Overworld controls drew precipitation and issued rain sounds before and after the Nether visit. This checks the renderer and audio calls, not other shader packs. |
| AE2 | NeoForge 21.1.228, AE2 19.2.20, GuideME 21.1.22. The actual `ChunkLoadState` save/load test reduced four owners to two before the fix. High owners now use XYZ triples alongside the legacy array. Previously truncated owners cannot be reconstructed. The `ae2-cold-restart` case stores one 1k cell per ME Drive at 160 and +/-1,000,000. In each JVM the drive went offline when its energy acceptor was removed and came back online in the creative energy cell's grid after replacement. Inserted 7, 11 and 13 diamonds respectively through network storage, checked inaccessibility while partitioned, and extracted the exact stacks after restart, ticket release, page eviction and reacquisition. Both stock menu position codecs decoded Y 1,000,000 as 576. Both native AE2 locators use the existing Endless protocol 7 position codec. The dedicated test exercises nine heights for each locator and checks the following packet byte. A real ME terminal on a glass cable displayed 17 emeralds in the client repository at Y 1,000,000 before and after a dedicated server restart. |
| Xaero | On 1.21.1 the Minimap 26.6.0 waypoint object retains signed int Y. Its text writer and parser use decimal integers. World Map 1.47.0 delegates waypoint Y to Minimap. Its stock `MapBlock.setHeight` returned 16,960 for 1,000,000. The version-specific adapter keeps both signed heights and distinguishes pixels spaced 65,536 apart while a tile is resident. The map probe checks distinct pixels at identical local coordinates in opposite chunks, both fluid accessors, and the cave floor at -68 when the scan starts at -63. The native terrain entry stores signed 12-bit height and one byte for a different top. An optional `endless/heights-v1` ZIP entry corrects lossy pixels on multiplayer region reload. Its checksum binds it to the original entry. Older readers use the first entry and discard corrections if they rewrite the region. Both automatic cave selectors use a bounded scan of 64 blocks above sparse players once the native permission and mode checks pass. The writers cap each sparse surface or cave descent at 256 blocks. Transparent layers separated by larger gaps can hide the lower terrain. The probe samples the native World Map surface and both cave floors. It round-trips 256 pixels through the native multiplayer ZIP format in an integrated client, checks both cursor heights after reopening, then removes, overwrites and resets them. The pinned World Map and Minimap UI uses an out-of-range value for missing pixels to keep Y 32,767 usable. The archive fixture includes both 32,766 and 32,767, and World Map must teleport to 32,767. The separate low-resolution texture cache can lose corrections until terrain is refreshed. A real integrated client recovered all five waypoints after reopening. After rejoin, the native waypoint-list actions for both Xaero and JourneyMap move the client to the saved positive and negative million-height points. The probe invokes the actions directly. |
| JourneyMap | NeoForge 1.21.1, JourneyMap 6.0.12. The automatic ceiling check skips empty sparse sections below an invisible barrier at Y 1,000,016. The actual `WaypointPos` JSON codec round-trips +/-1,000,000. Reproduced native teleport readiness rejecting Y -1,000,000 in the Overworld. The version-specific adapter checks the negotiated logical range and leaves the original dimension check and command permissions in place. The `maps-probe` integrated client saved and reopened JourneyMap and Xaero waypoints at the same X/Z at Y 64, 4160, +/-1,000,000 and 6,000,000 and checked each name, count and Y. Both sessions required native readiness at all five points and rejection of a Nether waypoint and both out-of-range controls. The native surface renderer selects the highest roof at Y 1,000,016 when the player moves below it. The cave renderer samples gold floors at Y 1,000,005 and -999,995 in the same column before and after reopening. The test reads native image pixels and block heights. With an isolated glass roof at 1,000,016 the surface and strata scans skip empty space to reach the gold block at Y 200. The probe rejects more than 2,048 position lookups on that column. |
| C2Chunk | Fabric 1.20.1 and 1.21.1 also overlap but remain untested. C2Chunk generates the dense sections saved in the normal chunk data. Endless stores sparse pages outside that span separately. NeoForge 0.0.6 overwrites the same height predicate as Endless, using +/-2,000,000, and changes chunk and generator heights. The original 24-section assertion was specific to vanilla. With C2Chunk configured for [-128,384), `c2chunk-probe` requires precisely 32 sections and checks the terrain canary. Gold blocks at -129, -128, -65, 320, 383 and 384 survived reopening. At Y 6,000,000 server placement, sparse save, integrated server shutdown, reopening, client block entity rendering and the dense terrain check passed. The dedicated restart case uses [-192,448), verifies 40 sections and nonempty generated terrain at Y 0 on seed 12345, and checks six seam markers after a JVM restart, ticket release, eviction and reload. The global range changes to [-128,384) between boots. Endless checks the saved world range after C2Chunk loads it. With C2Chunk enabled, the client terrain bounds must match the saved world, even when the client uses default settings. |
| Aeronautics | For NeoForge 21.1.228, use Aeronautics 1.3.2, Sable 2.0.7 and Create 6.0.11-312 for investigation. Aeronautics 1.3.3 requires NeoForge 21.1.247 or later. The dedicated server started. The base Create control passed client interaction, rotation and sound checks. The development client failed during Registrate initialization. The packaged client and dedicated server passed. Stock Sable removed the test craft at 1,000,000. On Sable 2.0.7 Endless expands each stock removal bound (-10,000 and 100,000) to include the active logical range. Nondefault values stay in force. The test glues a wooden propeller to a barrel, uses Simulated assembly and Sable physics teleports to 324, 1,000,000, -80, -1,000,000 and 160, then disassembles and verifies seven emeralds and an empty plot anchor. With `python tools/packaged_create.py neo --airborne` a seated player crosses both seams under Sable velocity. The server saves the craft at 1,000,000, checks its UUID and pose immediately on restart and holds it while the client rejoins. Both sessions require a vertex buffer draw from the craft at its high render pose. The server checks that the rider remains on the craft’s own seat during flight. The second session checks a draw at the negative million-height pose, a gravity landing on a stone platform with the rider seated and seven emeralds after disassembly. Million-block test teleports can trigger Sable's oversized swept-box warning. Pilot controls and propulsion remain unverified. |
| Create | Existing Forge 6.0.8-289 and NeoForge 6.0.11-312 cases require real extra water-wheel crack positions, independent simultaneous aliases, removal and retargeting. The nine train cases exercise scheduled trips in one JVM. During travel the client requires the Flywheel carriage structure, visible render distance and light section bounds derived from the moving carriage. The elevator visual must include the pulley and belt sections at offsets 0, 1, 15, 16 and 33 at Y 320 and ±1,000,000. The restart suite checkpoints a paused schedule on a two-seat train, retains the seated pig across shutdown, verifies the same player rejoined near the train and explicitly boards the player again. Native signal occupancy and clearing, delivery, disassembly, the player, train and pig UUIDs, seven diamonds and seven addressed emeralds are required. All four restart heights passed locally on both loaders. The active-bearing scenario unloads running glue, chassis and sticker assemblies and reloads them before restarting the server. Five assemblies include a sticker at 319 carrying a chest at 320. The test checks rotation over ten ticks on initial load, revisit and restart, actor presence, kinetic network state, mounted storage and seven diamonds after disassembly. Both loaders passed locally. The test accepts each of the four possible stop angles and requires exactly four blocks, one chest and an opposing drill. After restart the client checks the shaft and elevator visuals left beside the station without calling Flywheel queueAdd. The moving train test compares a 16 by 16 grid of framebuffer samples with the structure shown, hidden and restored. At least 64 samples must change and recover. This checks a rider camera with the native renderer. Other viewpoints and shader combinations need separate coverage. |

Run the native storage tests with
`./gradlew :neoforge-1.21.1:test -Pae2Test -PmapTest --tests '*Ae2TicketTest' --tests '*MapHeightTest'`.
Run individual gameplay cases with `python tools/live_join_test.py --target <loader-version> --scenario <case>`.
The separate `python tools/probe_addons.py c2chunk`, `maps` and `aeronautics` probes use disposable
run directories. A startup or control-world pass alone cannot certify compatibility.

### Packaged Create checks

On Windows, use the official installers for Forge 47.4.0 and NeoForge 21.1.228.
Install client and server into separate `build/native/<loader>/client` and
`build/native/<loader>/server` folders where loader is `forge` or `neo`.
Use a fresh launcher profile directory. The test uses local Gradle caches
for pinned mods and Fabric Loom assets, with no account data. Run validation
first to populate `build/distribution`. Run with Java 17 for Forge and 21
for NeoForge. Both packaged client/server pairs passed the Create gameplay
markers, including native crack positions using the runtime-mapped renderer.

- `python tools/packaged_create.py forge`
- `python tools/packaged_create.py neo --aeronautics`

## Page-discovery saturation regressions

`PageWindowScanTest` runs the production discovery cursor and `FairWorkQueue`
at the real 256-page backlog, 16-chunk discovery and eight-page/player drain
limits. Stationary players at view distances 4, 8 and 12 must receive every
expected page exactly once, without movement or refresh. Additional cases
enqueue chunk-send notifications after the scan finishes with 254, 255 or 256
pages already queued; rejected pages and duplicate partial notifications retain
their cursors. Unloaded-then-loaded chunks, stale notification pruning and the
chunk-inspection budget are also covered. All three runtime bridges use this
shared discovery implementation. These are algorithm regressions, separate from
native multiplayer/teleport and populated-page latency measurements.

The dependency-free `PageWindowScanChecks` test fixture can also be compiled
alongside `PageWindowScan` and `FairWorkQueue` and run directly with Java.

## Void-fog regressions

`LogicalFogFloorTest` reproduces the dense-floor blackout at Y=-448 and verifies
the configured logical boundary, its existing 32-block fade, a vanilla-range
control, inactive legacy worlds with stale extended configuration, and narrowed
positive-height ranges. It checks both the 1.20/1.21 visibility calculation and
26.1's inverse darkness calculation. The production hooks are client-only:
`FogRenderer.setupColor`/`ClientLevel.getMinBuildHeight` on 1.20.1 and 1.21.1,
and `renderer.fog.FogRenderer.computeFogColor`/`ClientLevel.getMinY` on 26.1.2.
They do not select by biome or fluid and preserve native effect handling.
These unit checks validate the floor policy and arithmetic, not framebuffer
output. Native mixin loading and rendering remain separate live checks.

A local Forge 1.20.1 integration run on 2026-10-09 loaded Tidal Terror's
independent saved deep province with Endless 0.9.3 and no downstream fog hook.
It completed five framebuffer captures and five active-water scans, including
Wastes at Y=-244/-380 and Cathedral seabed Y=-447. The deep framebuffer retained
colored water instead of the void blackout. This tour uses Creative flight and
Night Vision; it does not certify unassisted visibility, every terrain mesh,
generic air rendering, shaders, other versions' pixels or sustained performance.


## Performance regression checks

`ColumnHeightCacheTest` verifies that cached empty columns remain distinct from
unknown results, all height types are invalidated together, other local columns
and full horizontal chunk keys survive edits, and unload/reload clears old results.
The native section-light fixture additionally requires reused block/sky listeners,
real sparse emission through the adapter, and stone-to-water-to-air transitions
through every native height predicate. It prints
`ENDLESS_HEIGHT_CACHE_INVALIDATION_PASS` alongside the existing light-cache marker.

`tools/benchmark_server.py` compares official Minecraft 1.21.1 with Fabric alone,
current Endless and a candidate build. It records exact sprint ticks after warmup
in fresh JVMs with idle, native height-query and block-edit fixtures at normal Y
and sparse Y=4096. Benchmark helpers are outside production source sets.
The runner records separate counter deltas for each workload's warmup and
measured phase. Each read phase must complete its native height queries; every
edit attempt must produce all 256 queries and a native fill of exactly 2,048
blocks. Workload functions are disabled while counters are read. Normal ticks
between RCON commands can add work outside a sprint, so counter minima are
validated separately from the exact sprint CSV tick counts. Failed validation
never writes a successful result. Harness tests cover absent edit functions,
missing measured reads, and failed or partial fills even when CSVs are complete
and a later block-write probe succeeds.

The extra fill accounting changes the benchmark fixture overhead. Compare all
variants using the same runner revision; do not pool these runs with older
receipts. The historical October 14 report has not been rerun by this fix.
CPU and allocation counters cover the server thread; Windows CPU counters are
coarse, so aggregate means are useful while per-tick CPU percentiles are not.
Client frames, GC pauses, peak RAM, multiplayer and other Minecraft versions need
their own workload evidence. Do not treat this benchmark as a replacement for
the required live and renderer gates.

## Navigation regressions

One small region tests the lower and upper logical edges, both packed-Y edges,
section/page seams and a dense-world control. Each case requires an exact path
endpoint, valid node heights, walking up and down a step, an unreachable sealed
destination, airborne walking rejection, illegal-target rejection and a flying
path. Sparse empty-column normalization has a five-second watchdog; this catches
accidental scans toward a world boundary millions of blocks away. Per-case and
total timings are recorded in the server log.

The walking fixture explicitly establishes `onGround`: assigning a position
does not simulate a landing. Navigation regions expose logical bounds without
enlarging dense chunk arrays. Target normalization stays within the navigator's
local search radius.

## Client assertions and limits

Placement and breaking use the real client game mode, server packets and normal
prediction reconciliation. The client waits for separate server acknowledgements
before progressing; observing its own optimistic block state is insufficient.
The authoritative server always requires the true packed-Y alias canary to remain
unchanged. The client checks the same canary when it lies in the dense core; at the
full envelope that alias can itself be an unloaded sparse page, so pretending it
must be client-visible would be a false test. The upper client also leaves a real
player-placed stone in sparse storage; the server flushes,
evicts and reloads that page before the gameplay scenario can pass. A separate
core regression requires the loader-global page sender to survive a same-JVM
integrated-server stop/reopen lifecycle.

Render markers prove the camera-following view area, sparse render-chunk lookup,
and vanilla `LevelRenderer` neighbor graph all traversed the target high-Y section.
They **do not certify final pixels,
shader compatibility, Sodium/Embeddium, every third-party mod, or sustained
performance under a large player-built world**. Those require dedicated graphical
and workload coverage before making those release claims.

The modern rejoin scenarios also require `ENDLESS_VISIBLE_STONE_MESH_PASS`:
ordinary stone and its deepslate support in separate sections must have solid
geometry in the renderer's actual frustum-visible section list. Both run at
render distance 12. The support section has no block entities, preventing a
special block-entity rebuild from masking missing ordinary terrain rendering.
This catches the 26.1.2 visibility-tree regression: at render distance >= 8,
vanilla anchored the tree at the dense world bottom while Endless's section grid
followed the high-Y camera. Traversal and even forced compilation could pass
while the tree culled the geometry. The tree now follows the camera as well.
These checks verify drawable geometry and visibility selection, not final pixels.

Page updates dirty only the affected page and neighboring sections instead of
recreating the entire renderer. The live harness uses a four-chunk view distance
and bounded startup/gameplay deadlines. Across the live placement probes, an
acknowledged AIR observation gets 40 client ticks to settle before another
placement is attempted, up to three attempts. Each attempt and the subsequent
break require fresh prediction acknowledgements; persistent rejection still
fails. The harness never retries a failed assertion or weakens required markers. Only a transport/startup failure before any Endless verification progress can receive one retry; a phase-B retry preserves the saved phase-A world.

## Create review regressions

Both `create-compat` lanes require `ENDLESS_CREATE_ROTATION_SYNC_PASS` from the real graphical client. The fixture creates stopped Flywheel visuals for three 200-block vertical shaft lines: Y=207..406 crossing the dense-height boundary, and positive/negative million-scale Y controls. It sends native block-entity packets through `ClientPacketListener` to start at 16 RPM, reverse to -32, stop, and restart at 64. Every shaft must have matching block-entity speed and actual Flywheel instance rotation speed, with a common phase along each line. The test never queues visual updates itself after the initial stopped visual; Create's native client packet callback must refresh the instances. Client-only fixtures run in the disposable live-test world and are removed on success. This checks the data supplied to the instanced renderer, rather than claiming pixel-level image verification or testing server propagation in this particular fixture; the existing server kinetic fixture separately covers propagation.

Persistent client placement uses the same bounded acknowledgement/settlement checks as the breakable placement fixture. An acknowledgement arriving before the sparse page update does not immediately trigger a retry. If a delayed authoritative stone update arrives after a retry decision but before redispatch, the prior acknowledged attempt is accepted; a new dispatch still requires its own acknowledgement. Persistent air still fails after three attempts, and unexpected blocks are never overwritten to force a pass.

The Create cold-restart gate first saves two isolated generators whose positions alias under `BlockPos.asLong()`, plus an unused sentinel allocation. Phase A leaves the synthetic network IDs intact in block-entity NBT and writes an independent three-ID checkpoint. The harness makes a disposable copy of that world, removes only the allocator, starts a fresh phase-B JVM, and requires `ENDLESS_CREATE_PERSISTENCE_MISMATCH`. An unrelated crash, timeout, transport error, or successful phase B fails the negative control. The original world is restored in `finally` before the real phase-B launch. Logs for this expected failure are kept under `create-cold-restart-missing-allocator/phase-B`; they are not a passing production launch or a release receipt.

Only after positive phase-B identities match the independent checkpoint does the server run separate legacy-NBT fixtures. A real creative motor, shaft, mechanical press, and second overpowered generator are restored from saved NBT in root-first, follower-first, late-follower, and partially loaded late-follower orders. Before restoring downstream consumers/generators, the two partial-load fixtures compare getSize(), calculateStress(), and calculateCapacity() against the saved Network totals. A separate restored follower has an intentionally unavailable source chunk and a legacy root ID that would collide with its live modern owner under the previous Y-gap encoding; a real-API negative control first assigns that old ID to the owner and must reproduce the wrong-network admission. Restoring the modern ID and reconstructing the same follower must keep membership and both networks' totals separate. Two already-loaded disconnected legacy roots sharing the same packed ID must also migrate to separate network objects without stealing each other's membership. Assertions require identical network objects, complete member/source maps, exact nonzero stress and capacity, and propagated overstress/recovery. Numeric ID uniqueness or nonzero RPM alone cannot pass. Required final markers include `ENDLESS_CREATE_MIGRATION_PASS`, `ENDLESS_CREATE_PARTIAL_MIGRATION_PASS`, `ENDLESS_CREATE_UNAVAILABLE_SOURCE_PASS`, `ENDLESS_CREATE_ALIASED_LEGACY_ROOTS_PASS`, `ENDLESS_CREATE_ALLOCATOR_FAIL_CLOSED_PASS`, `ENDLESS_CREATE_CONTRAPTION_2047_CONTROL_PASS` and `ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS`, `ENDLESS_CREATE_EXPANDED_MACHINES_PASS` before `ENDLESS_COLD_RESTART_PHASE_B_PASS`. Phase-specific marker requirements are retained in `result.json`; missing exact-position or machine markers fail the lane.

A marked interrupted-save fixture restores a follower with stable ID S and `EndlessLegacyNetworkId=L` while its direct source chunk remains unloaded. Its newer snapshot contains size 3, stress 256, and extra unloaded capacity; the stale root later restores L with size 2 and stress 128. Both initialize-first and tick-first admissions must preserve the newer snapshot through 260 validation ticks, another pending NBT save/reload, root migration, and repeated initialization. Exact network objects, membership, totals, marker cleanup, and absence of source chunk loading are asserted. Both cold-restart lanes require `ENDLESS_CREATE_MARKED_INTERRUPTED_SAVE_PASS`; omitting it fails the harness.

Allocator probes write duplicate IDs, missing fields, wrongly typed lists, unsafe earlier draft namespaces (including version-2 sparse provisional records with and without the role flag), and truncated compressed NBT to disk, then call the production allocator through `DimensionDataStorage.computeIfAbsent()`, including a repeat after its cached-null read. Allocation must fail and saving must not overwrite the corrupt file. New-file and valid-file controls must succeed. A Unix-only filesystem regression also rejects dangling allocator symlinks without overwriting them; Windows skips this privilege-dependent case. `testAllVersions` runs the 1.21.1 storage test in NeoForge's supported JUnit environment: NeoForge permits a custom SavedData factory without vanilla DFU, whereas Loom's vanilla common-test classpath does not. The live probe repeats the checks in the actual dedicated loader JVM on both Create targets.

The kinetic fix follows the identical `KineticNetwork.initFromTE/addSilently` and `TorquePropagator.networks` implementations at Create [6.0.8 commit 1a1a9a2](https://github.com/Creators-of-Create/Create/tree/1a1a9a2819b4f89f78caec41b55ed8cb222fa24b) and [6.0.11 commit fc9535d](https://github.com/Creators-of-Create/Create/tree/fc9535d82a29419164a1e9dc9c678bdcddeab30d). Migration seeds a new branch from the root's saved aggregate and transfers only members whose exact loaded Source chain reaches that root; a shared legacy Long key alone is not evidence of physical connectivity. The saved admission path runs before tick's pre-initialize propagation and also handles propagation admitting a follower before its own first tick. Normal Create initialization then sees an already admitted member and does not subtract twice.

Locally decompiled Forge 1.20.1 and NeoForge 1.21.1 `Level.isInWorldBoundsHorizontal` both permit X/Z in `[-30,000,000,30,000,000)`; `BlockPos` packs 26 X bits above 38 Z/Y bits. Namespace version 3 fixes packed X to 30,000,000 and uses the low 38 bits as the sequence, proving disjointness for all legal sparse and dense Y values. Version 3 records generator and provisional-follower roles separately. Version-2 draft files are rejected even when some records have `Follower=true`: earlier version-2 files omitted that flag for sparse provisional followers, making generator ownership ambiguous. Sequence exhaustion and old unversioned draft allocator files also fail closed; no allocator file is reset or removed.

Ejector JUnit regressions exercise all hit faces, wrench/placement modes, world identity, reset/MISS, and effective placement-cell aliases where even the raw hit positions do not alias. Released-world references also invalidate cache context without retaining the previous client world; the lifetime regression clears weak references deterministically instead of relying on GC timing. These are full-coordinate cache-key tests, not captured final GUI trajectory images. Complete display output and redstone-frequency copy workflows, other contraption assembly origins and enlarged/imported cases, complete Flywheel lighting/culling, and packaged production-launch testing remain separate verification scopes; the default mounted case and additional exact local-key payload checks are documented below.

Ordinary and high-Y clients report local PASS without disconnecting. The harness shuts them down only after all required client and server markers are present, and fails immediately on an early client exit/disconnect while evidence is missing. The server cold-restart fixture also explicitly rejects a disconnect after it starts. Completion budgets after the join outcome are scenario-specific: native Create gameplay groups receive `max(--timeout, 1800)` seconds, player/train workflows receive `max(--timeout, 600)` seconds, and other dedicated-server workflows receive `min(--timeout, 90)` seconds. Server readiness and the initial join outcome each use `--timeout`; these are separate sequential budgets, not a single overall deadline. Integrated rejoin uses a minimum 600-second completion budget. Native fixture assertion timeouts are separate (the sand-washing fixture uses 1,000 ticks to cover normal fan processing and belt travel). Completed assertion failures are not retried; the documented one-time transient pre-login transport retry remains available. CI also imposes its workflow job timeout.

The Forge build job also reads the shipped jar's refmap and requires the Minecraft invocation/constructor selectors used by the Create arm, pulley, elevator, contraption, train and chorus redirects to have their 1.20.1 runtime SRG mappings. An absent mapping or a development-only named selector fails the artifact gate. This verifies packaged mapping metadata; it does not replace a production launch.

### Exact contraption coordinates and expanded machine lifecycles

`LiveCreateContraptionSerializationTest` runs in positive phase B on both Create targets. At unchanged `maxBlocksMoved=2048`, real mounted assembly, entity storage initialization, disk NBT, and spawn NBT must preserve every block key/state for 2,047- and 2,048-payload columns. The latter has 2,049 entries including the anchor and local Y=+2048. A stripped-extension 2,047 control verifies legacy reading. `ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS` replaces the former known-defect characterization; the harness no longer accepts a shifted payload. Unit tests also cover negative/positive envelope edges, packed aliases, and malformed or unknown-schema refusal.

`LiveCreateExpandedMachinesTest` exercises eight boundaries: -64, 320, -512, 512, -2048, 2048, -1,000,448, and 1,000,448. Real vertical motor/shaft/fan networks must preserve exact network identity, membership, nonzero stress/capacity, and overstress/recovery after both root-first and follower-first NBT reconstruction and first-tick ordering. Saved entities are all installed before ticking, matching native page/chunk loading; ticking between installations would create empty source block entities and model removal rather than saved reload. Network size must also match the four loaded members with no duplicate unloaded contribution. Real bearings, pistons, and pulleys assemble with a mounted chest holding seven diamonds and a drill actor. Full entity NBT must retain exact contraption data and position; the original entity is discarded. The restored entity must discover its native controller, resume movement/actor ticks, and disassemble without losing or duplicating blocks, inventory or actors. Bearing payloads span both sides of each boundary. Real display reservations survive NBT reload and distinguish packed aliases; relocated redstone links must invoke their native received-signal callback. Pulley limits retain Create's configured rope cap. Elevator contact discovery includes evicted persisted pages and must remain proportional to allocated pages. These are disposable dedicated-server fixtures and native controller ticks, not a certification of multiplayer rendering or passenger/collision physics.

Both graphical `create-compat` lanes require `ENDLESS_FLYWHEEL_LIGHT_POSITION_PASS shafts=600`. For each rotation update the fixture compares all three instance coordinates with the shaft position minus the Flywheel render origin and checks packed instance light against the native renderer at the full position. Both packaged clients passed this check. It examines instance data before GPU culling.

Both graphical `create-compat` lanes additionally require `ENDLESS_CREATE_CLIENT_INTERACTION_PASS`. At eight expanded/boundary heights, real client arms initialize depot inputs and the native wrench hover handler distinguishes arms 4,096 blocks apart. The native ejector handler must select each aliased ejector's actual target. These local fixtures cover initialization/selection APIs. A separate required survival workflow uses real game-mode right clicks to select one depot input, one ejector output and the ejector destination; native Create handlers send arm/ejector settings packets over the real connection. Selection uses server-supplied hotbar items, normal carried-slot and sneak packets, side-face clicks within survival reach and a separate standing platform. The source depot receives the payload only after both settings are confirmed. The authoritative server must observe exact points, an arm-held stack, an in-flight ejector stack and all seven diamonds arriving at the target depot on normal ticks. Two positions 4,096 blocks apart require independent server acknowledgements and empty source, arm, ejector and flight inventories after delivery; the player must not collect any payload diamonds. Both client and server survival markers are mandatory. This does not certify pixel-level preview rendering.

## Run locally

From the repository root (use `gradlew.bat` on Windows):

```sh
./gradlew testAllVersions --no-daemon
./gradlew :fabric-1.20.1:build :forge-1.20.1:build --no-daemon
python -m unittest discover -s tools -p 'test_*.py' -v
python tools/live_join_test.py --target fabric-1.20.1 --scenario extended-server
python tools/live_join_test.py --target forge-1.20.1 --scenario million-gameplay
python tools/live_join_test.py --target forge-1.20.1 --scenario full-envelope-gameplay
python tools/live_join_test.py --target forge-1.20.1 --scenario create-cold-restart
python tools/live_join_test.py --target neoforge-1.21.1 --scenario create-cold-restart
python tools/live_join_test.py
```

The last command runs the complete live matrix sequentially in one checkout.
CI distributes cells across separate runners. A checkout lock prevents another
harness invocation from deleting a running scenario's world. Minecraft clients
need a graphical Windows session or Xvfb on Linux.

Evidence is under `build/live-join-evidence/<target>/<scenario>/`: process output,
game logs, crash reports and `result.json` containing the tested commit, whether
the checkout was modified, elapsed time, required markers and pass/fail status.
Cold-restart process logs retain separate `phase-A` and `phase-B` directories.
Modified-checkout results are useful locally but are not exact-commit release
receipts. CI uploads core and live diagnostics even on failure.

### PR #18 source-review regressions

Both Create cold-restart lanes require `ENDLESS_CREATE_POSITION_CODECS_PASS` from native `TrackNodeLocation.send/receive` after actual loader transformation. Cases include both signed-short edges, the escape sentinel, positive/negative million and +/-8M heights, nonzero pixel offsets, dimensions, native ordinary-node bytes and a following-payload canary. Native disk NBT is also checked. Native `AssemblyException.write/read` must preserve exact positions and components while stripped-extension legacy saves retain their original semantics.

`ENDLESS_CREATE_CHORUS_TELEPORT_PASS` requires Create's native action to sample all 16 rejected destinations within logical bounds, including both logical edges. Real cows must teleport successfully onto positive and negative million-height floors. Vanilla `LivingEntity.randomTeleport` formerly stopped at the dense minimum; its active logical-world landing search now visits allocated page intervals plus the dense core and retains the native fractional Y, collision/liquid rejection, particle event and navigation stop. Empty million-height gaps must finish within five seconds.

Phase A requires `ENDLESS_CREATE_MOVING_RESTART_PREPARED`: six real world entities (bearing, piston and pulley at positive and negative million heights), controller blocks, mounted chest contents and drill actors are saved by the server. After demonstrating motion, native NEVER_PLACE mode and zero motor RPM park the assemblies during server startup without disassembling them. An independent checkpoint records entity UUIDs, exact entity positions and payloads. Phase B powers the restored motors through their native speed control before requiring resumed movement. Phase B must retrieve the world-loaded entities by those same UUIDs, discover their restored controllers, compare exact blocks, mounted storage and actor positions, resume native movement and disassemble those restored entities with exactly one chest, seven diamonds and one drill each. `ENDLESS_CREATE_MOVING_RESTART_PASS` is required; creating a new phase-B fixture cannot satisfy it.

The graphical lanes require `ENDLESS_CREATE_DESTRUCTION_POSITIONS_PASS`. Native water-wheel structural crack events must create separate primary and extra entries for simultaneous positions 4,096 blocks apart, preserve independent stages, reconstruct exact render positions and remove only the intended breaker. Updating, retargeting onto a vanilla block, cancelling and coordinate-key cleanup are checked. World replacement clears the renderer-local key map; unit coverage checks mutable-key snapshots and clear/reuse behavior.

The 1.21.1 navigation gate also caches an open sparse cell, closes it, reopens it through the sparse page writer, and closes it again without a vanilla update callback. The native cache must report each current state and navigation must refuse the sealed destination. Sparse writes invalidate the native cache even before the dense chunk reaches BLOCK_TICKING.

These coordinate and migration gates are complemented by the required native gameplay and lifecycle fixtures below. They still do not establish every train configuration or pixel-level Flywheel lighting/culling. Dedicated native train travel and client graph checks are required separately below. No seamless-all-features claim is made.

## Pinned Create gameplay outcomes

The required `create-gameplay-{contraptions,fluids,items,misc,processing}` cells run on Forge 1.20.1 / Create 6.0.8-289 and NeoForge 1.21.1 / Create 6.0.11-312. NeoForge also runs `create-gameplay-regressions`, which is absent from the pinned Forge version. The exact registered native methods are recorded in `tools/create-gameplay-catalog.json`; runtime discovery must match that catalog, so an empty or incomplete native collection cannot pass.

Every native test is repeated at origins 64, -67, 317, -515, 509, -2051, 2045, -1,000,451 and +1,000,445. Native fixture blocks span the normal-height control, both vanilla boundaries, both signs of sparse-page seams, packed-Y edges and million-scale heights. Four individual function/height cases run concurrently in isolated horizontal cells. The disposable world uses the native GameTest flat-world seed and game rules. Real glowstone walls outside each template supply crop-survival light at buried origins. Fixture cleanup removes ejected entities throughout the reused horizontal cell, preventing items from a previous height contaminating another case. Structures, entities, recipes, lever interactions, world ticks and outcome assertions come from the pinned Create jar. Only the runner's test scheduling is driven separately; it does not inject recipe results, inventories, actor results or motion. A failed native assertion or missing group marker fails the CI cell. Completion time is extended for these gameplay batches without changing the existing join/runtime gates.

The native suites provide 540 Forge and 576 NeoForge observable outcomes: water wheels and steam generation, pipe/pump/valve/hose/spout fluid workflows, belts/funnels/tunnels/chutes/vaults and arm transfers, pressing/mixing/crushing/milling/washing/mechanical crafting/sequenced assembly, moving farming/ploughing/rollers/dispensers/storage interfaces, elevator travel with a cow passenger, observers/switches/nixies/display output, actual schematic capture/cannon construction and netherite backtank protection. The NeoForge regression additionally checks deployers completing a real placement result. The upstream disabled train-observer test remains excluded because it is not a registered test; the separate train workflow below exercises registered native station, signal and schedule behavior.

The cold-restart lanes additionally require `ENDLESS_CREATE_FACTORY_RESTART_PREPARED` and `ENDLESS_CREATE_FACTORY_RESTART_PASS`. Nine fixtures build a survival windmill with nine native wool sails, a shaft/gearshift/clutch/large-to-small cog train, and redstone-driven packaging of seven diamonds. Phase A saves actual world entities and a package during animation. Phase B loads the same windmill UUID and exact native contraption blocks/anchor/sails/seats/passengers, observes continued rotation and cog ratios on natural server ticks, then uses real redstone updates and scheduled block ticks to check clutch disconnection/recovery and gearshift reversal. A saved pig passenger must retain the same vehicle UUID, follow its transformed seat position on world ticks and dismount near the correct full-height position. Native package inventory extraction/insertion must deliver exactly seven diamonds after restart with no remaining source items or held package.

These are feature outcome checks, not a claim that every registered block, equipment interaction or logistics path has been exercised. The restart cases cover scheduled trains and five rotating assemblies using glue, chassis or stickers. Passing these fixtures cannot certify every feature variant. Source-confirmed failures found by these required tests are fixed without weakening the native assertions. The smart-observer fixture caught vanilla pistons using dense min/max heights in `isPushable`; the fix redirects only those boundary reads to logical limits, retaining native obstacle, border, reaction and block-entity rules.


Both `create-player-workflows` cells require client and authoritative-server completion. Nine normal/boundary/million-height lanes use actual survival game-mode clicks and native Create packets to link and unlink a toolbox (exactly 64 iron conserved), place a copycat material and scaffolding with item costs, configure a symmetry wand and observe mirrored wool with inventory cost, reject an ordinary out-of-reach placement and then accept the same placement with an extendo grip (including durability), and remain underwater with copper diving equipment using the native backtank air component. The underwater baseline must first consume player air without equipment; equipped natural ticks must retain full player air while consuming exactly three units of tank air. After native stock-link registration, a real client stock-ticker packet orders seven diamonds from fourteen available. A real redstone edge then orders the remaining seven through a requester. Both native packages must retain the exact address and contents and unpack to fourteen diamonds, with an empty source and a zero native stock summary.

Cold restart also requires addressed chain/frogport delivery (`ENDLESS_CREATE_LOGISTICS_RESTART_PREPARED/PASS`), translating drill work (`ENDLESS_CREATE_GANTRY_RESTART_PREPARED/PASS`) and both clockwork hands (`ENDLESS_CREATE_CLOCKWORK_RESTART_PREPARED/PASS`). These use the same nine seams and save real world entities/block entities in phase A. Frogports save while exporting; normal phase-B ticks must deliver one package containing seven diamonds through a connected conveyor crossing the seam, reject a wrong-address receiver and leave no duplicate inventory or in-flight package. Gantries must resume the saved entity, mine three actual stone blocks with the native moving drill, conserve seven mounted diamonds and collect exactly three cobblestone and three cut oak logs using an attached horizontal moving saw, then disassemble at the translated anchor with the exact inventory. Both clockwork hand UUIDs and payloads must survive, reattach to the native controller, follow a changed world-time target and disassemble to exact original positions.

The native belt-coaster outcome exposed `LevelReader.hasChunksAt` rejecting logical-height entities because of its dense Y guard, preventing funnel `entityInside` callbacks. The fix preserves the native horizontal chunk check and uses logical Y limits while Endless is active. The survival symmetry test also exposed an unannotated client-renderer signature in Create's mirror data classes during NeoForge IDE component validation on a dedicated server. The NeoForge-only mixin plugin removes that renderer method on dedicated servers; native component validation, value equality and mirror geometry remain intact, and client rendering retains the method.


Some pinned upstream fixtures themselves contain obsolete or nondeterministic setup. NeoForge depot inventories retain legacy `Count` bytes despite declaring a current structure data version; the test runner translates these to the current `count` field before placement, retaining the exact original input quantity. Legacy threshold-switch templates store percentages while current Create expects absolute amounts; the runner uses native default amounts during initial settling, then restores the original percentages against the native observed minimum and maximum before the test starts. Precision-mechanism crafting requires both success and a random byproduct from sixteen inputs; fan processing also requires chance-based washing output. These cases run separately and seed their pinned native random source (`Create.RANDOM` for Forge sequenced result selection and private `ProcessingOutput.r` for Forge chance outputs; the level random source on NeoForge). The open-pipe effect fixture disables AI wandering of its spawned zombies while retaining gravity, seating, fluid effects and native assertions. Recipe/result-pool logic and native outcome assertions are unchanged. Freshly placed native hose-pulley templates clear only captured absolute search-context keys (`LastPos`, `AffectedAreaFrom/To`, `Infinite`); otherwise the drainer queues an unrelated capture-world chunk and can wait indefinitely before rebuilding at its relocated root. Offset, speed, tank inputs, native fluid outcomes and actual cold-restart NBT are retained. Native passenger assertions sample the previous seat transform because vanilla ticks passengers before the bearing block entity, including Create's entity-specific seating offset.

The two `create-train-workflows` cells require `ENDLESS_CREATE_TRAIN_SERVER_PASS` and `ENDLESS_CREATE_TRAIN_CLIENT_PASS`. At nine normal, seam, packed-Y and million heights, native stations assemble a bogey, controls, blaze conductor, passenger seat and seven mounted diamonds. A real survival player rides while a native conductor schedule travels over forty blocks to the destination station. Native signals must report green before travel, red while the destination segment is occupied, and green after disassembly. The client must ride at least sixteen blocks and receive a nonempty native train graph whose every node retains the exact track Y. A real client button-use packet acknowledges the observed ride before server disassembly and lane advancement. Native disassembly must restore the exact seven diamonds at the destination. This is an actual client/server train ride, beyond packet-code round trips.

The survival stock workflow additionally rejects premature output from one incomplete package fragment, then requires the native powered repackager to combine two fragments containing three and four diamonds, preserve their order ID and full-height address, and unpack exactly seven additional diamonds without retaining source fragments or duplicate queued packages. Natural mob spawning is disabled in the disposable player/train test worlds; their survival game mode and native item costs, air use, reach and gameplay interactions remain active.

The NeoForge potion-processing fixture exposed immediate sparse block-entity packet serialization changing Create belt inventories during a native iterator. Sparse `ChunkHolder` updates now retain immutable positions and event recipients, coalesce repeated positions, and serialize after all server world ticks, after active machine callbacks. Delivery rechecks the recipient world; teleporting to a different page does not erase an acknowledgement already owed to that player.

Cold restart requires `ENDLESS_CREATE_CART_RESTART_PREPARED/PASS`: nine pairs of real cargo minecarts must consume one coupling item in survival, reject a duplicate coupling, preserve both entity UUIDs and reciprocal native controllers across a fresh JVM, move on real powered rails while retaining their spacing, and conserve seven diamonds plus three iron ingots without extra occupied slots. The rails are vanilla minecart rails; the separate train lanes exercise Create tracks, graphs, stations, signals and conductor schedules.

The survival player lanes require a real factory gauge to discover its attached packager, reject absent stock without phantom promises, restock seven diamonds from the linked network and observe exact delivered demand. Train lanes also require addressed mail to leave a source postbox, ride in the mounted inventory, arrive at the destination postbox with seven emeralds, and leave a wrong-address postbox empty.

Sparse block-entity updates are queued during world mutations and flushed after the server tick. Native Create belt serialization must not execute inside its inventory iterator. The required client/server survival acknowledgements cover later sparse updates as well as initial page snapshots. NeoForge cart attachments restore with their actual owning cart, retaining Create's native constructor and NBT reader so controllers register without waiting for a player-tracking callback.

Both Create compatibility lanes require `ENDLESS_CREATE_SOUND_POSITIONS_PASS`. Native SoundPool callbacks retain full positions at nine heights, including aliased entries 4,096 blocks apart, mutable position snapshots, duplicates, explicit packed callers, merge delay, queue reuse and native random/concurrency limits. Unmodified BoilerData callbacks must reach Minecraft SoundManager with exact hiss coordinates and centered steam coordinates. This validates playback submissions; it does not measure audible output or claim a complete survival engine lifecycle.

Cold-restart sessions also wait up to 60 seconds for the native `session.lock` file/range lock to release after stopping the launcher. A launcher exit alone does not prove its game JVM has finished saving. Snapshotting the negative-control world, restoring it and starting phase B occur only after this shutdown check; a held lock fails the test.

The cargo-cart restart fixture forces each new chunk once, verifies that those tickets survived on disk and waits for natural entity ticks before checking Create controller registration or starting powered travel. Repeated vanilla `setChunkForced` calls for an already-forced chunk clear the saved-data dirty flag; fixture setup must not accidentally discard its newly added tickets. Travel, reciprocal coupling, full height and exact cargo assertions remain required.

## Client FPS benchmarking

Use `tools/benchmark_client.py` and `tools/summarize_client_benchmark.py` for
fresh production-client comparisons. See `docs/benchmarks/2026-10-14-client/README.md`
for matching settings, height controls, average FPS and 1% low definitions.
Keep raw frames, host paths and captures in ignored `build/` output directories.
Do not infer FPS from dedicated-server tick or software-renderer smoke results.
