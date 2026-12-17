"""Compare known migration objects without printing remote identifiers or secret values."""
from pathlib import Path
import sys


def inventory(path):
    return dict(line.rsplit("|", 1) for line in Path(path).read_text().splitlines())


def compare(base, seed, actual):
    if "table:match_message" not in base or not base.items() <= seed.items():
        raise SystemExit("Invalid local V011 reference inventories")
    if actual == base or actual == seed:
        print("Verified V011 including all audited development extras")
        return
    for key in sorted(seed):
        if key in base or key in actual:
            if actual.get(key) != seed[key]:
                print("Missing or different:", key)
    print("Unknown objects or grants:", len(actual.keys() - seed.keys()))
    raise SystemExit("V011 or development extras differ. Review before baselining.")


if __name__ == "__main__":
    compare(*(inventory(path) for path in sys.argv[1:]))
