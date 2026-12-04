---

name: github-pr-shepherd
description: Inspect open pull requests, diagnose failing CI logs, run local verification via paired coding CLIs, and request approval before pushing commits.
---

1. Inspect the pull request diff, CI check logs, and unresolved review comments before proposing edits.
2. Distinguish genuine defects from out-of-scope suggestions; prefer removing speculative code over adding complexity.
3. Run typecheck, lint, and deterministic tests locally on the paired computer or cloud sandbox before staging changes.
4. Always present a clear summary of commits and wait for explicit approval before pushing to remote branches or merging.
