# Delay Packets

[![Modrinth downloads](https://img.shields.io/modrinth/dt/u9EUQkUM?style=for-the-badge&logo=modrinth&logoColor=white&label=Modrinth%20downloads&color=00af5c)](https://modrinth.com/mod/delay-packets)
[![Fabric client mod](https://img.shields.io/badge/Fabric-client%20mod-dbd1bd?style=for-the-badge)](https://fabricmc.net/use/installer/)
[![GitHub releases](https://img.shields.io/badge/GitHub-releases-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/AgentKosticka/delay-packets/releases)

Delay Packets is a client-side Fabric mod for testing plugins and mods under delayed network conditions. It queues incoming and outgoing gameplay messages, simulates TCP-style retry delays and can discard selected world updates. Ghost previews are available only in unpublished singleplayer worlds.

## Installation

**[Download Delay Packets for Minecraft 26.4.1](https://modrinth.com/mod/delay-packets/versions?g=26.4.1)**

For all seven Minecraft 26.x releases, choose the matching [1.3.1 file on Modrinth](https://modrinth.com/mod/delay-packets/versions). For earlier versions, use the [1.2.0 release table](VERIFICATION.md). It covers 1.19.4 through 26.4.1 and links to the matching releases, checksums and test results. Download all available versions from [Modrinth](https://modrinth.com/mod/delay-packets/versions). [GitHub releases](https://github.com/AgentKosticka/delay-packets/releases) contain the source release notes.

1. Install Fabric Loader 0.20.1 or later and the [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version.
2. Place the matching Delay Packets JAR in the client’s `mods` folder. Remove older copies first.
3. To edit settings in-game, also install [Mod Menu](https://modrinth.com/mod/modmenu) and [Cloth Config](https://modrinth.com/mod/cloth-config).

## Network simulation (1.3.x, Minecraft 26.x)

In Mod Menu, open Delay Packets → Configure → Network simulation. Both directions have a delay in milliseconds (0–5000) and loss percentage (0–100, decimals accepted). Save to apply. Disable the simulation to retain the values without using them. **Buffer limits** holds the per-direction message and memory caps. **Ghosts** keeps the player and server master switches. Expand **Server ghost categories** to set visibility and opacity (0–100%, default 50%) for entities, dropped items, experience orbs, block geometry and block outlines independently. A previous single server opacity is inherited by categories that do not yet have their own value. General edits the five original Minecraft keybinds.

The percentage controls simulate TCP-style retries at the decoded message level; they do not drop actual TCP segments. Each sampled loss adds 200 ms; a later message cannot overtake the retrying message. After 25 failed retries, the simulation releases the backlog and pauses. The separate block/entity discard shortcuts still permanently discard selected updates.

The player ghost follows the last movement sent to the server, interpolated across ticks. A server correction may differ from that estimate. It disappears within 0.1 block of the real player. Skin overlays, ordinary armor and held-item geometry, and walking animations share the configured opacity. Unhandled custom geometry and glint are omitted; emissive/scrolling layers use normal depth-tested translucency.

In unpublished single-player worlds, server ghosts show already-received movements and ordinary death animations of visible living entities, newly received mob spawns, native dropped-item models and experience-orb sprites, and translucent block geometry for loaded blocks. Item and orb positions follow received position updates; velocity-only messages do not invent an unreceived flight path. Both incoming hold and timed delay update these previews continuously, including when switching between them. Textured mob layers such as slime shells, pumpkins, wool, collars, markings and ordinary equipment share the entity ghost opacity. Spawn previews use detached render states for supported vanilla mob types; for unsupported mob types or unavailable item models, tinted markers are used. Unsupported block geometry can still have an outline when enabled. Red marks removal; blue marks placement or replacement. While either direction is held or delayed, native unacknowledged client block predictions also receive an outline labeled “Local prediction” when a matching server update has not been received. A conflicting received block update takes precedence, and vanilla’s own acknowledgement reconciles the client state. The prediction outline is not evidence that an action reached or succeeded on the server. Ghost visibility uses the preview position rather than requiring the original entity to be in the camera frustum. Both remain subject to ordinary depth, nearby loaded terrain and line-of-sight checks. It does not show hidden entities, unopened chunks, unreceived spawns, arbitrary metadata, or block-entity contents. Special mob death sequences, exact custom spawn variants and unsupported custom item effects are not inferred. The actual entities and chunks are not modified by the overlay. Rendered previews are limited to 128 nearby received entity/spawn previews and 256 recent loaded block positions.

## Controls

| Default | Action |
| --- | --- |
| Hold R | Queue outgoing gameplay packets. The ghost marks your position when the hold began. |
| Hold Caps Lock | Queue incoming gameplay packets. Server ghosts show received updates while the queue is held in singleplayer. |
| Insert | Toggle discarding block and chunk updates. |
| End | Toggle discarding entity updates. |
| Unbound | Hold to delay outgoing traffic by one second. The ghost follows released movement. |

Change bindings under Options → Controls → Key Binds → Delay Packets. The one-second delay has a new binding to prevent old R bindings from triggering both actions. A manual hold takes priority over the timer. Releasing both sends the backlog once in order.

The ghost follows your last released movement or the start of your hold. On 26.x it also keeps the pose, animation frame, skin and equipment from the movement or action that was sent. During a hold that pose stays frozen. On delayed movement it advances in send order only after each local write succeeds. Spatial interpolation uses separate visual tick endpoints and leaves the historical pose frozen; a large relocation (over 64 blocks) or world change snaps. The player and server previews are restricted to unpublished singleplayer worlds. When the player ghost is off or its opacity is zero, no avatar frames are baked or retained. Turning it back on during a hold seeds a fresh appearance at the last known sent position; uncaptured poses cannot be reconstructed. It is never registered in the world and cannot push players or receive hits. Server corrections and dropped updates can make its position differ from the server's view.

Settings load at startup from `config/dp-data.json`. The existing `showClone` and `chatFeedback` booleans and `HOLD` or `TOGGLE` values for `delayOutgoing`, `delayIncoming`, `delayBU` and `delayEU` carry over.

## Delivery and loss

- Each play connection owns separate incoming and outgoing queues. Keepalives pass immediately. Login, respawn and protocol changes reset the buffers. Disconnect discards stale traffic.
- Manual holds have no time limit. Each direction defaults to 16,384 messages and an estimated 128 MiB of decoded payloads. Both limits are independently configurable. Zero disables that configured limit, not the emergency guards (131,072 messages and up to 512 MiB or one quarter of the JVM heap per direction, plus a low-heap check). On 26.4.1, chunk and light data are estimated from their actual byte lengths. On a genuine queue or retry limit, the mod releases the backlog and reports the reason. Server timeouts or disconnects may still occur.
- Loss filters apply when packets arrive, including updates inside bundles. Discarded packets cannot be recovered by disabling a filter. Rejoin to resynchronize the world.

## Intended use and authorship

Use this mod in singleplayer, on your own test server, or on servers where you have explicit permission to test. Delays and lost updates can cause bugs, disconnects or unexpected server behavior. Using the mod without permission may result in a ban; the author takes no responsibility for bans. It is intended for educational and authorized debugging purposes, not malicious use.

**Author:** Agent Kosticka. As stated on [Modrinth](https://modrinth.com/mod/delay-packets), you may adapt and modify the mod provided you credit the original author.

## Building and testing

Use JDK 25 for Gradle. Run `./gradlew build` for the default target or `./gradlew build -Pminecraft_version=26.1` to select an exact row from [versions.csv](versions.csv). The release JAR is in `build/libs`. Minecraft itself runs on the Java version in that row. The build chooses the compatible sources from `src/compat` and remaps only versions before 26.1.

The [release table](VERIFICATION.md) lists the packet counts for each build. Tests use Netty embedded channels, inert listeners and mostly uninitialized payloads. They check routing, loss filters, ordering, write completion, long holds, overflow and disconnects. They do not validate every wire encoding or every server-side gameplay effect.

### Test a packaged JAR

1. Build the release and the separate test probe for the same target. Use `jar` on 26.1 and later, or `remapJar` on older versions.
2. Put both JARs in a disposable Fabric client instance with Fabric API. Add Mod Menu and Cloth Config to exercise the settings screen.
3. Launch that instance. The probe creates a local flat world, moves the player, independently holds and releases movement and experience updates, checks the ghost with hitboxes on, and tests timed and hidden modes. The client closes after printing `DELAY CLIENT PASS`. With both optional mods installed, also check for `DELAY MENU PASS`.

```sh
./gradlew build -Pminecraft_version=26.4.1
./gradlew jar -PclientTest -Pminecraft_version=26.4.1
```

For a development run in a graphical session, use `./gradlew -PclientTest runClient`. Test worlds are created under `build/test-client`. Keep the `-probe.jar` file out of normal installations. To run the separate 26.x regressions, add one JVM argument per launch: `-DdelayPackets.spriteRegression=true` (native dropped items and XP), `-DdelayPackets.blockPredictionRegression=true` (own block prediction, correction and outline categories), `-DdelayPackets.outgoingInterpolationRegression=true` (custom-delay positional interpolation), `-DdelayPackets.frustumRegression=true` (independent frustum culling), `-DdelayPackets.spawnRegression=true` (queued spawn lifecycle), `-DdelayPackets.deathRegression=true` (ordinary death timeline), `-DdelayPackets.relativeRegression=true` (relative movement and disconnect cleanup) or `-DdelayPackets.captureRegression=true` (stationary hotbar history and capture opt-out).

### Maintaining several Minecraft versions

Set the last column of [versions.csv](versions.csv) to `yes` for each game you maintain and `no` for the others. For example, `26.2,25,0.161.2+26.2,20.0.5,26.2.171,yes` selects Minecraft 26.2. Keep the table in release order, including inactive rows used for API comparisons.

- Edit `src/main/java/com/agentkosticka` once for shared behavior, including `DelayHandler.java` for queuing, `Settings.java` for settings and `Menu.java` for the configuration screen.
- Keep incompatible packet and renderer calls in `src/compat`. Earlier 1.x targets retain legacy behavior and need separate compatibility testing.
- Run `python maintain.py --build` to build and test all selected games. Gradle writes separate versioned JARs to `build/libs`. Previous outputs stay there.
- Commit `versions.csv` and `gradle.properties` with your code. The `maintain` column controls local builds, GitHub Actions and batch publishing.

### Publishing the selected versions

Change `mod_version` once in `gradle.properties`. Each push builds every selected row in `versions.csv` from the same commit, with one production JAR per game version. Linux jobs launch each JAR in a fresh Minecraft world. Keep rows in release order and set the default `minecraft_version` to the latest selected game.

Edit shared code in `src/main` and 26.x previews in `src/compat/preview26`. Use the matching `preview26-test` directory for packaged checks. For an incompatible API, put the current Java below `// @since 26.3`, the older lines prefixed with `//|` below `// @else`, then close with `// @end`. Gradle selects the source using release order and applies common API renames in `previewSources`. Generated files under `build/generated/sources` are disposable.

After the build succeeds, check out that exact commit and merge it into master. With GitHub CLI signed in, run the following from the repository root, replacing RUN_ID with the build run number from its URL.

```sh
python .github/release/batch.py RUN_ID
python .github/release/batch.py RUN_ID --publish --notes CHANGELOG.md
```

The first command verifies the production artifacts and lists missing tags with SHA-256 hashes. The second uses your supplied release notes file to publish those GitHub releases. Existing releases and drafts are skipped. Check the separate Modrinth workflow for each new tag.

### Publishing a single release

1. Merge the tested port into `master`. Tag that commit as `v<mod version>+<Minecraft version>`.
2. Draft a stable GitHub Release for that tag. Attach the **production** `delay-packets-<mod version>+<Minecraft version>.jar` from the build, not the probe or sources. Then publish the draft.
3. [Publish GitHub release to Modrinth](https://github.com/AgentKosticka/delay-packets/actions/workflows/publish-modrinth.yml) rebuilds the tag, runs the packet tests, compares the JAR contents and launches the **attached file** in a disposable local world. It uploads those same bytes to Modrinth and points the GitHub release’s **Download** link at the verified Modrinth version page.

To retry, run the workflow from `master` with the same tag. An identical Modrinth version is reused; a hash or compatibility mismatch stops the workflow instead of replacing it. The original 1.2.0 releases without attached assets can only be verified and linked, not uploaded. If another workflow creates the GitHub Release using its built-in `GITHUB_TOKEN`, explicitly dispatch the publication workflow: GitHub normally suppresses chained release events from that token.
