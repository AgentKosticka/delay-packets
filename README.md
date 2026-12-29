# Delay Packets

A client-side Fabric mod by Agent Kosticka for testing server plugins and mods under delayed delivery or dropped world updates. Use it in singleplayer, on your own test server, or with the server owner's permission.

**[Choose your Minecraft version and download Delay Packets 1.2.0](VERIFICATION.md)**

The table covers every stable Minecraft release from 1.19.4 through 26.4.1. Each row links to one build on [Modrinth](https://modrinth.com/mod/delay-packets/versions) and [GitHub](https://github.com/AgentKosticka/delay-packets/releases). GitHub release notes link to the JAR stored at a fixed commit.

1. Install Fabric Loader 0.20.1 or later and the Fabric API for your Minecraft version.
2. Place the matching Delay Packets JAR in the client’s `mods` folder. Remove older copies first.
3. To edit settings in-game, also install Mod Menu and Cloth Config.

## Controls

| Default | Action |
| --- | --- |
| Hold R | Queue outgoing gameplay packets. The ghost marks your position when the hold began. |
| Hold Caps Lock | Queue incoming gameplay packets. |
| Insert | Toggle discarding block and chunk updates. |
| End | Toggle discarding entity updates. |
| Unbound | Hold to delay outgoing traffic by one second. The ghost follows released movement. |

Change bindings under Options → Controls → Key Binds → Delay Packets. The one-second delay has a new binding to prevent old R bindings from triggering both actions. A manual hold takes priority over the timer. Releasing both sends the backlog once in order.

The ghost shows the position of your last released movement or the start of your hold. It keeps a copy of the equipment you had when the hold began. It is never registered in the world and cannot push players or receive hits. Server corrections and dropped updates can make its position differ from the server's view.

Settings load at startup from `config/dp-data.json`. The existing `showClone` and `chatFeedback` booleans and `HOLD` or `TOGGLE` values for `delayOutgoing`, `delayIncoming`, `delayBU` and `delayEU` carry over.

## Delivery and loss

- Each play connection owns separate incoming and outgoing queues. Keepalives pass immediately. Login, respawn and protocol changes reset the buffers. Disconnect discards stale traffic.
- A manual hold automatically releases after 15 seconds. Each queue holds up to 512 packets. If another packet would overflow either queue, the mod releases both queues and turns the controls off. Server timeouts or disconnects may still occur.
- Loss filters apply when packets arrive, including updates inside bundles. Discarded packets cannot be recovered by disabling a filter. Rejoin to resynchronize the world.

## Building and testing

Use JDK 25 for Gradle. Run `./gradlew build` for the default target or `./gradlew build -Pminecraft_version=1.19.4` to select an exact row from [versions.csv](versions.csv). The release JAR is in `build/libs`. Minecraft itself runs on the Java version in that row. The build chooses the compatible sources from `src/compat` and remaps only versions before 26.1.

The [release table](VERIFICATION.md) lists the packet counts for each build. Tests use Netty embedded channels, inert listeners and mostly uninitialized payloads. They check routing, loss filters, ordering, write completion, timeouts, overflow and disconnects. They do not validate every wire encoding or every server-side gameplay effect.

### Test a packaged JAR

1. Build the release and the separate test probe for the same target. Use `jar` on 26.1 and later, or `remapJar` on older versions.
2. Put both JARs in a disposable Fabric client instance with Fabric API. Add Mod Menu and Cloth Config to exercise the settings screen.
3. Launch that instance. The probe creates a local flat world, moves the player, independently holds and releases movement and experience updates, checks the ghost with hitboxes on, and tests timed and hidden modes. The client closes after printing `DELAY CLIENT PASS`. With both optional mods installed, also check for `DELAY MENU PASS`.

```sh
./gradlew build -Pminecraft_version=26.4.1
./gradlew jar -PclientTest -Pminecraft_version=26.4.1
```

For a development run in a graphical session, use `./gradlew -PclientTest runClient`. Test worlds are created under `build/test-client`. Keep the `-probe.jar` file out of normal installations.
