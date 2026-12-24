# Build a walking field

A field stores one next step per reachable player position for one public waypoint in one world. A camper can join the route anywhere covered by the file. The builder searches backwards from all eligible arrival cells, so starts on opposite sides of an exhibit can lead to different entrances.

Use Python 3.9 or newer with an **offline copy** of a Java Edition world containing `uid.dat` and `region/*.mca`. The builder reads modern section palettes (Minecraft 1.18 and later) with gzip, zlib or uncompressed chunks. It skips missing and partially generated chunks. An unreadable chunk, an external chunk or an unsupported compression scheme stops the build. The script replaces the specified output file only after a successful build.

## Reproduce the pilot fields

Run from the repository root. Change the input and output directories to match your workspace. The target boxes are provisional observation areas for staff to review in game.

```sh
worlds=../qrf-whimc-server-local/worlds
out=../WHIMC-navigation-review
mkdir -p "$out"

python3 scripts/build_walk_field.py \
  --world "$worlds/NoMoon" --waypoint poi-coast_south \
  --bounds -100 65 -40 50 130 292 \
  --goal -32 70 272 32 86 287 --goal-floor coarse_dirt \
  --surface-only --output "$out/coast.jwf"

python3 scripts/build_walk_field.py \
  --world "$worlds/TiltedWarm" --waypoint poi-rabbits \
  --bounds 95 64 80 215 108 200 \
  --goal 118 69 102 128 76 112 \
  --floors grass_block,dirt,coarse_dirt,smooth_stone,stone,gravel,andesite \
  --goal-floor grass_block --allow-grass --surface-only --output "$out/rabbits.jwf"

python3 -B -m unittest discover -s scripts
```

| Local world and objective | Modeled positions | Reachable positions | Goals | Example spawn → arrival | Moves |
| --- | ---: | ---: | ---: | --- | ---: |
| NoMoon, southern coast | 41,738 | 41,142 | 928 | (−52, 75, −20) → (−32, 75, 272) | 299 |
| TiltedWarm, rabbits | 10,780 | 9,578 | 101 | (189, 83, 174) → (118, 71, 109) | 178 |

These numbers measure connectivity in the sampled map. NoMoon's original marker (0, 71, 335) lies beyond the local WorldGuard perimeter at Z 292. This pilot uses bare ground inside the perimeter. The TiltedWarm marker (123, 72, 107) is one of the rabbit goals. Only the perimeter covered that marker in the local regional data. Verify that participants can observe the intended features from the proposed arrival areas.

To try a field on a test server, copy its file to `plugins/Journey/fields/` and select the corresponding entry from [the sample configuration](../bukkit/src/main/resources/region-goals.example.yml). Verify the world UUID and public waypoint ID. Rebuild after changing terrain, goals or movement rules. The binary contains no terrain revision. A shared world UUID alone cannot detect a stale map.

## Select the terrain and destination

- Both `--bounds` and `--goal` use inclusive `minX minY minZ maxX maxY maxZ` at the player's feet. Repeat `--goal` to offer several entrances. Use identical corners for a point. Each goal box must be within the scan bounds and within the intended runtime destination.
- By default the builder examines every qualifying floor in a column. Use `--surface-only` to keep just the highest qualifying position, which may be under a roof or canopy. Leave it off for stacked interiors.
- Default floors are grass blocks, dirt and coarse dirt. `--floors` replaces this list. See `--help` for the supported full blocks. `--goal-floor` filters the offline endpoints only. A runtime region may accept additional positions within its geometry.
- A standing position needs two air blocks, including cave air. `--allow-grass` also permits short and tall grass. A diagonal step requires both side positions to be walkable. A cardinal step up or down one block requires overhead clearance on the lower side. An uphill landing must have air at the feet because Journey counts grass as one block high in its jump check. The respective costs for level, diagonal, uphill and downhill movement are 10, 14, 27 and 18. These are routing preferences, not durations.
- Each run handles one world, up to 16,384 chunks and one million modeled positions. Restrict the bounds to the area where repeat visits justify storing a field. An absent starting position needs a runtime search.
- The builder reads terrain only. Review access policies, portal triggers, barriers, floors and sight lines separately. Test with participant permissions. In the local pilot, none of the stored feet or head cells intersected a configured WHIMC-Portals source cuboid. That check is specific to this snapshot.

## JWF1 layout

One gzip member contains big-endian values. A reader must consume it to EOF to verify the gzip checksum.

| Data | Encoding |
| --- | --- |
| Magic | Four ASCII bytes `JWF1` |
| World ID | 16 bytes copied from Bukkit's `uid.dat` |
| Waypoint ID | Unsigned 16-bit byte count followed by 1–128 ASCII letters, digits, underscores or hyphens, compatible with Java `readUTF()` |
| Record count | Signed 32-bit integer, 1 to 1,000,000 |
| Records | Three signed 32-bit coordinates X, Y, Z followed by three signed bytes ΔX, ΔY, ΔZ, sorted by X, Y, Z |

A zero displacement marks an arrival. Other records point to another entry using a single permitted step. Every step strictly lowers the cost to reach a goal. The builder omits disconnected positions.
