# Region destinations and reusable routes

Journey 1.5.0-preview.2 includes the 1.4.0 path cache repair. Existing public waypoints still supply the names, IDs and map pins. Only the public IDs listed in `plugins/Journey/region-goals.yml` opt into this feature. A WorldGuard protection region, room or habitat can exist solely for location context. Journey never publishes a region as a destination or edits its flags.

## Try one route on staging

1. Use a test copy of the server with the matching world UUIDs, portal plugin, protection rules and public waypoints. Keep one Journey JAR in `plugins/`. Preserve the old JAR and configuration outside that directory. No SQL import or schema change is needed.
2. Copy the fields to `plugins/Journey/fields/`. The supplied `coast.jwf` covers part of NoMoon and `rabbits.jwf` covers part of TiltedWarm. See [how to rebuild them](../scripts/walk_fields.md). Fields are optional.
3. Copy just the desired entries under `waypoints` from [region-goals.example.yml](../bukkit/src/main/resources/region-goals.example.yml) to `plugins/Journey/region-goals.yml`. Test with a camper account. Leave [Tilted Earth and Two Moons time tunnels](tilted-earth.md) disabled until staff confirm the approach, any required actions and the stable landing for each direction.
4. Test the public waypoint command and the same destination through QRF-Agent. Start at spawn, a nearby portal exit, somewhere outside the field and inside the destination. Check that the actual scene is visible, the player can enter, and a different floor or season does not finish the trip. Check two players moving simultaneously.
5. Test with the field file moved aside. Journey should still reach the configured region by searching live terrain. Remove an entry to restore point guidance on the next request. Transit links load at startup. To roll back the plugin, stop the server and replace the preview with the previous JAR.

| Command | Intended result | What to inspect |
| --- | --- | --- |
| `/journey server waypoint poi-coast_south` | Stop in the provisional south observation area inside NoMoon's local perimeter | Bare coastline is visible from the arrival area. The old pin at Z 335 remains in the database. |
| `/journey server waypoint poi-rabbits` | Reach the provisional habitat in TiltedWarm | Participants can see the rabbits from multiple sides of the area. |
| `/journey server waypoint poi-greenhouse` | Enter the `nomoon-greenhouse` WorldGuard polygon | Check the doorway, roof and adjacent rooms. The NPC waypoint in the same room remains a separate point. |

These boxes are pilot boundaries from a saved snapshot. The offline builder can prefer a floor type such as coarse dirt. Runtime arrival accepts **any player feet position in the configured volume**, including a participant who starts there. Check the full volume before using it for a camp activity. Reaching a room does not confirm that a camper talked to an NPC or finished a quest.

## Configuration and behavior

- Match the lower-case public `name_id` and the world's UUID. Named `regions` accept WorldGuard cuboids and polygons with their original height bounds. Explicit `cuboids` use inclusive integer coordinates `[minX, minY, minZ, maxX, maxY, maxZ]`. Multiple shapes form a union. Use `field` alone for a point destination.
- The WorldGuard integration snapshots geometry on the main thread. Entries requiring missing or unsupported regions fall back to the original marker and log a warning. A missing or unreadable field leaves valid geometry in effect. Review these warnings, particularly when the marker is beyond a boundary. Configuration changes apply to new searches. Existing trips retain their snapshot.
- Public command aliases and the server menu preserve the canonical ID. QRF-Agent's current five-argument Journey constructor supplies only a cell. Journey recognizes a unique cached public marker in that world. An ambiguous or unknown cell retains point behavior. The six-argument constructor accepts the ID explicitly. Personal waypoints, general coordinate API calls and the agent's coordinate-only fallback retain point behavior.
- With coverage at the start, the worker tries the stored directions before building the portal graph. Each move must be in the agent's allowed walk or jump options on the current chunk snapshot. If a step fails, Journey returns to its regular route search. From an uncovered start the normal search can join the field. Cross-world routes use the field only on the last walk. Animated searches use ordinary expansion.
- Route files are read off the server thread. Keep one file per world and objective. Journey checks the format, UUID, ID, direction bounds and gzip checksum. The in-memory cache holds up to 32 fields and two million records in total. A single shortcut is bounded by the path cell limit and 8,192 positions. A loop, missing continuation, changed goal or blocked step cannot complete a trip by itself.
- WorldGuard membership, entry and exit flags, portal scripts, sight lines and quest conditions require separate review. The terrain checks do not simulate those policies. Rebuild the affected fields after changes. Route success and latency on the live server remain unmeasured.
