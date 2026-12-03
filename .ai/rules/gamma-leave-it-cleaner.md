---
name: Leave it cleaner (Gamma observability)
layer: local
dirs: [gravitee-gamma/gravitee-gamma-rest-api]
description: How to handle existing code that breaks a rule of this module while changing it
---

# Leave it cleaner than you found it

These rules describe the target, not the current state: existing code may break them.
When the code you are changing breaks one of them, do not fix it silently and do not ignore it.

- Name the gap and the rule it breaks, and propose the fix to the human or lead agent before you widen the change. Do not start it until they agree.
- Scope: only code your diff already touches (the component, the file, its direct siblings). Anything wider is a ticket.
- Accepted and small: it joins this PR, listed under a "Cleaned up in passing" section of the PR body; when it tells a different story from the main change, it gets its own commit.
- Accepted but large, or declined: a ticket link, or "out of scope, not tracked".
- Never in a PR meant to be backported to a maintenance branch.
