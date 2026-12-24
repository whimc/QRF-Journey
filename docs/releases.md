# Publishing WHIMC Journey

The [WHIMC release workflow](../.github/workflows/whimc-release.yml) checks pull requests into `QRF-WHIMC-update`. A push to that branch, including a merged pull request, publishes a [GitHub release](https://github.com/whimc/QRF-Journey/releases) when the Bukkit plugin sources, shared libraries, Gradle build inputs or `whimc.version` change. Changes confined to documentation, tests or workflow files do not publish a release.

## Choosing a release line

[whimc.version](../whimc.version) sets the minimum version for the selected line. Git tags record published builds. The workflow updates the version only in its build workspace.

| File value | Existing relevant tags | Next build |
| --- | --- | --- |
| `1.5.0-preview.2` | `v1.5.0-preview.2` | `v1.5.0-preview.3` as a prerelease |
| `1.5.0` | Only previews of 1.5.0 | `v1.5.0` as a stable release |
| `1.5.0` | `v1.5.0`, `v1.5.1` | `v1.5.2` as a stable release |

To promote a tested preview, change the file to the desired stable version in a reviewed PR. To start another preview series, choose a new base version, for example `1.6.0-preview.1`. Preview releases preserve the current stable download.

## Checking a build

The workflow runs the Python tests and Gradle tests with Java 25, builds the shaded Bukkit JAR, checks the version in `plugin.yml` and uploads the JAR and its SHA-256 checksum. Only the publish job can write a release. Pull requests produce temporary build artifacts. Server installation remains manual.

To rebuild a published version locally, check out its tag in a clean working copy, put the exact tag version without the initial `v` in `whimc.version` in that copy, then run `bash gradlew --no-daemon test :bukkit:shadowJar`. The installable JAR is in `bukkit/build/libs/`.

After a failed build, resolve the failure and rerun the workflow for the branch push. A rerun skips publication when a later release already contains the commit. If a publication was interrupted, inspect existing tags and draft releases before retrying.
