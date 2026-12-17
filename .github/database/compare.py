"""Compare known migration objects without printing remote identifiers or secret values."""
from pathlib import Path
import sys


def inventory(path):
    return dict(line.rsplit("|", 1) for line in Path(path).read_text().splitlines())


def compare(ten, eleven, actual):
    if not ten or not ten.items() <= eleven.items() or "table:match_message" not in eleven.keys() - ten.keys():
        raise SystemExit("Invalid local reference inventories")
    expected = eleven if (eleven.keys() - ten.keys()) & actual.keys() else ten
    changes = sorted(key for key, digest in expected.items() if actual.get(key) != digest)
    for key in changes[:30]:
        print("Missing or different:", key)
    if changes:
        raise SystemExit(f"Review {len(changes)} differences before baselining.")
    print("Known objects match", "V011" if expected is eleven else "V010")
    print("Additional objects or grants requiring review:", len(actual.keys() - expected.keys()))
    print("Read-only comparison only. No migration history recorded.")


if __name__ == "__main__":
    compare(*(inventory(path) for path in sys.argv[1:]))
