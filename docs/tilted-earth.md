# Diagnosing Tilted Earth routes

The names of the season portals describe the intended final season. All three first send the player into a vertical shaft in `TiltedMelting`. Journey needs to know how players leave that shaft before it can plan a full trip.

## Follow each portal through to its exit

These are block coordinates from the local WHIMC-Portals `portalData.yml` and world snapshot. The three shaft triggers span X −1011 through −1007 and Z 432 through 436. The table pairs each landing with the next trigger below it. Confirm each transition in game before using it for routing.

| Entrance in the starting world | Landing in TiltedMelting | Trigger below | Configured exit |
| --- | --- | --- | --- |
| Warm · `tiltedwarm2frozen` | `timeone` (−1009, 231, 434) | `warpone` Y 90–94 | Frozen (384, 81, −410) |
| Frozen · `tiltedfrozen2melting` | `timetwo` (−1009, 84, 434) | `warptwo` Y −39 to −36 | Melting (413, 69, −505) |
| Melting · `tiltedmelting2warm` | `timezero` (−1009, 299, 434) | `warpzero` Y 235–237 | Warm (190, 83, 174) |

The shaft contains air, light blocks, end gateways and isolated barriers. There is no staircase inside the trigger footprint. Barriers at Y 230 and 83 sit directly beneath two landings. [WalkMode](../common/src/main/java/net/whimxiqal/journey/navigation/mode/WalkMode.java) allows a drop of up to three blocks. Increasing search limits cannot turn these vertical gaps into walking steps.

Journey 1.3.9 treated Y 256 and above as air, hiding a barrier at Y 288 and the ceiling at Y 304 in the center column. [Chunk snapshots now use each world's height limits](../bukkit/src/main/java/net/whimxiqal/journey/bukkit/BukkitPlatformProxy.java). A search from the Y 299 landing can still exhaust its time or visited-cell budget if it tries to find a walk to the lower gateway. Check the failing leg's coordinates and the search log before changing those budgets.

## Check the active server

1. Compare the active `journey_tunnels` rows and world UUIDs with the portal configuration. The local blank SQL dump has no tunnel rows. The [camp fixture](../scripts/journey_tunnels_camp_no_hub.sql) contains the first two entrances but neither `warpone` nor `warpzero`. The [full fixture](../scripts/journey_tunnels_from_portals.sql) includes both. Both scripts clear the table before inserting rows, so use them for comparison only.
2. Check same-world transfers separately. The [generator](../scripts/generate_tunnel_sql.py) skips `tiltedmelting2warm`, `warptwo` and the helicopter links because both ends are in the same world. The [teleport listener](../bukkit/src/main/java/net/whimxiqal/journey/bukkit/listener/NetherListener.java) also ignores same-world teleports.
3. Walk each route using camper permissions. Record the reachable approach, the action that continues the transfer, the final world and the first stable landing. If the sequence is automatic, register a directed transport link from the verified entrance to the final landing. If it needs player input, provide a prompt at that step. Resume the trail after confirming arrival. Test the reverse trip independently and preserve the camp restriction on Hub access.

## Enable a verified transfer

Copy [transit-links.example.yml](../bukkit/src/main/resources/transit-links.example.yml) to `plugins/Journey/transit-links.yml`. The three candidates use walkable-looking approaches from the local snapshot and exits from the portal configuration. All are disabled pending in-game verification.

For each confirmed direction, fill in `from` and `to` as `[world UUID, x, y, z]` using integer feet coordinates. Set an optional `permission` to restrict routing to eligible players and an optional `prompt` for plain-text instructions. Set `enabled: true` only for that direction and restart Journey with the server. Both worlds must be loaded when a search starts. A same-world transfer uses the same UUID at both ends.

Journey only guides the player. WHIMC-Portals still performs the transfer and enforces access. The file adds routes independently of the database, so check for conflicting recorded shortcuts. To withdraw a link, set `enabled: false` and restart the server.
