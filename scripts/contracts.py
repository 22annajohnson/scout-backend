#!/usr/bin/env python3
"""Generate self-contained schemas and a deterministic, commit-pinnable mobile export.

Only contracts/source and fixtures/mobile-export.json are authored. Runtime validators
keep their existing self-contained bundle paths; no network schema resolution occurs.
"""
import argparse
import copy
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SCHEMA = "https://json-schema.org/draft/2020-12/schema"
SHARED_PREFIX = "#/$defs/"
SOURCE_PREFIX = "../shared/definitions.schema.json#/$defs/"
ARTIFACT = "contracts/dist/scout-mobile-contracts.zip"


def decode(data):
    def unique(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError("Duplicate JSON key: " + key)
            result[key] = value
        return result
    return json.loads(data, object_pairs_hook=unique)


def encoded(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode()


def walk(value):
    if isinstance(value, dict):
        yield value
        for child in value.values():
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)


def check_refs(schema):
    """Resolve every local JSON pointer, including references in unreachable definitions."""
    for node in walk(schema):
        if "$ref" not in node:
            continue
        ref = node["$ref"]
        if not isinstance(ref, str) or not ref.startswith("#/"):
            raise ValueError("Non-local schema reference: " + str(ref))
        target = schema
        try:
            for part in ref[2:].split("/"):
                part = part.replace("~1", "/").replace("~0", "~")
                target = target[int(part)] if isinstance(target, list) else target[part]
        except (KeyError, ValueError, IndexError, TypeError) as error:
            raise ValueError("Unresolved schema reference: " + ref) from error


def bundle(source, shared):
    output = copy.deepcopy(source)
    if source.get("$schema") != SCHEMA:
        raise ValueError("Expected JSON Schema 2020-12")
    aliases = source.get("$defs", {})
    reverse = {}
    for local, alias in aliases.items():
        if set(alias) != {"$ref"} or not alias["$ref"].startswith(SOURCE_PREFIX):
            raise ValueError("Capability definitions must reference the shared source")
        name = alias["$ref"][len(SOURCE_PREFIX):]
        if name not in shared["$defs"] or name in reverse:
            raise ValueError("Missing or ambiguous shared definition: " + name)
        reverse[name] = local

    def localize(value):
        if isinstance(value, dict):
            result = {}
            for key, child in value.items():
                if key == "$ref":
                    if not child.startswith(SHARED_PREFIX) or child[len(SHARED_PREFIX):] not in reverse:
                        raise ValueError("Capability lacks shared dependency: " + child)
                    result[key] = SHARED_PREFIX + reverse[child[len(SHARED_PREFIX):]]
                else:
                    result[key] = localize(child)
            return result
        if isinstance(value, list):
            return [localize(child) for child in value]
        return value

    if aliases:
        output["$defs"] = {
            local: localize(shared["$defs"][alias["$ref"][len(SOURCE_PREFIX):]])
            for local, alias in aliases.items()
        }
    check_refs(output)
    return output


def safe_path(value):
    if not isinstance(value, str) or not value or "\\" in value:
        raise ValueError("Invalid export path")
    path = PurePosixPath(value)
    if path.is_absolute() or any(part in ("", ".", "..") for part in value.split("/")):
        raise ValueError("Unsafe export path: " + value)
    return value


def archive(entries):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_STORED) as zip_file:
        for name, data in sorted(entries.items()):
            safe_path(name)
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            info.compress_type = zipfile.ZIP_STORED
            zip_file.writestr(info, data)
    return output.getvalue()


def generate(root=ROOT):
    contracts = root / "contracts"
    shared = decode((contracts / "source/shared/definitions.schema.json").read_bytes())
    check_refs(shared)
    outputs = {}
    for path in sorted((contracts / "source").glob("*/*.schema.json")):
        if path.parent.name == "shared":
            continue
        relative = str(path.relative_to(contracts / "source"))
        outputs["contracts/" + relative] = encoded(bundle(decode(path.read_bytes()), shared))
    config = decode((contracts / "mobile-export.json").read_bytes())
    if set(config) != {"version", "files"} or config["version"] != 1:
        raise ValueError("Invalid mobile export version")
    entries, index, locals_seen = {}, [], set()
    for item in sorted(config["files"], key=lambda item: item["source"]):
        if set(item) != {"source", "local", "kind", "mobileBundle"}:
            raise ValueError("Invalid export entry")
        source, local = safe_path(item["source"]), safe_path(item["local"])
        if not source.startswith("contracts/") or not local.startswith("Resources/"):
            raise ValueError("Export paths must stay in contracts and Resources")
        if source in entries or local in locals_seen:
            raise ValueError("Duplicate export source or destination")
        if item["kind"] not in ("schema", "fixture") or type(item["mobileBundle"]) is not bool:
            raise ValueError("Invalid export kind or mobileBundle")
        if item["kind"] == "schema" and (item["mobileBundle"] or source not in outputs):
            raise ValueError("Schemas must be generated and never mobile-bundled")
        path = (root / source).resolve()
        if not path.is_relative_to(contracts.resolve()):
            raise ValueError("Export escapes contract directory")
        data = outputs[source] if source in outputs else path.read_bytes()
        decode(data)
        entries[source] = data
        locals_seen.add(local)
        index.append({**item, "sha256": hashlib.sha256(data).hexdigest()})
    entries["index.json"] = encoded({"version": 1, "files": index})
    outputs[ARTIFACT] = archive(entries)
    outputs[ARTIFACT + ".sha256"] = (hashlib.sha256(outputs[ARTIFACT]).hexdigest() + "  scout-mobile-contracts.zip\n").encode()
    return outputs


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Fail if checked-in generated outputs differ")
    args = parser.parse_args()
    outputs = generate()
    existing = {str(path.relative_to(ROOT)) for path in (ROOT / "contracts").glob("**/*.schema.json")
                if "source" not in path.relative_to(ROOT / "contracts").parts}
    expected = {name for name in outputs if name.endswith(".schema.json")}
    if existing - expected:
        raise ValueError("Schema bundle has no authored source: " + ", ".join(sorted(existing - expected)))
    if outputs != generate():
        raise ValueError("Contract output is not reproducible")
    stale = []
    for name, data in outputs.items():
        path = ROOT / name
        if args.check:
            if not path.is_file() or path.read_bytes() != data:
                stale.append(name)
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    if stale:
        raise SystemExit("Regenerate with python3 scripts/contracts.py: " + ", ".join(stale))
    print(f"Verified {len(outputs)-2} schema bundles and reproducible {ARTIFACT}" if args.check else "Generated contract bundles and mobile archive")


if __name__ == "__main__":
    main()
