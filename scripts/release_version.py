"""Select the next WHIMC version from the configured release line and Git tags."""

from pathlib import Path
import re
import subprocess


# Keep preview builds on their own sequence until staff select a stable version.
NUMBER = r"(?:0|[1-9][0-9]*)"
VERSION = re.compile(rf"({NUMBER}\.{NUMBER})\.({NUMBER})(?:-preview\.({NUMBER}))?")


def next_version(configured, tags):
    match = VERSION.fullmatch(configured)
    if not match:
        raise ValueError("Expected X.Y.Z or X.Y.Z-preview.N in whimc.version")
    series, patch, preview = match.groups()
    highest = int(preview if preview is not None else patch) - 1
    for tag in tags:
        prior = VERSION.fullmatch(tag.removeprefix("v")) if tag.startswith("v") else None
        if not prior or prior[1] != series:
            continue
        if preview is None:
            if prior[3] is None:
                highest = max(highest, int(prior[2]))
        elif prior[3] is None and int(prior[2]) >= int(patch):
            raise ValueError(f"{tag} is already stable. Select a newer preview line.")
        elif prior[2] == patch and prior[3] is not None:
            highest = max(highest, int(prior[3]))
    prefix = f"{series}.{patch}-preview" if preview is not None else series
    return f"{prefix}.{highest + 1}"


def git_tags(*options):
    return subprocess.check_output(
        ["git", "tag", "--list", *options, "v[0-9]*"], text=True
    ).splitlines()


if __name__ == "__main__":
    # A rerun of an already tagged build or its ancestor must not publish again.
    if not any(VERSION.fullmatch(t[1:]) for t in git_tags("--contains", "HEAD")):
        print(next_version(Path("whimc.version").read_text().strip(), git_tags()))
