# Contract compatibility testing

Canonical schemas and examples live here; iOS pins offline mirrors. Production screens are composed in Java. Fixtures are never production screen sources.

Each new committed fixture must document a distinct compatibility behavior or an exact serialization requirement. Business-state combinations belong primarily in Java composer tests. Prefer focused mutations for repetitive invalid cases; first validate the baseline, then assert the intended failure. Keep independently authored shared examples for cross-platform boundaries. There is no fixture-count target.

## Supported consumers

Stephan confirmed auth-v1 is consumed by the default decoder/provider and debug login; auth-composition-v1 by explicit decoder tests and debug alternate layout; auth-composition-v2 by the live app and presentation preview; session-v1 by native bearer-session verification. All remain supported. Retirement needs a separate review and consumer confirmation, never implicit fixture deletion.

## Shared suite

| Path under contracts | Distinct coverage |
| --- | --- |
| v1/fixtures/auth-login.json | Legacy representative login and exact serialization |
| v1/fixtures/session.json | Verified identity response |
| composition-v1/fixtures/alternate-layout.json | Recursive nesting, reordered fields, inline actions, optional secondary omission; also v2 omitted-presentation defaults |
| composition-v2/fixtures/default.json | Production styling and explicit root footer; exact serialization |
| composition-v2/fixtures/alternate.json | Presentation overrides, solid button, supplied progress copy/counts |
| v1/fixtures/invalid/unknown-component.json | Unsupported required component |
| v1/fixtures/invalid/credential-value.json | No credential values in presentation |
| v1/fixtures/invalid/unsafe-navigation.json | Navigation allowlist |
| composition-v1/fixtures/invalid/nested-footer.json | Root-only footer boundary |
| composition-v2/fixtures/invalid/unknown-token.json | Semantic token allowlist |

These ten fixtures plus screen schemas for all three capabilities and session.schema.json are the 14 shared files. Backend-only error.schema.json and client-upgrade-required.json retain HTTP upgrade/error coverage. Retained bytes and all five schemas are unchanged.

## Deleted fixtures and replacement coverage

Before: 41 backend fixtures + 5 schemas = 46 JSON files. After: 11 fixtures + 5 schemas = 16 JSON files. Native mirrors shrink from 44 to 14 (40 to 10 fixtures, four schemas unchanged). These counts describe current coverage, not a quota.

The 40-case Java state matrix covers anonymous/verified identity, all four entitlement sets, all verified onboarding states and both composition capabilities. It checks form/sign-in/signup inclusion, conditional notices, native state gates and absence of private identity/entitlement/token fields. Public HTTP tests separately reject forged state. Legacy output remains exact. Layout and presentation goldens retain serialization comparisons. Parameterized negative tests require specific validator messages.

| Deleted path | Replacement |
| --- | --- |
| `composition-v1/fixtures/anonymous.json` | AuthCompositionTests.accountAndEntitlementStateMatrixNeedsNoJsonSnapshot |
| `composition-v1/fixtures/invalid/credential-value.json` | ContractMutationTests: credential-value |
| `composition-v1/fixtures/invalid/duplicate-field.json` | ContractMutationTests: duplicate-field |
| `composition-v1/fixtures/invalid/duplicate-footer.json` | ContractMutationTests: duplicate-footer |
| `composition-v1/fixtures/invalid/duplicate-form.json` | ContractMutationTests: duplicate-form |
| `composition-v1/fixtures/invalid/duplicate-id.json` | ContractMutationTests: duplicate-id |
| `composition-v1/fixtures/invalid/missing-form.json` | ContractMutationTests: missing-form |
| `composition-v1/fixtures/invalid/nested-navigation.json` | ContractMutationTests: nested-navigation |
| `composition-v1/fixtures/invalid/too-deep.json` | ContractMutationTests: too-deep |
| `composition-v1/fixtures/invalid/unknown-component.json` | ContractMutationTests: unknown-component |
| `composition-v1/fixtures/invalid/unsafe-navigation.json` | ContractMutationTests: unsafe-navigation |
| `composition-v1/fixtures/onboarding-complete.json` | AuthCompositionTests.accountAndEntitlementStateMatrixNeedsNoJsonSnapshot |
| `composition-v1/fixtures/resume-not-entitled.json` | AuthCompositionTests.accountAndEntitlementStateMatrixNeedsNoJsonSnapshot |
| `composition-v1/fixtures/resume-onboarding.json` | AuthCompositionTests.accountAndEntitlementStateMatrixNeedsNoJsonSnapshot |
| `composition-v1/fixtures/signup-unavailable.json` | AuthCompositionTests.accountAndEntitlementStateMatrixNeedsNoJsonSnapshot |
| `composition-v2/fixtures/invalid/excess-padding.json` | ContractMutationTests: excess-padding |
| `composition-v2/fixtures/invalid/excess-spacing.json` | ContractMutationTests: excess-spacing |
| `composition-v2/fixtures/invalid/fractional-spacing.json` | ContractMutationTests: fractional-spacing |
| `composition-v2/fixtures/invalid/gradient-without-start.json` | ContractMutationTests: gradient-without-start |
| `composition-v2/fixtures/invalid/negative-padding.json` | ContractMutationTests: negative-padding |
| `composition-v2/fixtures/invalid/progress-in-form.json` | ContractMutationTests: progress-in-form |
| `composition-v2/fixtures/invalid/progress-missing-label.json` | ContractMutationTests: progress-missing-label |
| `composition-v2/fixtures/invalid/progress-range.json` | ContractMutationTests: progress-range |
| `composition-v2/fixtures/invalid/progress-zero-total.json` | ContractMutationTests: progress-zero-total |
| `composition-v2/fixtures/invalid/raw-color.json` | ContractMutationTests: raw-color |
| `composition-v2/fixtures/invalid/unknown-property.json` | ContractMutationTests: unknown-property |
| `composition-v2/fixtures/invalid/wrong-component-field.json` | ContractMutationTests: wrong-component-field |
| `composition-v2/fixtures/omitted-presentation.json` | ContractMutationTests.sharedBoundariesAndOmittedPresentationStayCompatible |
| `v1/fixtures/invalid/duplicate-id.json` | ContractMutationTests: duplicate-id |
| `v1/fixtures/invalid/unknown-action.json` | ContractMutationTests: unknown-action |

Run `./mvnw verify`. Test-only cleanup must leave production sources, schemas and retained example bytes unchanged. Native validation additionally checks offline provenance, decoder/rendering behavior and actual Debug/Release bundle contents.

## Signup/verification increment

The auth-flow-v1 milestone adds one schema and two distinct shared examples: create-account (new form/legal/operation shape) and invalid confirmation-gate-bypass (native resend boundary). Existing shared bytes remain unchanged. Account-state coverage extends to all three composable capabilities (60 Java cases); other invalid cases remain parameterized mutations. See auth-flow-v1/README.md for native requirements and enablement gates.
