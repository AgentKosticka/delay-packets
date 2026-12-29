# Delay Packets

A client-side Fabric mod by Agent Kosticka for testing server plugins and mods under delayed delivery or dropped world updates. Use it in singleplayer, on your own test server, or with the server owner's permission.

Get the JAR for your exact Minecraft version from [Modrinth](https://modrinth.com/mod/delay-packets/versions) or [GitHub Releases](https://github.com/AgentKosticka/delay-packets/releases). Install Fabric Loader 0.20.1 or later and the matching Fabric API. Mod Menu and Cloth Config are optional. Install both for the settings screen.

## Controls

| Default | Action |
| --- | --- |
| Hold R | Queue outgoing gameplay packets. The ghost marks your position when the hold began. |
| Hold Caps Lock | Queue incoming gameplay packets. |
| Insert | Toggle discarding block and chunk updates. |
| End | Toggle discarding entity updates. |
| Unbound | Hold to delay outgoing traffic by one second. The ghost follows released movement. |

Change bindings under Options → Controls → Key Binds → Delay Packets. The one-second delay has a new binding to prevent old R bindings from triggering both actions. A manual hold takes priority over the timer. Releasing both sends the backlog once in order.

The ghost is a local visual estimate. It is never registered in the world and cannot push players or receive hits. Server corrections and dropped updates can make its position differ from the server's view.

Settings load at startup from `config/dp-data.json`. The existing `showClone` and `chatFeedback` booleans and `HOLD` or `TOGGLE` values for `delayOutgoing`, `delayIncoming`, `delayBU` and `delayEU` carry over.

## Delivery and loss

- Each play connection owns separate incoming and outgoing queues. Keepalives pass immediately. Login, respawn and protocol changes reset the buffers. Disconnect discards stale traffic.
- A manual hold automatically releases after 15 seconds. Either queue reaching overflow at 512 packets also releases both queues. Server timeouts or disconnects may still occur.
- Loss filters apply when packets arrive, including updates inside bundles. Discarded packets cannot be recovered by disabling a filter. Rejoin to resynchronize the world.

## Building and testing

Use JDK 25 for Gradle. Run `./gradlew build` for the default version or `./gradlew build -Pminecraft_version=1.19.4` for an exact row from [versions.csv](versions.csv). Take the release JAR from `build/libs`. Minecraft itself runs on its version's usual Java runtime.

The tests discover the concrete packet classes in the mapped Minecraft client, pass them through Netty embedded channels and check queueing, bypass, ordering, promises and duplicate delivery. Gameplay dispatch uses inert listener proxies and mostly uninitialized payloads. These checks do not validate every wire encoding or every server-side gameplay effect.

Run `./gradlew -PclientTest runClient` in a graphical session for a temporary integrated-server world. The client test moves a player, checks the server position and experience packet, observes the renderer, checks the ghost's exclusion from world lookups and verifies timed and hidden modes. It exits after printing `DELAY CLIENT PASS`. The test runs under `build/test-client`. Keep test probes out of normal installations.
