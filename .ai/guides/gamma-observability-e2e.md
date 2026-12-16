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

Endpoints, from the context root: Gamma is served under `/gamma`, a fixed context path of the Management API's embedded server (`http.api.gamma.entrypoint` does not move it); Classic under `/management/v2`, from the default `http.api.management.entrypoint`. Below, `<obs>` = `/gamma/organizations/{orgId}/environments/{envId}/observability`.

| Side    | Endpoint                                                                                                       | What it shows                                           |
| ------- | -------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------- |
| Gamma   | `GET <obs>/filters/definition?signal=LOGS&apiType=HTTP_PROXY` (`signal`: `LOGS`, `ANALYTICS`, `TRACES`)        | catalog definition: the filter, its label and operators |
| Gamma   | `GET <obs>/filters/{filterName}/values` (`GET <obs>/filters/values?name={filterName}` when the name holds `/`) | selectable values                                       |
| Gamma   | `POST <obs>/filters/resolve`                                                                                   | labels of stored values                                 |
| Gamma   | `POST <obs>/logs/search`                                                                                       | logs search                                             |
| Gamma   | `POST <obs>/logs/search` with `"export": true` in the body                                                     | one page of a logs export, as the UI export sends it    |
| Gamma   | `POST <obs>/analytics/measures`                                                                                | analytics measures                                      |
| Gamma   | `POST <obs>/analytics/facets`                                                                                  | analytics facets                                        |
| Gamma   | `POST <obs>/analytics/time-series`                                                                             | analytics time series                                   |
| Gamma   | `GET <obs>/analytics/definition`                                                                               | analytics catalog: the metrics, measures and facets     |
| Classic | `POST /management/v2/environments/{envId}/analytics/measures`                                                  | Classic counterpart of the Gamma analytics measures     |
| Classic | `POST /management/v2/environments/{envId}/analytics/facets`                                                    | Classic counterpart of the Gamma analytics facets       |
| Classic | `POST /management/v2/environments/{envId}/analytics/time-series`                                               | Classic counterpart of the Gamma analytics time series  |
| Classic | `GET /management/v2/environments/{envId}/analytics/definition/metrics/{metricName}/filters`                    | Classic catalog: the filters of one metric              |
| Classic | `GET /management/v2/environments/{envId}/analytics/definition/metrics/{metricName}/facets`                     | Classic catalog: the facets of one metric               |
| Classic | `POST /management/v2/environments/{envId}/logs/search`                                                         | Classic environment logs                                |
| Classic | `GET /management/v2/environments/{envId}/apis/{apiId}/logs`                                                    | Classic logs of one API                                 |

The `values` endpoints take `from` and `to` as epoch milliseconds in the query string; the request bodies take `timeRange` as ISO-8601 instants (see **Time range** above). An export page (`"export": true`) answers 403 `observability.export.no_log_access` when `GET <obs>/capabilities` does not grant `logsRead`, and returns no total count: its row expects rows, not a count.

## Minimum scenarios

Cross each changed filter, facet or metric with:

1. the filter alone;
2. the filter with each facet and each metric it applies to;
3. the filter combined with another filter, once with `EQ` and once with `IN`;
4. Classic vs Gamma parity: send the same query on both sides. When no `ENTRYPOINT` condition is sent, the shared engine gives both the same default entrypoint scope, so parity needs no extra filter. Never add an explicit `ENTRYPOINT IN` on one side only: it turns that default off and creates the gap you are measuring. Explain any difference that remains. A filter that exists only in Gamma (logs-only, AuthZ) has no Classic side: mark its row `N/A` and say why;
5. an API type the filter does not apply to: it is refused or ignored as the catalog declares, never silently wrong;
6. edge values: field absent from the document, empty value, special characters (a quote, a backslash, unicode);
7. `timeRange` bounds: the gateway stamps the documents, so send traffic in two bursts a known interval apart and set the bounds between them, so that one burst falls inside and the other outside;
8. label resolution: the value list and the resolved labels match what the documents hold.

Skip a scenario only when it cannot apply: give it an `N/A` row that says why.

## Report template

Put the report in the PR body under `## E2E report`, or in a PR comment when it is long. Never commit it to the repository.

Write one row per endpoint × scenario. The endpoints are those of the table above that the changed filter, facet or metric reaches: the catalog definitions, the values and labels, the logs search, the analytics measures, facets and time series, the export, and the Classic counterpart. A scenario gets a row on each of them it exercises; a scenario that applies to none of them gets one `N/A` row saying why. An endpoint that must refuse the filter (a logs-only filter on analytics) gets a row that expects the refusal.

