---
name: Gamma Platform Core Dependencies
layer: local
dirs:
  - gravitee-gamma/gravitee-gamma-module-platform
description: The packages the Platform module's core may use beyond Gamma Clean Architecture §5, as CoreRulesTest enforces them
---

# Gamma Platform Core Dependencies

In this module, the `core` package may also depend on `io.gravitee.apim.core..`, as `gravitee-gamma-rest-api` does (lead-approved, AIAM-1574): custom plugins share their model with the Management API, which serves them, and write the organization audit log through `AuditDomainService`. Do not mirror an APIM core model in Gamma only to keep it out of `core`.

`io.gravitee.apim.plugin.gamma.api.identity..` is allowed for the existing AM connection domain only; new code does not add to it.

`architecture/CoreRulesTest` enforces the full list: extend it and this rule together.
