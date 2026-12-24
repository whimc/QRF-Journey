# <img src="logo.png" width="42" alt=""> QRF Journey

**Journey guides Minecraft players with a trail of particles.** Two campers can choose the same greenhouse from opposite sides of a world, and each sees a route from their own starting point. The plugin runs on the Paper server.

[Stable release](https://github.com/whimc/QRF-Journey/releases/latest) · [WHIMC preview](https://github.com/whimc/QRF-Journey/releases/tag/v1.5.0-preview.2) · [Server setup](#server-setup) · [How routes work](#how-routes-work)

![Two purple trails lead to the same greenhouse. Player 1 crosses a bridge and Player 2 goes around a grove.](docs/images/trail.svg)

*The map shows both trails. In game, each player sees only their own.*

## Your first trip

1. Type `/jt` to open Journey. Choose **Server Waypoints** and select a destination.
2. When **Search complete!** appears, follow the trail. Hover over **[stats]** in chat to see estimated walk time, distance and search time.
3. Use `/journey cancel` to stop a search or end a trail early.

Want to find your way back after exploring? Stand at your starting spot and type `/journey setwaypoint base`. Later, use `/journey waypoint base` or pick **base** under **My Waypoints**.

| What you want to do | Command |
| --- | --- |
| See the server’s shared destinations | `/journey server listwaypoints` |
| Find the example greenhouse | `/journey server waypoint poi-greenhouse` |
| List your own saved places | `/journey listwaypoints` |
| Remove your personal bookmark | `/journey waypoint base unset` |
| Find a way out of a cave | `/jt surface` |
| Return to your last recorded death location | `/jt death` |

Depending on your permissions, the menu can also guide you to other worlds, online players and places they’ve shared.

## Server setup

**Choose a build.** The [stable release](https://github.com/whimc/QRF-Journey/releases/latest) supports point-to-point navigation. To try the WHIMC features below, use [1.5.0-preview.2](https://github.com/whimc/QRF-Journey/releases/tag/v1.5.0-preview.2) on a test server running **Paper 26.2 and Java 25**. The preview is built from [`QRF-WHIMC-update`](https://github.com/whimc/QRF-Journey/tree/QRF-WHIMC-update). The default branch, `main`, contains the older plugin.

1. Stop the server and back up existing Journey data. Keep only one `Journey-Bukkit-*.jar` in `plugins/` and restart. Players need no client mod.
2. Give players `journey.path.gui`, `journey.path.server` and `journey.cancel`. For personal bookmarks, add `journey.edit.personal` and `journey.path.personal`. Reserve `journey.edit.server` for staff.
3. Stand on a walkable block inside a greenhouse. As staff, run `/journey server setwaypoint poi-greenhouse`. From a different location, try `/journey server waypoint poi-greenhouse` with player permissions.

The preview lets you give a waypoint a friendly menu label while keeping a short ID for commands and integrations. For example, `/journey server setwaypoint camp "Camp Meeting Point"` saves `camp` at your feet.

Journey stores waypoints in SQLite by default. Use [`plugins/Journey/config.yml`](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/common/src/main/resources/config.yml) to switch to MySQL or change trail width, density and appearance. See the [permission list](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/common/src/main/java/net/whimxiqal/journey/util/Permission.java) for other commands.

## What counts as arriving?

![Two greenhouse floor plans. A point route leads to a flag by the far planting bed. A region route ends just inside the door.](docs/images/arrival.svg)

**Use a point** for a sample station or meeting spot. **Use a region** in the WHIMC preview for a room, habitat or stretch of coastline. The same waypoint ID can lead to either. If the player starts inside the region, the trip is already complete.

To change the example from a point to a region, map `poi-greenhouse` in `plugins/Journey/region-goals.yml` to the greenhouse interior. Use a WorldGuard cuboid or polygon, or define boxes directly without WorldGuard. Include the correct floor and check the roof and neighboring rooms. WorldGuard regions never become public destinations automatically.

[Region setup and examples](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/docs/region-navigation.md) · [Sample YAML](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/bukkit/src/main/resources/region-goals.example.yml)

## How routes work

For a trip across worlds, Journey first chooses a sequence of portals. It then looks for a walkable path between each pair of stops. A trip within one world can go directly to the destination.

- **Repeated walks.** Journey can reuse cached paths. For a popular destination on a mostly static map, the preview can also store the next step from many starting blocks. Journey checks those steps against the terrain and searches again if the way is blocked.
- **Across worlds.** Journey guides players to a portal. The server handles the transfer. Guidance continues from the other side when the route has more ground to cover.

[Pathfinding illustrated](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/docs/pathing-algorithm.md) · [Build reusable walking routes](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/scripts/walk_fields.md)

### Time travel on Two Moons

![At high tide the player follows the trail to a portal. Guidance pauses during the fall and resumes at the low-tide landing.](docs/images/two-moons.svg)

On **Two Moons**, players fall past holograms showing the days passing between tides. On **Tilted Earth**, the same idea connects seasons. With a scene link enabled, Journey gives a cue at the entrance, pauses the trail during the fall and waits for the expected landing. WHIMC-Portals handles both teleports.

All four [example links](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/bukkit/src/main/resources/transit-links.example.yml) start disabled. [Check the entrance, WorldGuard scene and exit](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/docs/tilted-earth.md) with player permissions before enabling one.

## Using Journey with QRF-Agent

In [WHIMC’s science worlds](https://whimcproject.web.illinois.edu/education-research/teacherguide/), [QRF-Agent](https://github.com/whimc/qrf-agent) can start a trail to a public waypoint by ID. A facilitator can name a meeting spot for the group, while a solo explorer can use the same directory to return to a quest location. Journey handles the walk. The player still needs to talk to the scientist or take the measurement.

<details>
<summary><strong>Troubleshooting a route</strong></summary>

| Symptom | What to check |
| --- | --- |
| A destination is missing | Check `/journey server listwaypoints` and the player’s permissions. Try the exact public ID to distinguish it from a personal bookmark. |
| The search fails | Try a short walk in the destination world. Check that the endpoint is accessible, then test each portal and landing separately. |
| The trail ends on the wrong floor | Check the arrival area’s height limits. A roof or basement inside the same volume also counts. |
| Guidance stays paused after a fall | Compare the actual landing world and block with the configured exit. Cancel and start a new route if the transfer was interrupted. |

</details>

## Development

To build the WHIMC plugin, use JDK 25 and Python 3.9 or newer. The shaded plugin goes to `bukkit/build/libs/`. Developers working on `main` use JDK 21 and `bash gradlew build`.

```sh
git switch QRF-WHIMC-update
python3 -B -m unittest discover -s scripts
bash gradlew test :bukkit:shadowJar
```

[Release process](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/docs/releases.md) · [Plugin API](https://github.com/whimc/QRF-Journey/blob/QRF-WHIMC-update/api/src/main/java/net/whimxiqal/journey/JourneyApi.java) · [Contributing](CONTRIBUTING.md)

[WHIMC](https://github.com/whimc) maintains this fork of [Journey by whimxiqal](https://github.com/whimxiqal/journey) under the [MIT license](LICENSE.txt).

[Cobblestone](https://github.com/CobblestoneMC/cobblestone) is the successor to the original Journey project.
