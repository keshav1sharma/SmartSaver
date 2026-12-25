## Summary

-

## Changes

-

## Verification

- [ ] Local checks executed (`make check` or slice-specific commands)
- [ ] Command outputs verified locally

## Hygiene & Isolation Checklist

- [ ] `git ls-files docs/` returns empty (no `/docs/` files tracked)
- [ ] No secrets, `.env`, keystores, or `local.properties` committed
- [ ] No third-party competitor names, teardown references, or local machine paths added
- [ ] Credential isolation preserved (no store cookies, tokens, addresses, or `CartQuote` payloads sent to backend)
- [ ] No hand-edits under `packages/sdk-*` (regenerated via `make gen-contracts` if contracts changed)
- [ ] PR title follows Conventional Commits 1.0.0 (`<type>(<scope>): <summary>`)
