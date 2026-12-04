"""Build or apply the Cubism Extended patch for Coolpick's original Cubism JAR."""

import argparse
import hashlib
import json
from pathlib import Path
import sys
from tempfile import NamedTemporaryFile
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile


UPSTREAM = "https://www.curseforge.com/minecraft/mc-mods/cubism/files/9975033"
PATCH = "cubism-base-patch.zip"
MANIFEST = "cubism-patch.json"


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def files(archive):
    return {entry.filename for entry in archive.infolist() if not entry.is_dir()}


def create(original, compatible, distribution):
    distribution.mkdir(parents=True, exist_ok=True)
    with ZipFile(original) as source, ZipFile(compatible) as target:
        metadata = json.loads(source.read("fabric.mod.json"))
        if (metadata["id"], metadata["version"]) != ("cubism", "0.2.0"):
            raise ValueError("The patch needs Coolpick's Cubism 0.2.0 as its base.")
        before, after = files(source), files(target)
        manifest = {
            "upstreamSha256": digest(original),
            "target": compatible.name,
            "removed": sorted(before - after),
        }
        with ZipFile(distribution / PATCH, "w", ZIP_DEFLATED) as patch:
            patch.writestr(MANIFEST, json.dumps(manifest))
            for name in sorted(after):
                data = target.read(name)
                if name not in before or source.read(name) != data:
                    patch.writestr(name, data)


def apply(original, mods, patch_path):
    if not original.is_file():
        raise ValueError(f"Download Coolpick's Cubism 0.2.0 JAR first. {UPSTREAM}")
    if original.resolve().parent == mods.resolve():
        raise ValueError("Move the original JAR out of the mods folder. Keep it as a backup.")
    with ZipFile(patch_path) as patch:
        manifest = json.loads(patch.read(MANIFEST))
        if digest(original) != manifest["upstreamSha256"]:
            raise ValueError(f"This does not match Coolpick's Cubism 0.2.0 release. {UPSTREAM}")
        target_name = manifest["target"]
        if Path(target_name).name != target_name or not target_name.endswith(".jar"):
            raise ValueError("Invalid target name in the patch.")
        mods.mkdir(parents=True, exist_ok=True)
        destination = mods / target_name
        if destination.exists():
            raise ValueError(f"Compatible Cubism already exists at {destination}")
        with NamedTemporaryFile(dir=mods, suffix=".tmp", delete=False) as temporary:
            temporary_path = Path(temporary.name)
        try:
            with ZipFile(original) as source, ZipFile(temporary_path, "w", ZIP_DEFLATED) as target:
                changes = files(patch) - {MANIFEST}
                for name in sorted(files(source) - set(manifest["removed"]) - changes):
                    target.writestr(name, source.read(name))
                for name in sorted(changes):
                    target.writestr(name, patch.read(name))
            temporary_path.replace(destination)
        finally:
            temporary_path.unlink(missing_ok=True)
    print(f"Installed the compatible build of Coolpick's Cubism at {destination}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    build = commands.add_parser("create")
    build.add_argument("original", type=Path)
    build.add_argument("compatible", type=Path)
    build.add_argument("distribution", type=Path)
    install = commands.add_parser("apply")
    install.add_argument("original", type=Path)
    install.add_argument("mods", type=Path)
    install.add_argument("--patch", type=Path, default=Path(__file__).with_name(PATCH))
    args = parser.parse_args()
    try:
        if args.command == "create":
            create(args.original, args.compatible, args.distribution)
        else:
            apply(args.original, args.mods, args.patch)
    except (BadZipFile, OSError, ValueError, KeyError) as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
