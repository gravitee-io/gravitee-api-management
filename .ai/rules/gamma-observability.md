---
name: Gamma Observability
layer: local
dirs: [gravitee-gamma/gravitee-gamma-rest-api]
description: Constraints on the Gamma observability endpoints (analytics, filters, logs, dashboards) - shared engine, backports, filter catalog, time and currency contracts
---

# Gamma Observability

These rules describe the target; existing code may not comply yet (see **Leave it cleaner than you found it**).

## Shared engine

Gamma does not compute analytics or read logs itself: its observability adapters call the APIM analytics engine use cases (`io.gravitee.apim.core.analytics_engine`) and the v4 log CRUD services, which also serve the Management API v2 (Classic Console) and the Portal API.

- A change to `analytics-definition.yaml`, the repository-api analytics engine query types, the Elasticsearch analytics engine adapters, or the log CRUD services changes the Console and the Portal too: run the tests of both sides, the engine modules you touched and this module.
- An engine facet or filter and the Gamma gate that exposes it ship in the same PR, so nothing opens in Gamma ungated.
- This module does not exist on every maintenance branch the engine exists on: check it exists on the target branch before planning a backport.

## Filters

- A filter reads visible data: every new filter reads a field a user also sees as a facet, a metric or a log column, or it is a scope axis declared as such (`API_TYPE`, `ENTRYPOINT`). Reason by the Elasticsearch field it reads, not by its name: a filter and a metric or facet that read the same field are linked, whatever their names.
- One label, one source: a filter's label in `StaticFilters` equals its label in `analytics-definition.yaml`.

## E2E report

A PR that adds or changes a filter, a facet, a metric, or the field one reads (in `StaticFilters`, `analytics-definition.yaml`, the Elasticsearch adapters that read it (`v4/analytics/engine`, `v4/log`, `v4/shared`), or the reporter's document templates or index mapping) attaches an E2E report to the PR, produced as `.ai/guides/gamma-observability-e2e.md` (a repository-root path) describes: one row per endpoint × scenario, each with its full URI (or the guide's `<obs>` alias), the expected and the observed result, and a status. Every FAIL, BLOCKED or N/A row is explained; never drop or hide one. `gamma-observability-review.md` restates this scope for reviewers: change both together.

## Time

New endpoints take `timeRange` as `{from, to}` ISO-8601 `Instant`s (`format: date-time`); a bare number there is read as epoch **seconds**. Existing exceptions, not to be copied:

| Field                                    | Type                   |
| ---------------------------------------- | ---------------------- |
| filter values `from` / `to` query params | `Long` epoch ms        |
| dashboard time range `from` / `to`       | `Long` epoch ms        |
| log rows `timestampEpochMs`              | `Long` epoch ms        |
| time-series `interval`                   | `Long` ms (a duration) |

## Currency

The server alone decides a cost's currency code (`PlatformCurrency`, an interim constant until each stored cost carries its own, OBS-188). Never let a client pick or assume it, and never sum amounts of different currencies.
