"""Ensure the packaged service keeps its input validators and omits CI-only bundles."""
from pathlib import Path
from zipfile import ZipFile

jar, = Path("target").glob("*.jar")
prefix = "BOOT-INF/classes/contracts/"
with ZipFile(jar) as archive:
    schemas = {name[len(prefix):] for name in archive.namelist()
               if name.startswith(prefix) and name.endswith(".schema.json")}

required = {"onboarding-v1/action.schema.json", "profile-builder-v1/action.schema.json",
            "swipe-v1/action.schema.json", "presentation-tree-v1/contexts/profile-builder-v1/response.schema.json"}
excluded = {"match-inbox-v1/response.schema.json", "presentation-tree-v1/contexts/match-inbox-v1/response.schema.json",
            "messages-v1/response.schema.json", "swipe-v1/response.schema.json",
            "presentation-tree-v1/contexts/swipe-v1/response.schema.json",
            "presentation-tree-v1/registry.schema.json", "profile-builder-v1/response.schema.json",
            "v1/session.schema.json", "v1/account.schema.json", "v1/error.schema.json"}
if required - schemas or excluded & schemas:
    raise SystemExit(f"Missing runtime schemas {required - schemas}, unexpected bundles {excluded & schemas}")
print(f"Verified {len(schemas)} packaged schemas")
