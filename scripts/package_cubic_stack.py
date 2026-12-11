#!/usr/bin/env python3
"""Build the private Fabric jar-in-jar edition from pinned upstream binaries."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
import urllib.request
import zipfile


# The runtime proven with Minecraft 1.21.1. BCC permits neither binary nor source
# redistribution. This task fetches it from the publisher for private installation.
STACK = (
    ("bettercubicchunks", "0.1.1+mc1.21.1",
     "bettercubicchunks-fabric-0.1.1+mc1.21.1.jar",
     "https://mediafilez.forgecdn.net/files/9091/780/bettercubicchunks-fabric-0.1.1%2Bmc1.21.1.jar",
     "8660f6e18fafaaa1dea2ef344e86188a943b0f3661c65fdcd294f326f3c6e8b6"),
    ("distanthorizons", "3.3.4+cubic.1",
     "DistantHorizons-3.3.4+cubic.1-1.21.1-fabric-neoforge.jar",
     "https://github.com/falling-colud/Distant-Horizons-Cubic/releases/download/3.3.4%2Bcubic.1/"
     "DistantHorizons-3.3.4%2Bcubic.1-1.21.1-fabric-neoforge.jar",
     "ceb0ef913fa5114c4dda8e8eb3b68fe74b5ca24c89952e427b83cb2595b69285"),
    ("fabric-api", "0.116.15+1.21.1", "fabric-api-0.116.15+1.21.1.jar",
     "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.116.15%2B1.21.1/"
     "fabric-api-0.116.15%2B1.21.1.jar",
     "a61a10f730ab8aa45ff42486ee65699e6e51c28a0c168deb161e7d4029473aa3"),
)
RENDERERS = (
    ("sodium", "0.8.13+mc1.21.1", "sodium-fabric-0.8.13+mc1.21.1.jar",
     "https://cdn.modrinth.com/data/AANobbMI/versions/SMxNOGZ6/sodium-fabric-0.8.13%2Bmc1.21.1.jar",
     "3d43c14985a4deb19c654aad3393b454cf57e1ebcbba86c4ae6a98dfc60eca2d"),
    ("iris", "1.8.14-beta.1+mc1.21.1", "iris-fabric-1.8.14-beta.1+mc1.21.1.jar",
     "https://cdn.modrinth.com/data/YL57xq9U/versions/bAo1Qhte/iris-fabric-1.8.14-beta.1%2Bmc1.21.1.jar",
     "0ceb694040b4628bf3fa02286cfe5f0db833195669ab07f8caa4001359763eff"),
)
MANIFEST = "fabric.mod.json"
PROVENANCE = "META-INF/ungravity/cubic-stack.json"


def inspect_artifact(path, digest, mod_id, version):
    with path.open("rb") as binary:
        actual = hashlib.file_digest(binary, "sha256").hexdigest()
    if actual != digest:
        raise ValueError(f"{path.name} SHA-256 mismatch: expected {digest}, got {actual}")
    with zipfile.ZipFile(path) as jar:
        metadata = json.loads(jar.read(MANIFEST))
    if (metadata["id"], metadata["version"]) != (mod_id, version):
        raise ValueError(f"{path.name} has unexpected Fabric ID or version")


def upstream_jar(cache, dependency, offline):
    mod_id, version, name, url, digest = dependency
    path = cache / name
    if not path.exists():
        if offline:
            raise FileNotFoundError(f"Verified upstream JAR needed in offline cache: {path}")
        with tempfile.TemporaryDirectory(dir=cache) as pending:
            partial = Path(pending) / name
            request = urllib.request.Request(url, headers={"User-Agent": "Ungravity-cubic-stack"})
            with urllib.request.urlopen(request, timeout=45) as response, partial.open("xb") as output:
                shutil.copyfileobj(response, output)
            inspect_artifact(partial, digest, mod_id, version)
            partial.replace(path)
    inspect_artifact(path, digest, mod_id, version)
    return path


def adapt_bcc_sodium(bcc, sodium, output):
    """Skip the legacy options-page hook if the bundled Sodium has replaced that screen."""
    target = "net/caffeinemc/mods/sodium/client/gui/SodiumGameOptionPages.class"
    with zipfile.ZipFile(sodium) as renderer:
        if target in renderer.namelist():
            return bcc
    config_path = "bettercubicchunks.mixins.json"
    obsolete = "compat.sodium.SodiumGameOptionPagesMixin"
    with zipfile.ZipFile(bcc) as original:
        config = json.loads(original.read(config_path))
        if obsolete not in config.get("client", []):
            return bcc
        config["client"].remove(obsolete)
        with zipfile.ZipFile(output, "x") as patched:
            for entry in original.infolist():
                data = original.read(entry)
                if entry.filename == config_path:
                    data = (json.dumps(config, indent=2) + "\n").encode()
                patched.writestr(entry, data)
    return output


def package(base_jar, output, cache, offline, include_renderers):
    if base_jar.resolve() == output.resolve():
        raise ValueError("The cubic edition requires a different output path from the base mod")
    cache.mkdir(parents=True, exist_ok=True)
    output.parent.mkdir(parents=True, exist_ok=True)

    with zipfile.ZipFile(base_jar) as source, tempfile.TemporaryDirectory(dir=output.parent) as pending:
        metadata = json.loads(source.read(MANIFEST))
        if metadata.get("id") != "drmd" or PROVENANCE in source.namelist():
            raise ValueError("Expected the standard remapped Ungravity JAR")
        filenames = source.namelist()
        if len(set(filenames)) != len(filenames):
            raise ValueError("The standard JAR has duplicate entries")
        if any(name.startswith("META-INF/") and name.endswith((".SF", ".RSA", ".DSA", ".EC"))
               for name in filenames):
            raise ValueError("A signed Ungravity JAR cannot be repackaged")

        specs = STACK + RENDERERS if include_renderers else STACK
        dependencies = [(spec, upstream_jar(cache, spec, offline)) for spec in specs]
        nested = metadata.setdefault("jars", [])
        metadata["depends"]["fabricloader"] = ">=0.19.5"
        metadata["depends"]["fabric-api"] = ">=0.116.15"
        # A newer standalone DH can otherwise replace the nested fork and fail BCC's mixins.
        dh_version = next(version for mod_id, version, *_ in specs if mod_id == "distanthorizons")
        metadata["depends"]["distanthorizons"] = f"={dh_version}"
        metadata.setdefault("custom", {})["drmd:cubic_dh"] = dh_version
        metadata["entrypoints"].setdefault("preLaunch", []).append(
            "com.terminaldetector.drmd.world.compat.CubicStackPreLaunch")
        metadata["description"] += " Private Cubic Stack edition with the native cubic LOD providers."
        if include_renderers:
            metadata["description"] += " Includes Sodium and Iris on the client."
        provenance = {
            "distribution": "Private installation only. Better Cubic Chunks requires permission for redistribution.",
            "minecraft": "1.21.1",
            "fabricLoaderMin": "0.19.5",
            "profile": "cubic-render-stack" if include_renderers else "cubic-stack",
            "providers": [],
        }
        partial = Path(pending) / output.name
        with zipfile.ZipFile(partial, "x", zipfile.ZIP_DEFLATED) as jar:
            for entry in source.infolist():
                if entry.filename != MANIFEST:
                    jar.writestr(entry, source.read(entry))
            for spec, artifact in dependencies:
                mod_id, version, name, url, digest = spec
                source_digest = digest
                if include_renderers and mod_id == "bettercubicchunks":
                    sodium = next(path for spec, path in dependencies if spec[0] == "sodium")
                    packaged = adapt_bcc_sodium(artifact, sodium, Path(pending) / name)
                    if packaged != artifact:
                        artifact = packaged
                        with artifact.open("rb") as binary:
                            digest = hashlib.file_digest(binary, "sha256").hexdigest()
                location = f"META-INF/jars/{name}"
                if location in filenames:
                    raise ValueError(f"Unexpected duplicate embedded archive: {location}")
                nested.append({"file": location})
                provenance["providers"].append({
                    "id": mod_id, "version": version, "file": location, "source": url, "sha256": digest,
                })
                if digest != source_digest:
                    provenance["providers"][-1]["sourceSha256"] = source_digest
                    provenance["providers"][-1]["patch"] = "Skip the unavailable legacy Sodium options page"
                entry = zipfile.ZipInfo(location)
                entry.compress_type = zipfile.ZIP_STORED
                with artifact.open("rb") as binary, jar.open(entry, "w") as embedded:
                    shutil.copyfileobj(binary, embedded)
            for location, document in ((MANIFEST, metadata), (PROVENANCE, provenance)):
                jar.writestr(zipfile.ZipInfo(location), json.dumps(document, indent=2) + "\n")

        with zipfile.ZipFile(partial) as jar:
            corrupt = jar.testzip()
            if corrupt:
                raise ValueError(f"Corrupt nested edition entry: {corrupt}")
            for provider in provenance["providers"]:
                with jar.open(provider["file"]) as binary:
                    actual = hashlib.file_digest(binary, "sha256").hexdigest()
                if actual != provider["sha256"]:
                    raise ValueError(f"Embedded bytes differ for {provider['id']}")
        partial.replace(output)
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_jar", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--cache-dir", required=True, type=Path)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--include-renderers", action="store_true", help="Also embed the pinned Sodium and Iris pair")
    args = parser.parse_args()
    try:
        output = package(args.base_jar, args.output, args.cache_dir, args.offline, args.include_renderers)
    except (KeyError, OSError, ValueError, zipfile.BadZipFile) as error:
        parser.exit(1, f"Cubic Stack: {error}\n")
    print(f"Private Cubic Stack edition → {output}")


if __name__ == "__main__":
    main()
