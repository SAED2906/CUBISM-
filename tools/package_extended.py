"""Package the changed Cubism classes and resources with the Extended mod."""

import argparse
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


def entries(archive):
    return {item.filename for item in archive.infolist() if not item.is_dir()}


def package(original_path, fork_path, addon_path, output):
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(original_path) as original, ZipFile(fork_path) as fork, ZipFile(addon_path) as addon:
        upstream = json.loads(original.read("fabric.mod.json"))
        extension = json.loads(addon.read("fabric.mod.json"))
        if upstream["id"] != "cubism" or extension["depends"]["cubism"] != "=" + upstream["version"]:
            raise ValueError("The supplied Cubism release does not match Extended's Fabric dependency.")

        # Keep the upstream metadata and resources in Coolpick's JAR. Fabric still
        # loads Cubism's entrypoints, resolving the changed classes from Extended.
        original_names = entries(original)
        addon_names = entries(addon)
        with ZipFile(output, "w", ZIP_DEFLATED) as result:
            for name in sorted(addon_names):
                result.writestr(name, addon.read(name))
            for name in sorted(entries(fork) - addon_names):
                if name == "fabric.mod.json" or name.startswith("META-INF/"):
                    continue
                content = fork.read(name)
                if name not in original_names or original.read(name) != content:
                    result.writestr(name, content)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for argument in ("original", "fork", "addon", "output"):
        parser.add_argument(argument, type=Path)
    args = parser.parse_args()
    package(args.original, args.fork, args.addon, args.output)
