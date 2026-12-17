# Contract source and mobile artifact

Edit **`source/`**, not the generated `*/screen.schema.json` or `*/response.schema.json` bundles. Shared definitions live in `source/shared/definitions.schema.json`; small capability schemas select their exact variants. Existing fixtures remain authored examples, not production screen sources. Java composers continue to assemble production screens.

```sh
python3 scripts/contracts.py          # regenerate readable bundles and deterministic ZIP
python3 scripts/contracts.py --check  # resolve all references; verify exact reproducibility
python3 -m unittest discover -s scripts/tests -v
./mvnw verify                        # includes offline JSON Schema 2020-12 meta-validation
```

The generator resolves shared dependencies, including recursive containers, into self-contained bundles for current Java validators. The registry and profile base feed contextual validators directly. Account, session and error schemas are checked at source. CI rejects unresolved/network references, invalid schemas, stale bundles or archive drift. Generated source/dist files are excluded from runtime resources; only validator bundles are packaged. Do not update golden fixtures unless serialized behavior intentionally changes.

## Mobile consumption

`mobile-export.json` owns the export list and resource names. `dist/scout-mobile-contracts.zip` is a generated, tracked ZIP (stored entries, sorted paths, fixed timestamp/mode); `dist/scout-mobile-contracts.zip.sha256` contains its digest. Pin **both the full backend commit and archive SHA-256**, never a branch, latest release or expiring workflow URL. Retrieve through the existing public GitHub repository's contents API at that commit. No new service/repository or private token configuration is needed.

`index.json` has version 1 and entries `{source, local, kind, mobileBundle, sha256}`. ZIP member names equal `source`; verify the archive hash, unique safe paths, exact member set and every file hash before use. Cache by archive hash; permit offline builds from a verified cache and explicit fetch on a cache miss. Do not infer trust from an existing cache directory. The iOS consumer generates Debug/test resource files from `mobileBundle: true`; Release contains none. The archive includes only consumed fixtures and its index.

## Audit and rollout

Existing pins keep working. Update the native pin on the next fixture change. Backend-only schema changes leave the mobile archive unchanged. See [testing guidance](TESTING.md).
