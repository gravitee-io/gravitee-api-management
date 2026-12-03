# Gamma observability E2E report

Depth behind the **E2E report** section of `gravitee-gamma/gravitee-gamma-rest-api/AGENTS.md`: how to produce the report a PR attaches when it adds or changes a filter, a facet, a metric, or the field one reads. Unit and repository tests prove each layer; this report proves the chain, from a gateway call to the number or row a user sees in the Classic Console and in Gamma.

## Run the real chain

Never hand-write Elasticsearch documents for this report: the reporter must write them.

1. Build the gateway and Management API images from the PR's branch. `task docker-backend` builds them from the distribution (see the **APIM Two Maven Reactors** section of the root `AGENTS.md`); tag them with `DOCKER_REGISTRY` and `DOCKER_TAG`.
2. Start `docker/quick-setup/mongodb` on those images, as its `README.md` describes (it needs a JWT secret): `APIM_REGISTRY` and `APIM_VERSION` select them. Start only `mongodb`, `elasticsearch`, `gateway` and `management_api`, since `task docker-backend` builds no UI image, or run `task docker-ui` too. Add `gravitee_gamma_enabled=true` to `management_api`'s environment (see **Gamma disabled** below).
3. Create the APIs the scenarios need, then send traffic through the gateway so the reporter writes the documents.
4. Query the Classic and Gamma endpoints below and record what they return.

Pitfalls:

- **Gamma disabled.** `gamma.enabled` is `false` by default and the quick-setup compose does not set it: without `gravitee_gamma_enabled=true` (or `GRAVITEE_GAMMA_ENABLED=true`) on the Management API, every Gamma endpoint answers 404 while Classic works.
- **License.** LLM, MCP and A2A proxy APIs run on Enterprise plugins. The compose file reads the license from the `LICENSE_KEY` environment variable; without a valid one, the API is never deployed. The gateway then answers `404 No context-path matches the request URI.` and logs `No handler can be found for request`. That 404 is a setup failure, not a result.
- **MCP handshake.** An MCP call needs the protocol's session: send `initialize` first, then repeat the `Mcp-Session-Id` header it returns on every later request. A server that uses sessions rejects a call without it, so the scenario measures the rejection, not the feature.
- **Time range.** Send `timeRange.from` / `timeRange.to` as ISO-8601 instants. A bare number is read as epoch seconds: the query targets 1970, returns an empty result, and raises no error.
- **Indexing delay.** The reporter writes in bulk (`reporters.elasticsearch.bulk.flush_interval`). Wait until the documents are searchable before querying, or an empty result is a false FAIL.

Endpoints:

| Side                        | Endpoints                                                                                                                                                                     |
| --------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Classic (Management API v2) | `…/environments/{envId}/analytics/measures`, `/facets`, `/time-series`                                                                                                        |
| Gamma                       | `…/environments/{envId}/observability/analytics/measures`, `/facets`, `/time-series`; `…/observability/logs/search`; filter values and labels under `…/observability/filters` |

## Minimum scenarios

Cross each changed filter, facet or metric with:

1. the filter alone;
2. the filter with each facet and each metric it applies to;
3. the filter combined with another filter, once with `EQ` and once with `IN`;
4. Classic vs Gamma parity: send the same query on both sides. When no `ENTRYPOINT` condition is sent, the shared engine gives both the same default entrypoint scope, so parity needs no extra filter. Never add an explicit `ENTRYPOINT IN` on one side only: it turns that default off and creates the gap you are measuring. Explain any difference that remains. A filter that exists only in Gamma (logs-only, AuthZ) has no Classic side: mark the row not applicable and say why;
5. an API type the filter does not apply to: it is refused or ignored as the catalog declares, never silently wrong;
6. edge values: field absent from the document, empty value, special characters (a quote, a backslash, unicode);
7. `timeRange` bounds: the gateway stamps the documents, so send traffic in two bursts a known interval apart and set the bounds between them, so that one burst falls inside and the other outside;
8. label resolution: the value list and the resolved labels match what the documents hold.

Skip a scenario only when it cannot apply, and say why in its row.

## Report template

Put the report in the PR body under `## E2E report`, or in a PR comment when it is long. Never commit it to the repository.

```markdown
## E2E report

- Commit tested: <sha>
- Date: <YYYY-MM-DD>
- Images: gateway <tag>, Management API <tag>; Elasticsearch <version>, MongoDB <version>
- Stack: docker/quick-setup/mongodb, license: <yes/no>

| Scenario                | Request                                                   | Expected   | Observed | Status                             |
| ----------------------- | --------------------------------------------------------- | ---------- | -------- | ---------------------------------- |
| Filter alone            | `POST …/observability/analytics/measures` with `<filter>` | …          | …        | PASS                               |
| Classic vs Gamma parity | same body on both sides                                   | same count | …        | FAIL: <explanation or ticket link> |
```

Status is `PASS`, `FAIL` or `BLOCKED`. Every `FAIL` or `BLOCKED` row carries its explanation or a ticket link.
