"""Block changed historical SQL, missing versions and standalone transaction wrappers."""
import hashlib
from pathlib import Path
import re

root = Path("db/migrations")
historical = Path(".github/database/baseline.sha256").read_text().splitlines()
if len(historical) != 11:
    raise SystemExit("Expected exactly V001 through V011")
files = sorted(root.iterdir())
if len(files) < 11:
    raise SystemExit("Missing baseline migrations")
for version, path in enumerate(files, 1):
    if path.is_symlink() or not path.is_file() or not re.fullmatch(rf"V{version:03}__[a-z0-9_]+\.sql", path.name):
        raise SystemExit(f"Expected a single regular V{version:03} migration")
    if version <= 11:
        if historical[version-1] != f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path}":
            raise SystemExit(f"Changed V{version:03} baseline migration")
    elif re.search(r"(?im)^\s*(BEGIN|COMMIT|ROLLBACK)\s*;", path.read_text()):
        raise SystemExit("Flyway owns the transaction for new migrations")
