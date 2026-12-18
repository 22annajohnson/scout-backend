# Contributor and AI guidance

- Use `.github/pull_request_template.md` for every PR. Keep explanations blunt
  and short; include concrete validation and material risks.
- Before reviewing a PR, read and follow [.github/AI_REVIEW.md](.github/AI_REVIEW.md)
  for review scope, comment formats, and exact label transitions.
- Mention only the Jira ticket implemented by the PR in its title and body.
  Describe dependencies and follow-ups without other Jira keys or links.
- Do not review your own PR. Leave formal approval and merging to a human.

## Contract tests

Each new committed fixture must protect a distinct documented behavior or exact serialization requirement. Put business-state combinations primarily in Java composer tests; use baseline-validated mutations for repetitive invalid cases. Keep a small independent shared compatibility suite and document consumers before any separately reviewed version retirement. Follow [contracts/TESTING.md](contracts/TESTING.md); there is no arbitrary fixture-count target.

## Stacked pull requests

- Start independent work from fresh `origin/develop` and target `develop`.
- When work needs an unmerged PR in this repo, branch from its latest head and target that branch. Keep each layer focused and buildable.
- Open dependent layers as **drafts**. Start each description with **⛔ Waiting for #N** and list the actual base, parent link and merge order. Only the first unblocked layer targeting `develop` may be ready for merge.
- After each merge, the author must fetch and check GitHub's actual base and head for the next layer. Retarget to `develop` if necessary. If commits reappear after a squash or rebase, back up affected branches and replay only the outstanding changes. Preserve PR threads and check downstream bases.
- Verify commits, changed files, tests and CI against the new base. Update the description and request fresh review before recommending a merge. If the parent closes unmerged or the base is unclear, keep the child draft and flag it.
- Cross-repo dependencies use separate PRs against each repo's `develop`. Link them and state merge and deployment order. Keep blocked work draft.

## Rendering and component reuse

- The BFF chooses content, copy, component order, permitted actions and supported presentation. Keep business decisions on the server. Use existing typed contracts and validate at the boundary.
- On iOS, factories route typed components to native views and forward actions. Put layout in dedicated views. Compose reusable atoms, molecules and organisms from the design system. Reuse a shared card header even when the card bodies differ.
- View models own presentation state and user events. Repositories handle data access. Keep networking and session ownership out of rendering. Keep native gestures, accessibility and platform behavior local.
- Start with messaging as affected components change. Preserve current behavior and test the touched flow. No wholesale rewrite, mandatory extra factory layers or new schemas for local view extraction.
