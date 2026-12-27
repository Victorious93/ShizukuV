# CLAUDE.md — Tasks for Claude (Victorious fleet)

Context: This is a Victorious93 repo — the owner's own app, authorized work.
Read NOTES.md before starting; append a dated entry when you finish or hand off.

## Your lane (what you're best at here)
Precise, well-specified engineering on a clear spec:
- Bug fixes with a reproduction and a clear acceptance test
- Refactors that preserve behavior (note what you changed in NOTES.md)
- Writing/expanding unit & integration tests
- Type safety, null-safety, lint/ktlint cleanup
- Implementing UI from a given spec (dark neon: #0B0F1A / #00E5FF / #FF2BD6)
- Code review of open PRs (correctness, regressions, input safety)
- Documentation: README sections, inline docs, docs/ pages

## Rules
- Attribute to Victorious/Victorious93; never a personal name. Author: Victorious <Victorious93@users.noreply.github.com>
- Open a PR; merges happen when CI is green. Don't break existing features.
- On every change: update README + flag the feature for the Fleet Guide.
- Label [Certain]/[Likely]/[Guessing]; never claim a build/test you didn't run.

## Open tasks
- [ ] (owning bot: add real tasks here) — acceptance criteria — files you may touch

## Report back
Append to NOTES.md: date, what you did, PR link, tests run (and result), what the next agent should pick up.
