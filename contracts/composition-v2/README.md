# Server-selected component presentation

Capability `auth-composition-v2` extends composition-v1 with optional typed node/button `presentation` and AuthProgress. Retained capabilities `auth-v1` and `auth-composition-v1` do not receive these fields. Envelope and component versions remain 1 within the explicitly negotiated grammar. All composition-v1 container, identity/state, native operation and authorization rules remain in force. No flow expansion, new credentials endpoint or persistence is included.

The BFF selects semantic tokens and bounded values through Java parameter records. Native maps tokens to bundled assets and applies the supplied values; it must not replace them with screen-specific styling. There are no raw colors, CSS, scripts, remote assets or expressions. Every production v2 login node/button receives explicit server defaults; optional style omission supports reuse and migration. Presentation is never authorization.

## Allowed fields

| Component | Optional presentation fields |
| --- | --- |
| AuthScreen | foreground, accent, background, padding, spacing, alignment |
| AuthStack | foreground, background, padding, spacing, alignment |
| AuthNavigation | foreground, background, padding, alignment |
| AuthIntroduction | foreground, secondaryForeground, accent, background, padding, spacing, alignment |
| AuthNotice | foreground, secondaryForeground, accent, background, border, padding, spacing, alignment |
| AuthForm | foreground, background, border, padding, spacing, alignment |
| AuthField | foreground, secondaryForeground, accent, background, border, padding, spacing, alignment |
| AuthActions | background, padding, spacing, alignment |
| AuthProgress | foreground, accent, background, border, padding, spacing, alignment |
| Button | foreground, background, backgroundEnd, padding |

Foreground/secondaryForeground: `text.primary`, `text.secondary`, `text.inverse`, `accent.mint`, `accent.cyan`, `accent.blue`. Accent: the three accent tokens only. Node background: `surface.canvas`, `surface.glass`, `surface.elevated`, `surface.subtle`, `clear`. Border: `border.glass`, `clear`. Button background/backgroundEnd: node backgrounds plus accent tokens. Unknown or role-inappropriate tokens reject the entire document.

Padding is an object requiring all four integer fields `top`, `trailing`, `bottom`, `leading`, each 0–48 points. It replaces the component's existing content inset; never add it on top of the same native inset. Field padding replaces the input-box inset, form/notice padding replaces panel inset, and screen padding replaces page inset. Spacing is integer 0–32 points between internal arranged elements. AuthStack presentation.spacing overrides parameters.spacing. Alignment is leading/center/trailing within the component's available width, retaining parent ordering. Root remains fixed/non-scrollable; native safe-area handling, secure text entry, Dynamic Type and minimum touch targets are preserved.

Button backgroundEnd requires an explicitly supplied background and creates a two-color gradient. Background supplied alone means solid, even if the native primary default was a gradient. Missing button background fields retain that button role's existing default. Omitted fields use the following component defaults; explicit values override only their corresponding defaults, not siblings/descendants. A child's explicit styling takes precedence over container inheritance.

## Defaults and semantic roles

| Component | Foreground / secondary / accent | Background / border | Padding | Spacing / alignment |
| --- | --- | --- | --- | --- |
| Screen | primary / — / cyan | canvas / — | 24 all sides | 16 / leading |
| Stack | primary / — / — | clear / — | 0 | compact 8, regular 16 / leading |
| Navigation | primary / — / — | clear / — | 0 | — / leading |
| Introduction | primary / secondary / mint | clear / — | 0 | 12 / leading |
| Notice | primary / secondary / cyan | elevated / glass border | 20 | 8 / leading |
| Form | primary / — / — | elevated / glass border | 20 | 16 / leading |
| Field | primary / secondary / cyan | glass / glass border | top/bottom 0, leading/trailing 16 | 8 / leading |
| Actions | — / — / — | clear / — | 0 | 8 / leading |
| Progress | secondary / — / cyan | clear / glass border | 0 | 8 / leading |
| Primary button | inverse | mint→blue gradient | 16 | native touch minimum |
| Secondary button | cyan | clear | 12 | native touch minimum |

Names in the defaults table abbreviate full tokens above. Introduction foreground controls title, secondaryForeground detail, accent eyebrow. Notice foreground controls title, secondaryForeground detail, accent status icon. Field foreground controls input/label, secondaryForeground helper/placeholder, accent cursor/reveal affordance. Progress foreground controls its label, accent active segments, border inactive segments. Surfaces/backgrounds replace the primitive surface; root canvas remains beneath its bundled atmosphere. Container foreground is inherited only where a descendant does not set a local foreground.

## Server-driven progress copy

AuthProgress is a leaf allowed directly under AuthScreen or AuthStack, never Form. Parameters are required: `label` (1–120 Unicode code points), `accessibilityLabel` (1–240), integer `current` (0–total), integer `total` (1–12). The native component renders both strings verbatim, without generating “QUICK SETUP”, “OF”, step names or English accessibility copy. Current/total drive segments only. JSON Schema enforces scalar bounds; both implementations must additionally enforce current <= total. Progress introduces no navigation or authorization.

## Validation and integration

The default golden describes production login; alternate is a demonstration fixture with changed intro colors/alignment/padding, root inset/spacing, a solid blue primary button and fully supplied progress text. It is not an onboarding API or a production alternate-screen endpoint. Omitted-presentation validates native defaults. Negative fixtures cover raw/unknown tokens, unknown fields, wrong component fields, unsafe layout bounds, invalid gradients and progress constraints. Existing v1 goldens must remain identical.

Generate positive snapshots deliberately with `./mvnw -Dtest=ComponentPresentationTests#typedPresentationMatchesSharedGoldens -Dscout.updateGoldens=true test`; review the diff, then run ordinary `./mvnw verify`. JSON fixtures are test-only. Do not switch the manual-testing BFF or advertise v2 natively until paired fixture/schema checks and live rendering pass. The native owner provides the combined manual testing handoff after verifying launch and services.
