# Time tunnels on Tilted Earth and Two Moons

The fall is part of the lesson. Journey guides the participant to the first portal and gives one cue to follow the “Jump!” sign. The participant steps off the platform and sees the holograms as time passes. Journey pauses the trail inside the scene and waits for the exit portal to deliver the participant to the configured landing. It then resumes the walk, or completes the trip if the participant has arrived.

WHIMC-Portals performs both teleports. WorldGuard supplies slow falling and speed, and DecentHolograms displays the timeline. Journey leaves all three alone. The route planner represents the whole sequence as one directed connection so it never has to find a walk down the shaft. The scene can provide location context without becoming a public waypoint.

## What the local copies show

The saved WorldGuard regions are `timetraveltunnel` in TiltedMelting and `twomoonstimetraveltunnel` in TwoMoons. The three seasonal transitions use different heights of the same shaft. Tilted Earth shows months. Two Moons shows days. The small barriers under the jump platforms are intentional.

| Trip | First portal | Scene entry at block coordinates | Bottom trigger | Expected exit |
| --- | --- | --- | --- | --- |
| Warm → Frozen | `tiltedwarm2frozen` | TiltedMelting `timeone` (−1009, 231, 434) | `warpone` Y 90–94 | TiltedFrozen (384, 81, −410) |
| Frozen → Melting | `tiltedfrozen2melting` | TiltedMelting `timetwo` (−1009, 84, 434) | `warptwo` Y −39 to −36 | TiltedMelting (413, 69, −505) |
| Melting → Warm | `tiltedmelting2warm` | TiltedMelting `timezero` (−1009, 299, 434) | `warpzero` Y 235–237 | TiltedWarm (190, 83, 174) |
| High tide → Low tide | `TwoMoons2TwoMoonsLow` | TwoMoons `twomoonstimetunneltop` (−444, 225, 128) | `twomoonstime2twomoonslow` Y 64–68 | TwoMoonsLow (109, 65, 23) |

Two Moons low tide → high tide uses a separate direct return portal. Do not reverse the time tunnel. High tide has a Hub portal near the same coordinates as the low-tide return.

## Why walking routes can fail

The first teleport stays in the same world for Melting → Warm and high → low tide. The second teleport stays in the same world for Frozen → Melting. A listener that records only cross-world travel misses part of each of these sequences. The local camp SQL seed shows just the lower portal for high → low tide. It can make a planner try to walk to the bottom of the shaft. Raising the normal three-block walking drop limit would affect ordinary terrain across all worlds.

An enabled `scene` link hides matching recorded portal halves from that search. The check pairs an entry from the approach world into the specified region, or an exit from that region to the final world. It leaves unrelated routes and database records in place. No SQL import is needed. The repository's tunnel seed scripts clear the tunnel table, so avoid running them to enable this feature.

## Check one direction on staging

1. Compare the table with the staging server's `plugins/WHIMC-Portals/portalData.yml`, loaded world UUIDs and WorldGuard region IDs. Confirm the first approach and final feet coordinates with a camper account. Check that the player can see the cue, step off the platform, read the holograms and trigger the portal at the bottom.
2. Copy [transit-links.example.yml](../bukkit/src/main/resources/transit-links.example.yml) to `plugins/Journey/transit-links.yml`. All four examples start disabled. Use `from` and `to` for the walkable approach and final landing. Both must be outside the scene. The optional `scene` pair specifies the intermediate world UUID and WorldGuard region ID. Add any required `permission` for routing. Portal access still depends on the server's rules.
3. Set `enabled: true` for that direction and restart staging. Select a public destination beyond the exit. At the entrance, check for one prompt. Wait on the jump platform and check that no particles or completion message distract from the holograms. At the bottom, confirm the trail resumes at the final landing, including when the world stays the same. Test with two participants at different stages.
4. If guidance stays paused, compare the actual landing with `to`. Journey expects the correct world and a feet block within one block of the configured exit. Cancel and request a fresh route if a transfer is interrupted. To withdraw a link, disable it and restart staging.

WorldGuard region geometry is read when the search starts. A missing scene, plugin or unloaded world prevents the configured connection from being used. Ordinary transit links without `scene` remain available. These examples have been checked against saved data and automated tests. They still need a live walkthrough.