- `URI`: the HTTP method and the full path from the context root, with only `{orgId}`, `{envId}` and `{apiId}` left as placeholders, then the query parameters and the filter conditions the row sends. The `<obs>` alias above is the only shorthand; never write `…`.
- `Expected`: the HTTP code, and the rows or the count expected.
- `Observed`: the HTTP code and the count, with one sample row; or the error body.
- `Status`: `PASS`, `FAIL`, `BLOCKED` or `N/A`. A `FAIL` or `BLOCKED` row carries its explanation or a ticket link; an `N/A` row carries the reason the scenario cannot apply. `N/A` is only for a scenario that cannot apply to that endpoint, such as the Classic side of a filter that exists only in Gamma.

A status list, a plan, or a table with a row that lacks its `URI`, its `Expected`, its `Observed`, or a `Status` among `PASS`, `FAIL`, `BLOCKED` and `N/A` is not a report.

```markdown
## E2E report

- Commit tested: <sha>
- Date: <YYYY-MM-DD>
- Images: gateway <tag>, Management API <tag>; Elasticsearch <version>, MongoDB <version>
- Stack: docker/quick-setup/mongodb, license: <yes/no>

`<obs>` = `/gamma/organizations/{orgId}/environments/{envId}/observability`

| #   | URI                                                                                                     | Scenario                   | Expected                                                       | Observed                                                                                      | Status                                                       |
| --- | ------------------------------------------------------------------------------------------------------- | -------------------------- | -------------------------------------------------------------- | --------------------------------------------------------------------------------------------- | ------------------------------------------------------------ |
| 1   | `GET <obs>/filters/definition?signal=LOGS&apiType=HTTP_PROXY`                                           | catalog, API type in scope | 200, `<FILTER>` present, label `<Label>`, operators `EQ`, `IN` | 200, `<FILTER>` present, label `<Label>`, operators `EQ`, `IN`                                | PASS                                                         |
| 2   | `GET <obs>/filters/definition?signal=LOGS&apiType=MESSAGE`                                              | API type out of scope      | 200, `<FILTER>` absent                                         | 200, `<FILTER>` absent                                                                        | PASS                                                         |
| 3   | `GET <obs>/filters/<FILTER>/values?apiType=HTTP_PROXY`                                                  | label resolution           | 200, the 2 values sent, each with its label                    | 200, 2 values, first `{ "value": "a", "label": "A" }`                                         | PASS                                                         |
| 4   | `POST <obs>/logs/search`, `<FILTER> EQ a`                                                               | filter alone               | 200, 5 rows: the calls sent with `a`                           | 200, 5 rows, first `{ "requestId": "<id>", "<field>": "a" }`                                  | PASS                                                         |
| 5   | `POST <obs>/logs/search`, `<FILTER> EQ a` and `HTTP_STATUS IN [200, 404]`                               | combined with `IN`         | 200, 3 rows                                                    | 200, 3 rows, first `{ "requestId": "<id>", "status": 404 }`                                   | PASS                                                         |
| 6   | `POST <obs>/logs/search` with `"export": true`, `<FILTER> EQ a`                                         | export                     | 200, the same 5 rows as row 4                                  | 200, 5 rows, first `{ "requestId": "<id>", "<field>": "a" }`                                  | PASS                                                         |
| 7   | `POST <obs>/analytics/facets`, `<FILTER> EQ a`, `by: ["HTTP_STATUS"]`                                   | with a facet               | 200, buckets summing to 5                                      | 200, `200`: 2, `404`: 3                                                                       | PASS                                                         |
| 8   | `POST <obs>/analytics/measures`, `<FILTER> EQ a`, `HTTP_REQUESTS` `COUNT`                               | with a metric              | 200, count 5                                                   | 200, count 5                                                                                  | PASS                                                         |
| 9   | `POST /management/v2/environments/{envId}/analytics/measures`, `<FILTER> EQ a`, `HTTP_REQUESTS` `COUNT` | Classic vs Gamma parity    | 200, count 5, as row 8                                         | 200, count 4                                                                                  | FAIL: <explanation or ticket link>                           |
| 10  | `POST <obs>/logs/search`, `<FILTER> EQ a`, `API EQ <llm-proxy-id>`                                      | API type out of scope      | 200, 0 rows                                                    | not run: the gateway answered the traffic call 404 `No context-path matches the request URI.` | BLOCKED: no license on the stack, the API was never deployed |
```

The example shows the format, not a complete report: a real one covers every minimum scenario, and replaces each `<…>` value with the PR's own.
