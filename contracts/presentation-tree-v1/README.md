# Shared presentation registry

Clients opt in with `X-Scout-Components: presentation-tree-v1` alongside the existing capability. Supported contexts are auth-recovery-v1, onboarding-v2, swipe-v1 and match-inbox-v1. Missing header preserves the existing contract; unknown registry/context combinations return 426. No existing capability is retired.

The shared portable vocabulary is Text, Stack/AuthStack, AuthIntroduction, AuthNotice, AuthProgress, StatGrid, IconRows, ProfileIdentity and MatchVibe. Both stack spellings support compact/regular/spacious and optional bundled `leadingIcon: play`. Text body/caption defaults to secondary; headline/label/display defaults to primary. Explicit presentation wins.

`contracts/source/shared/definitions.schema.json` owns parameter definitions. The registry alias schema owns the portable union. `contexts.json` identifies root/body slots; `scripts/contracts.py` generates contextual bundles from that single union, retaining each context's safe nonportable children. Do not hand-edit generated bundles or copy portable lists into page validators.

Root-only navigation/footer/media rules, credential form children, gallery identity slots, actor/event/photo bindings and native-state gates remain contextual. All nodes retain depth6/count100/unique-ID bounds; progress and item uniqueness are checked centrally. Portable identities/vibes are not restricted to one per body.

The backend demo flag `scout.presentation.registry-demo=true` inserts existing typed Notice and StatGrid records above Messages rows only for negotiated clients. Counts come from the actual page. No new fixture is needed: tests insert the same portable nodes into existing canonical examples across all four contexts and reject invalid protected-slot insertion. No database migration is required.
