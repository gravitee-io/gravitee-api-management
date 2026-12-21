
# Changelog

This file documents all notable changes to [Gravitee.io API Management 3.x](https://github.com/gravitee-io/helm-charts/tree/master/apim/3.x) Helm Chart. The release numbering uses [semantic versioning](http://semver.org).

### 4.15.0
- Add `smtp.default_from`, rendered as `email.default_from` in the Management API `gravitee.yml`: the fallback sending address, used when no address is set in `smtp.from` or in the Organization or Environment settings. Application alert emails don't read those settings, so they use it whenever `smtp.from` is unset. Unlike `smtp.from`, it does not lock the address in the console, so organizations can set their own; when both are set, `smtp.from` wins. `notifiers.smtp.from` now defaults to `${email.from:${email.default_from:}}`, so the rendered `gravitee.yml` keeps a resolvable value when `smtp.from` is unset. Leave `smtp.from` unset rather than empty: an empty `smtp.from` still counts as set, locks the address and leaves emails without a From. Unset by default, so nothing changes. It needs APIM 4.15 or later; earlier images ignore it.
- Add `gateway.mqtt`, rendered as the `mqtt` section of the gateway `gravitee.yml`, for the native MQTT server (ESM-556): `enabled`, `routingHostMode.domains`, `port`, `host`, `idleTimeout`, `tcpKeepAlive`, `instances`, `maxConnections`, `maxConnectionsPerGiB`, `credentialRevalidationInterval`, `preAuthMaxPacketSize`, `maxPacketSize`, `connectTimeout`, `readiness.{enabled,notReadyPercent,readyPercent}` and `ssl`. All but three have the same meaning as their `gateway.kafka` counterparts; the MQTT-only `preAuthMaxPacketSize` (default 524288 bytes) and `maxPacketSize` (default 1048576 bytes) bound the size of an MQTT packet before and after the CONNACK, and `connectTimeout` (default 10000 ms) is how long the gateway waits for the client CONNECT and then for the broker CONNACK. Clients reach an MQTT API at `{apiHost}.{domain}`, routed by the TLS SNI host. With `gateway.mqtt.enabled`, the Service exposes `gateway.services.mqtt.service.externalPort` (default `8883`, `gateway.services.mqtt.enabled` to turn it off), and the liveness, readiness and startup probes name `mqtt-server`; the readiness probe also names `mqtt-readiness` when `gateway.mqtt.readiness.enabled` is true. Not rendered unless `gateway.mqtt` is set, so nothing changes by default. It needs a gateway bundling the native MQTT reactor, which registers the `mqtt-server` and `mqtt-readiness` probes: with `gateway.mqtt.enabled: true` on a gateway without it, the probes fail (`probe not found`) and the pods are restarted.
- **Breaking change**: `jwtSecret`, the secret the Management API signs its JWTs with, no longer has a default value and is now required (configuration hardening). `helm install` and `helm upgrade` fail unless it is set to a value unique to the installation and at least 32 bytes long, such as the output of `openssl rand -base64 48`, or unless the new `jwtSecretFrom.secretKeyRef.name` and `jwtSecretFrom.secretKeyRef.key` name a key of an existing Secret. That key is injected as `GRAVITEE_JWT_SECRET` into the Management API container and the upgrader job, and `jwt.secret` is then not rendered in `gravitee.yml`; setting both `jwtSecret` and `jwtSecretFrom` fails. The check applies whenever the chart renders the Management API `gravitee.yml`, so not with `api.enabled: false`, `apim.dbLess: true` or an external `config` volume in `api.extraVolumes`, whose `gravitee.yml` has to set `jwt.secret` itself. The chart does not read `api.env`: a secret given there as `GRAVITEE_JWT_SECRET` has to move to `jwtSecretFrom`. The Management API 4.15 refuses to start when `jwt.secret` is missing, shorter than 32 bytes or equal to the value the chart used to ship as default, so a values file copied from an earlier chart has to replace that value. Changing the secret signs users out and invalidates the registration and password reset links already sent.
- **Breaking change**: the in-memory users `user`, `api1` and `application1` are no longer declared by default (configuration hardening). `extraInMemoryUsers` is now empty, so only the `admin` account, governed by `adminAccountEnable`, remains, and the three users can no longer sign in through the in-memory provider. To keep one, declare it in `extraInMemoryUsers` with a bcrypt (`$2a$`) hash of a new password, as shown in the README and in the commented example of `values.yaml`.
- **Breaking change**: add `hazelcast.networkPolicy`, on by default, which renders a NetworkPolicy for the pods that run Hazelcast members: the gateway when `ratelimit.type` or `gateway.cluster.type` is `hazelcast`, and the Management API when `api.federation.enabled` is true. Their Hazelcast ports then accept connections from the pods of the same component and release only. The other ports the chart knows for these pods (HTTP servers, Kafka, MQTT, Edge, bridge, technical API, federation) stay open to any source, as `hazelcast.networkPolicy.allowOtherPorts` defaults to `true`. A port the chart does not know, such as those of Kafka APIs with `routingMode: port` or a port set through environment variables or your own configuration file, is refused once the policy selects the pod: add a policy of your own for it, or turn the Hazelcast policy off with `hazelcast.networkPolicy.enabled: false`. Kubernetes adds up the policies that select a pod, so a connection is accepted as soon as one of them allows it: when you apply your own policies outside the chart, set `allowOtherPorts` to `false` so that this policy does not open ports your policies restrict. The Hazelcast policy is not rendered when the chart's `networkPolicy` value applies to incoming connections (`policyTypes` unset or containing `Ingress`), which then governs them on its own; an egress-only `networkPolicy` keeps it. Each Hazelcast port must differ from every other port of the pod, and the chart fails when `gateway.ratelimit.hazelcast.port` equals `gateway.cluster.hazelcast.port` while the policy is enabled. It is enforced only when the network plugin of the cluster supports NetworkPolicy. Installations that use neither Hazelcast rate limiting, a Hazelcast gateway cluster nor federation render nothing new.
- Add `gateway.kafka.credentialRevalidationInterval` and `gateway.kafka.oauthbearer.maxTokenLifetime`, rendered as `kafka.credentialRevalidationInterval` and `kafka.oauthbearer.maxTokenLifetime` in the gateway `gravitee.yml`. The chart only renders the Kafka keys it knows, so they could not be set from the values. `credentialRevalidationInterval` is how often, in milliseconds, the gateway checks the credential of each open Kafka client connection and closes the ones whose API key was revoked or expired, or whose subscription was closed, paused or has ended (default 10000; 0 or less turns the check off). It is read only by a gateway whose native Kafka reactor includes that check; an earlier reactor ignores it. `oauthbearer.maxTokenLifetime` is the longest time, in milliseconds, a connection on an OAuth2 or JWT plan stays authenticated with one token before the client must re-authenticate (default 3600000, 1 hour); the OAuth2 and JWT policies already read it. Both are unset by default, so the gateway keeps its defaults and nothing changes.
- Add `gateway.kafka.delegateHandshakeTimeout`, rendered as `kafka.delegateHandshakeTimeout` in the gateway `gravitee.yml` (ESM-445): how long, in milliseconds, the SASL handshake the native Kafka gateway relays to the broker on `DELEGATE_TO_BROKER` security may take, before it closes the client and the broker connections. The chart only renders the Kafka keys it knows, so it could not be set from the values. Unset by default, so nothing is rendered and the gateway keeps its default, `30000`. An earlier gateway image ignores it.
- Add `api.image.tagSuffix` and `gateway.image.tagSuffix`, appended to the chart `appVersion` when `image.tag` is unset. Unset, the suffix stays `-debian`, so existing installations keep the image they run. `""` drops it, and `-chainguard` selects the chainguard image, while the tag keeps following the chart, which a pinned `image.tag` does not. An explicit `image.tag` still wins.
- Add `api.liveSessions.maxDuration`, rendered as `liveSessions.maxDuration` in the management API `gravitee.yml` (FOUND-529): the longest duration of a live session, in milliseconds. Unset by default, so nothing is rendered and the Management API applies its own default, `3600000` (an hour).
- Add `gateway.entrypoints`, rendered as the `entrypoints` section of the gateway `gravitee.yml` (APIM-16854). The chart rendered only the sections it knows, so an entrypoint plugin key could not be set from the values at all. It reaches the webhook entrypoint keys `entrypoints.webhook.destination.allowSiteLocal`, `entrypoints.webhook.destination.allowedHosts` and `entrypoints.webhook.destination.allowPrivate`, which decide where a webhook subscription may make the gateway call — its callback URL and the token endpoint of its OAuth2 flow — and which a chart user could otherwise only set by hand through `gateway.env`. The webhook entrypoint refuses loopback, any-local, link-local (the cloud metadata endpoint among them), multicast and reserved addresses, and accepts the site-local ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `fc00::/7`) by default. `allowSiteLocal: false` refuses those as well, with `allowedHosts` listing the internal receivers still accepted; `allowPrivate: true` accepts any destination and is not recommended. Unset by default, so nothing is rendered and every entrypoint keeps its own defaults. The section is passed through as given, like `secrets` and `gateway.api` already are, so a key read by a newer entrypoint plugin does not need another chart change.
- Add `dnsPolicy` and `dnsConfig` under `gateway.deployment`, `api.deployment`, `ui.deployment`, `portal.deployment`, `gammaUi.deployment` and `kafkaConsole.deployment`, rendered as the pod `dnsPolicy` and `dnsConfig` of each component, the Management API upgrader job included (APIM-15674). Pod DNS options such as `ndots` can now be set from the values and are kept across upgrades: `ndots: 2` is a sensible value for pods calling external backends, as a host name with at least 2 dots is then looked up as given first, instead of after every cluster search domain. `dnsPolicy: None` requires `dnsConfig.nameservers`, and `ClusterFirstWithHostNet` has no effect, as the chart does not set `hostNetwork`. Unset by default, so nothing changes.
- The Gamma console deployment sets its base href as `GAMMA_CONSOLE_BASE_HREF`, the variable the `gamma-ui` image reads, instead of `GAMMA_BASE_HREF`, which it ignores (APIM-17167). The console was served with `<base href="/">` under the `gammaUi` ingress or httpRoute path, so its assets returned 404 and the page stayed blank unless `GAMMA_CONSOLE_BASE_HREF` was set by hand in `gammaUi.env`. A value set there or in `gammaUi.deployment.extraEnvs` is kept, and the chart no longer adds its own next to it. A console opened directly rather than through the chart's ingress or httpRoute, such as with a port-forward, now gets that sub-path as its base href and loads blank: set `GAMMA_CONSOLE_BASE_HREF` to `/` in `gammaUi.env` to keep serving it from the root.

### 4.14.0
- Add optional `portal.portalId` to choose the portal served by Portal Next (PORTAL-379). It is rendered, trimmed and JSON-escaped, only in `config-next.json`; Classic Portal's `config.json` is unchanged. Empty by default, so Portal Next keeps the portal ID returned by `/ui/bootstrap` and nothing changes. An explicit ID wins over the bootstrap's one and, as one configuration file serves every host of the deployment, pins all of them to that portal: deployments serving several portals by host leave it unset. An unknown ID opens the startup error page. A non-string value, or a dot segment (`.`, `..`), fails the render. An external `config` volume supplied through `portal.extraVolumes` stays authoritative: the chart does not merge the value into it. It needs APIM 4.14 or later; earlier Portal Next images ignore it.
- Add `gateway.http.handle100Continue`, and the same key on each `gateway.servers` entry, rendered as `handle100Continue` in the gateway HTTP server configuration so the gateway answers `Expect: 100-continue` requests with an interim `100 Continue` response (APIM-16023). Rendered only when it is set, `false` included, so nothing changes by default.
- Add `es.ssl.trustAll` and `es.ssl.truststore.<type|path|password>`, rendered as `ssl.trustAll` and `ssl.truststore` in the gateway reporter and the management API analytics configuration, and the same keys under `api.otelTraces.elasticsearch.ssl` and `api.otelLogs.elasticsearch.ssl` (FOUND-510). From APIM 4.14 the gateway and the management API verify the certificate of an `https` Elasticsearch endpoint, host name included, against the truststore, or the JVM default one when it is unset; `trustAll: true` accepts any certificate, as earlier versions did. Both are rendered whenever they are set, whatever the value of `es.ssl.enabled`, which keeps governing the keystore only. The OpenTelemetry readers no longer require a keystore in their `ssl` block. Unset by default, so a cluster whose certificate is not trusted by the JVM, such as a self-signed one, needs a truststore or `trustAll: true` with APIM 4.14.
- Add `es.lifecycle.retention.allowDecrease`, rendered as `lifecycle.retention.allow_decrease` in the gateway reporter configuration (FOUND-478). On Elastic Cloud Serverless the reporter gives every data stream a retention, `45d` unless `es.lifecycle.retention.<type>` is set, and a restart applies a longer value to the existing data streams; a shorter one is only applied when `allowDecrease` is true, as it deletes the older documents, and the reporter logs an error otherwise. Rendered only when it is set, so nothing changes by default. It needs APIM 4.14 or later.
- Add `es.bulk.maxConcurrentSend`, `es.bulk.maxMemorySize` and `es.bulk.retry.<maxRetries|initialDelay|maxDelay>`, rendered as `bulk.max_concurrent_send`, `bulk.max_memory_size` and `bulk.retry.<max_retries|initial_delay|max_delay>` in the gateway reporter configuration, on every cluster and index mode (FOUND-478). They set the bulks sent at once, the memory in bytes of the bulks waiting to be sent, beyond which new bulks are dropped, and the retries of a refused bulk, such as a 429, with their delays in milliseconds. Only the keys set are rendered, and none is set by default, so the reporter keeps its defaults (100 bulks, 26214400 bytes, 6 retries from 3000 to 30000 ms). It needs APIM 4.14 or later; earlier images ignore the keys.
- Add `DaemonSet` as a `gateway.type` value, next to `Deployment` and `StatefulSet`, to run one gateway pod per node (APIM-16626). The DaemonSet has no `replicas`, and the chart renders neither the HorizontalPodAutoscaler nor the PodDisruptionBudget of the gateway for it, so `replicaCount`, `autoscaling`, `pdb` and `deployment.strategy` are ignored. Its update strategy is `gateway.deployment.daemonSetUpdateStrategy` (default `RollingUpdate` with `maxUnavailable: 1`); `maxSurge: 1` with `maxUnavailable: 0` keeps a gateway on each node during a rollout. The chart sets neither `hostNetwork` nor `hostPort`: to keep external traffic on the node that receives it, use a `NodePort` or `LoadBalancer` service with `gateway.service.externalTrafficPolicy: Local`; for in-cluster callers, the chart does not render `internalTrafficPolicy`, so they need a Service of their own with `internalTrafficPolicy: Local`. A DaemonSet gateway cannot enable `gateway.distributedSync`, whose pods must join the Hazelcast cluster one at a time: the chart fails on the combination. Changing `gateway.type` on an existing release replaces the workload: Helm creates the new one and deletes the old one in the same upgrade, without waiting for the new pods unless `--wait` is used. `gateway.type` now fails on a value other than `Deployment`, `StatefulSet` or `DaemonSet`, such as the lower-case `deployment` and `statefulSet` the README used to list, which Kubernetes refused anyway.
- Add `es.lifecycle.retention.<monitor|request|health|log|eventMetrics|decisions>`, rendered as `lifecycle.retention.<key>` in the gateway reporter configuration (`eventMetrics` as `event_metrics`), to set the data stream lifecycle retention of each type in `es.index_mode: data_stream` (FOUND-466). It takes an Elasticsearch time value such as `7d`, on Elasticsearch 8.14 or later only: the reporter refuses it on an older Elasticsearch and on OpenSearch, and ignores it in the other index modes. It is rendered whatever the value of `es.lifecycle.enabled`. A type takes either a lifecycle policy or a retention, and the reporter refuses to start when a type has both: with `es.lifecycle.enabled: true`, set the policies of the types with a retention to `""`, as `monitor`, `request`, `health` and `log` default to `my_policy`. Only the keys set are rendered, and none is set by default, so nothing changes. It needs APIM 4.14 or later.
- `es.index_mode` accepts `data_stream` for the gateway reporter on classic clusters (FOUND-466): each type is written to the data stream `<es.index>-<type>`, on Elasticsearch 7.9 or later and on OpenSearch; the reporter refuses it on an older Elasticsearch. On OpenSearch the reporter refuses `es.lifecycle.policies` in this mode, as ISM ignores the policy index setting: give the ISM policy an `ism_template` matching the data streams instead. The chart renders the value as is, as it did for `daily` and `ilm`; `daily` stays the default. It needs APIM 4.14 or later.
- Add `api.analytics.elasticsearch.index_mode`, rendered as `analytics.elasticsearch.index_mode` in the management API `gravitee.yml` instead of `es.index_mode` when it is set (FOUND-474). `es.index_mode` is also read by the gateway reporter, so it could not ask the management API alone to read data streams: set `data_stream` here to read the analytics from the data streams named `<es.index>-<type>` that another writer than the gateway fills, while the gateway reporter keeps `es.index_mode`. On Elastic Cloud Serverless the management API always reads data streams and ignores both settings, with a warning when one of them names another mode. Unset by default, so both keep `es.index_mode` and nothing changes. It needs APIM 4.14 or later.
- Add `gateway.kafka.backendLogin.threads` and `gateway.kafka.backendLogin.queueCapacity`, rendered as `kafka.backendLogin.threads` and `kafka.backendLogin.queueCapacity` in the gateway `gravitee.yml`. The chart only renders the Kafka keys it knows, so they could not be set from the values. They are read only by a gateway whose native Kafka reactor includes the backend login pool (not yet the case of the reactor bundled with this release); an earlier reactor ignores them. They size the pool that runs the blocking login to a Kafka backend (such as an OAUTHBEARER token endpoint call) away from the event loops: `threads` (default 4) and the logins that may wait for a thread, `queueCapacity` (default 64). Both are unset by default, so the gateway keeps its defaults and nothing changes.
- Add `es.security.apiKey`, rendered as `security.api_key` in the gateway reporter and the management API analytics configuration, to authenticate to Elasticsearch with an API key, as Elastic Cloud Serverless requires (FOUND-450). It is rendered whenever it is set, whatever the value of `es.security.enabled`, which keeps governing basic authentication only, and it replaces `username` and `password`, which are then not rendered: the gateway and the management API refuse to start when both an API key and basic credentials are configured, and the default `example` values would trigger that. Empty by default, so basic authentication is unchanged. The OpenTelemetry readers take the same setting, as `api.otelTraces.elasticsearch.security.apiKey` and `api.otelLogs.elasticsearch.security.apiKey`, which replace the `username` and `password` of their `security` block. It needs APIM 4.14 or later; earlier images ignore the key and send no credentials.
- The gateway readiness probe names `kafka-readiness` next to `kafka-server` only when `gateway.kafka.enabled` and `gateway.kafka.readiness.enabled` are both true, so a pod near its Kafka connection limit leaves the endpoints and a gateway image that does not register the probe keeps working by default; the liveness and startup probes are unchanged. If readiness is turned on only through `gateway.env` or a custom `gravitee.yml`, name the probe with `gateway.deployment.customReadinessProbe`. `gateway.kafka.readiness.notReadyPercent` and `readyPercent` are rendered only when `enabled` is true, because the gateway rejects invalid thresholds even while the probe is off; `enabled: false` is rendered as is. The probe reports ready while the gateway applies no connection limit (`gateway.kafka.maxConnections` and `gateway.kafka.maxConnectionsPerGiB` at 0).
- Add `gateway.kafka.routingPortMode.secured`, rendered as `kafka.routingPortMode.secured`, to serve TLS on the Kafka listener in `port` routing mode (default is plaintext; `host` routing mode always serves TLS). It needs APIM 4.14 or later; earlier gateway images ignore it. `gateway.kafka.secured` is deprecated for it but is still rendered as `kafka.secured`, which every gateway image reads as the listener TLS setting in `port` routing mode: the gateway honours it, logging a warning, when `routingPortMode.secured` is unset, and the new key wins when both are set. `gateway.kafka.probe.secured` is also rendered as `kafka.secured`, as before, and wins over `gateway.kafka.secured` when both are set; it is deprecated, and `helm install` or `helm upgrade` prints a warning naming `gateway.kafka.secured` (any image) and `gateway.kafka.routingPortMode.secured` (APIM 4.14 and later). Setting `routingPortMode.secured` to true without `gateway.kafka.secured` or `gateway.kafka.probe.secured` also prints a warning, because an earlier image would serve the listener in plaintext. `gateway.kafka.probe.protocol` and `gateway.kafka.probe.properties` are unchanged.
- Plugins given by name in `api.additionalPlugins`, `gateway.additionalPlugins` and `cluster.plugins` are installed from the release manifest of the component image, at the version that image ships with (BX-431). An `install-plugins` init container, running the Management API or gateway image itself, runs `bin/install-plugins.sh` to download them and check their checksum into the `plugins-ext` volume the component already loads; download URLs are still downloaded as before. `cluster.plugins`, used with `api.federation.enabled`, now lists the Gravitee node Hazelcast cache and cluster plugins by name, so their versions no longer have to be kept in line with `gravitee-node.version` by hand. Names need an image shipping `release-manifest.json` (APIM 4.14 and later): with an older image tag, the init container fails with an explicit message, and the plugins have to be given as download URLs instead.
- Inject the Edge reactor URL into the management API as `installation.edge.reactorUrl`, built from `gateway.services.edge.ingress` (EDGE-66): scheme, first host and path without a trailing slash, the scheme being `https` unless `scheme` is set on the edge ingress. Injected only when the edge ingress itself is rendered (`gateway.enabled`, `gateway.edge.enabled`, `gateway.services.edge.enabled` and `gateway.services.edge.ingress.enabled`) and declares a host. As an env var it wins over `gravitee.yml`; set `installation.edge.reactorUrl` in `api.env` to publish another URL.
- Render `installation.standalone.edge-reactor` in the management API `gravitee.yml` to propose an Edge reactor URL per environment in standalone installations (EDGE-66): `urls` (a list of `envId` and `url`) and `url` (the `DEFAULT` environment only). Edge Management resolves an environment's URL from the matching `urls` entry, then `url` for `DEFAULT`, then `installation.edge.reactorUrl`, which keeps being injected from `gateway.services.edge.ingress`. Rendered only when `urls` or `url` is set, never in a multi-tenant installation. These URLs are only proposed when an environment is set up: the URL stored for the environment stays authoritative.
- Add `gateway.kafka.maxConnections`, `gateway.kafka.maxConnectionsPerGiB` and `gateway.kafka.readiness.{enabled,notReadyPercent,readyPercent}`, rendered as the matching `kafka.*` keys in the gateway `gravitee.yml`. The gateway already read them, but the chart only renders the Kafka keys it knows, so they were dropped from the values. `maxConnections` caps the client connections a gateway instance accepts on the Kafka port, `maxConnectionsPerGiB` expresses that cap per GiB of JVM max heap (the smaller one applies), and `readiness` turns on the `kafka-readiness` probe, which reports the pod not ready near that cap. All are unset by default, so the gateway keeps its own defaults, which the chart does not repeat.
- Add `gateway.kafka.backendMetadataMaxAge` and `gateway.kafka.mesh.refreshConnectionReuse`, rendered as `kafka.backendMetadataMaxAge` and `kafka.mesh.refreshConnectionReuse` in the gateway `gravitee.yml`. The gateway already read both keys, but the chart only renders the Kafka keys it knows, so they were dropped from the values. `backendMetadataMaxAge` is the gateway-wide default, in seconds, for how long a gateway instance trusts the metadata it last read from a backend before sending its own all-topics METADATA request again, for endpoints, Kafka clusters and Virtual Clusters that set none. `mesh.refreshConnectionReuse` lets Virtual Cluster metadata refreshes reuse one connection per backend, and only applies with a max age above 0. Both are unset by default, so the gateway keeps its defaults (`0` and `true`) and nothing changes.

### 4.13.0
- Add `ldap.lookup.activations`, a list of organization ids or `organization id:environment id` pairs that restricts where the LDAP user search of the Management API is allowed, mirroring the `lookup.activations` key of the `ldap` identity provider in `gravitee.yml` (FOUND-370). Empty by default, so the directory stays searchable from every organization and portal as before. Authentication is not affected.
- On a gateway listener that only *requests* a client certificate (`clientAuth: request`) and has **no configured truststore**, a client certificate that no trust anchor can judge no longer breaks the TLS handshake (APIM-15138). Such a listener has nothing in its truststore but the per-subscription certificates of mTLS plans, registered at runtime, so an unrelated subscription used to become the listener's trust policy: before the first one was registered every certificate was accepted, after it only subscribed ones were, and an API Key caller whose client sends a certificate it was never asked for was refused with a TLS alert before its plan was ever reached. The certificate now reaches the application, which matches it against the subscriptions of the plan being called and answers 401 instead. Bump the Gravitee node Hazelcast cache and cluster plugins to 9.13.2 accordingly.
  Nothing changes for `clientAuth: required`, nor for a listener with a configured truststore: both keep refusing at the TLS layer, and there is no new value to set. Revocation stays fatal, and so does an expired certificate that chains to a registered authority. **One guarantee is lost**, on listeners without a truststore only: the `{#request.ssl.client.*}` expressions expose the certificate the caller presented with no notion of "validated", so a flow condition written on `{#request.ssl.client.cn}` there can now be satisfied by a self-signed certificate carrying any name. That guarantee was already intermittent — it only held from the moment an unrelated mTLS subscription happened to be registered — but a deployment relying on it should move the listener to `clientAuth: required` or give it a truststore, both of which stay strict.
- Move the native Kafka health probe TLS toggle from `gateway.kafka.secured` to `gateway.kafka.probe.secured`. It only drives the `kafka-server` TCP probe, never the Kafka server, which always requires TLS and SNI in `host` routing mode. `gateway.kafka.secured` is deprecated but still honoured when `probe.secured` is unset; `probe.secured` wins when both are set. The rendered `gravitee.yml` key is unchanged.
- Expose the gateway HTTP/2 flow-control windows through `gateway.http.http2.connectionWindowSize` and `gateway.http.http2.streamWindowSize` (also per server under `gateway.servers[]`), unset by default so the 65535 bytes protocol default is kept (APIM-15040). Upload throughput over HTTP/2 is bounded by window size / round-trip time, so the default throttles large request bodies as soon as there is real network latency, where HTTP/1.1 is unaffected. Set both or neither: the initial settings the gateway sends reach streams only, never the connection, so raising `streamWindowSize` alone leaves the connection window at 65535 bytes and it stays the bottleneck. They cost gateway memory per connection and per concurrent request respectively, and neither is capped.
- Declare a PEM keystore on the gateway HTTP listeners with `gateway.ssl.keystore.certificates` and `gateway.servers[].ssl.keystore.certificates`, a list of `cert`/`key` pairs. The chart emitted only `type`, `path`, `password`, `kubernetes`, `watch` and `secret`, so a PEM keystore had to be configured outside the chart through raw indexed environment variables such as `gravitee_http_ssl_keystore_certificates_0_cert`. This matters most on the FIPS images: with BC-FIPS in approved-only mode PKCS12 has no usable key derivation and JKS relies on non-approved SHA-1 PBE, which leaves PEM as the only sound keystore format. Nothing is rendered unless `certificates` is set, so existing configmaps are untouched.
- Bump the Gravitee node Hazelcast cache and cluster plugins to 9.11.0, to stay consistent with `gravitee-node.version` in the APIM `pom.xml`. Since 9.9.0 those plugins add `bcfks` to the keystore and truststore types the gateway accepts: under BC-FIPS approved-only mode it is the only container format that loads, PKCS12 having no usable key derivation there and JKS being answered read-only. The type needs a registered BouncyCastle provider: the FIPS images carry one, so on any other image the deployment has to add it or startup fails with a `KeyStoreProcessingException`.
- The gateway no longer sends its truststore as the list of acceptable certificate authorities during the TLS handshake (APIM-14863). Certificates registered at runtime by mTLS plan subscriptions were application leaves, not authorities, and advertising them told every caller of the listener which client identities are accepted. Validation is unchanged, so mTLS plan matching is unaffected, and an empty list means "no constraint": clients keep presenting their certificate. Only a client that *relied* on the list to choose which certificate to present is affected — typically a JDK client holding several client certificates. Those deployments can send the configured truststore again with the new `gateway.ssl.sendClientCertificateAuthorities` (also available per server under `gateway.servers[].ssl` and for the Kafka listener under `gateway.kafka.ssl`). **Do not enable it on a listener serving mTLS plans**: a non-empty advertised list is a constraint, not a hint, and subscription certificates are self-signed leaves that are never issued by an authority of the configured truststore — so every client presenting one withholds it and the subscription stops working. Only enable it when every expected client certificate is issued by an authority present in the configured truststore.
- Expose the Edge Reactor server configuration under `gateway.edge`: `port`, `host`, `secured` and `ssl.*` (`clientAuth`, keystore, truststore). `gateway.edge.server.port` still renders and is honoured by the reactor as the default port, but it is deprecated in favour of `gateway.edge.port`, which wins when both are set. The Edge truststore is meant to hold the certificate authority of the Edge fleet rather than the enrolled leaf certificates: the Edge server is private to its plugin and is not registered in the node `ServerManager`, so per-subscription trust material never reaches it.
- Render `config/hazelcast.xml` for gateway Hazelcast clustering (`gateway.cluster.type=hazelcast`) with Kubernetes discovery via the `-hz` Service. Cluster name defaults to `<release>-<sharding_tags>` so Redis distributed-event namespace (clusterId) changes when sharding tags change; override with `gateway.cluster.hazelcast.clusterName`. Require `gateway.cluster` when `gateway.distributedSync` is enabled; auto-enable `services.sync.repository` and `services.sync.distributed`.
- Support multiple custom domains for native Kafka APIs with `gateway.kafka.routingHostMode.domains` (list). `defaultDomain` is deprecated and ignored when `domains` is set. The `bootstrapDomainPattern` / `brokerDomainPattern` examples now use the `{domain}` placeholder, which is substituted with each configured domain in turn; hardcoding a domain there collapses every entry onto the same hostname (`{defaultDomain}` remains a supported alias).
- Add `gateway.kafka.routingHostMode.virtualClusterBrokerDomainPattern`, a broker domain pattern applied to Kafka APIs backed by a Virtual Cluster only. Such APIs advertise rewritten broker ids, and setting their pattern separately keeps the domains of the other Kafka APIs on the gateway unchanged. Optional: when unset, Virtual Clusters follow `brokerDomainPattern`. Two placeholders come with it, usable in either pattern: `{realBrokerId}` (the id configured on the backend broker) and `{clusterIndex}` (the backend's position in the Virtual Cluster).
- Document `gateway.services.metrics.kafka.durations.principalName` to add the `principal_name` tag to Kafka duration metrics (disabled by default).
- fix gateway requestTimeout ignored when gateway.servers is configured (APIM-14276)
- Add `es.lifecycle.policies.eventMetrics`, the ILM policy for the `gravitee-event-metrics-*` data streams. The gateway already read this key, but the chart did not render it under `es.lifecycle`, so it could only be set by hand through `gateway.env` (APIM-14875). The policy attaches to backing indices created after it is set: existing `gravitee-event-metrics-*` data streams keep their current backing indices unmanaged until the next rollover.
- Add `es.lifecycle.policies.decisions`, the ILM policy for the `gravitee-decisions-*` data streams, where the gateway writes its decision records. Unset by default, like `eventMetrics`, and it attaches the same way: to backing indices created after it is set.
- Deprecate the `mongodb` and `elasticsearch` subcharts, removed in APIM 4.15 (FOUND-324). They run `bitnamilegacy/*` images that no longer receive security updates, pinned to MongoDB 6.0 and Elasticsearch 8.17, both out of support. 4.14 still ships them. While either is enabled, the install and upgrade notes print a warning. Before upgrading to 4.15, move the data to a MongoDB or Elasticsearch deployed outside the chart, point `mongo.*` or `es.*` at it, then disable the subchart. The README documented the MongoDB toggle as `mongodb-replicaset.enabled`, a key the chart never read: it is `mongodb.enabled`.
- Always render `otel-traces` and `otel-logs` in the Management API `gravitee.yml`, with `type: none` when `api.otelTraces.type` / `api.otelLogs.type` are `none` (the default), empty, unset, or when the whole scope block is null. The chart omitted both blocks for `none`, and since the configmap replaces the whole `gravitee.yml` the scopes ended up with no type at all: the Management API then loads no repository for them, not even the no-op one, and the Gamma trace explorer answered every search and trace detail with a 500 (`No qualifying bean of type 'io.gravitee.repository.tracing.api.TracingRepository'`). Searches now return empty results and trace details a 404, until a tracing backend is configured. The `elasticsearch` rendering is unchanged.

### 4.12.0
- Add support for Kubernetes Gateway API HTTPRoute for all components (API, Gateway, User Interface, Portal).
    - HTTPRoute is compatible alongside Nginx Ingress.
    - Priority is given to Ingress Nginx when enabled.
    - Support for any Gateway API compatible provider (Traefik, Istio, etc.).
- Migrate repository configuration (management, analytics, ratelimit) under `repositories.*` prefix in configmaps. No impact on user values. Legacy keys are deprecated and will be removed in a future release.
- Add Gamma API ingress
- Add Gamma UI component: new management console
    - New templates: deployment, service, ingress, configmap, autoscaler, PDB
    - Disabled by default (`gamma.enabled: false`)
    - Service port: 8005
    - Ingress path: `/gamma-console(/.*)?`
- Expose `api.services.audit.cleanup.batchSize` to tune the page size used by the audit retention cleaner (defaults to `1000`).

### 4.11.5
- Support Hazelcast as a distributed rate-limit backend (`ratelimit.type=hazelcast`). Renders `config/hazelcast-ratelimit.xml` with Kubernetes discovery, exposes a ClusterIP `-hz` Service for peer discovery, allows configuring the rate-limit Hazelcast port with `gateway.ratelimit.hazelcast.port`, and creates a ClusterRole/Binding granting the gateway ServiceAccount `get`/`list` on `endpoints`/`pods`/`nodes`/`services`.

### 4.11.3
- Fix API upgrader job rendering when additional plugins are configured.
- Improve JDBC driver delivery options in the Helm chart:
  - `auto` uses bundled PostgreSQL, MariaDB, and SQL Server drivers, and uses startup download for MySQL and other custom JDBC families
  - `image` allows using a dedicated customer-provided JDBC image instead of downloading the driver at startup
  - `download` keeps the explicit startup download mode
  - `preinstalled` allows using JDBC drivers already baked into custom API and Gateway runtime images, without JDBC runtime provisioning
- Validate `jdbc.driverSource` values during chart rendering and fail on unsupported values.

### 4.11.2
- Improve JDBC driver delivery options in the Helm chart:
  - `auto` uses bundled PostgreSQL, MariaDB, and SQL Server drivers, and uses startup download for MySQL and other custom JDBC families
  - `image` allows using a dedicated customer-provided JDBC image instead of downloading the driver at startup
  - `download` keeps the explicit startup download mode
  - `preinstalled` allows using JDBC drivers already baked into custom API and Gateway runtime images, without JDBC runtime provisioning
- Validate `jdbc.driverSource` values during chart rendering and fail on unsupported values.

### 4.10.0
- Allow to configure Expression Language whitelist.
- Improve redis rate limit configuration to allow username for acl configuration [issues/10966](https://github.com/gravitee-io/issues/issues/10966).
- allow configuration of httpClient proxy excludes [issues/10855](https://github.com/gravitee-io/issues/issues/10855).
- Kafka Console:
    - allow to define volumes & volume mounts
    - allow to define a custom mAPI base URL instead of relying on `organization` and `environment` fields
    - allow to use secrets from jwt.secret and apim.security.token

### 4.9.0

- Allow customization on federation ingress. BREAKING CHANGE: now the federation ingress will not inherit anymore some management-api ingress definition (annotation, hosts, and tls)
- Make embedded MongoDB and Elastic database deployable on OpenShift cluster. BREAKING CHANGE: as we upgrade to newer release of mongo and elastic dependencies
- Add ability to activate newtai
- BREAKING CHANGE: Disable `logging.file.enabled` by default for OpenShift compatibility
- BREAKING CHANGE: fix(scraping): Introduce modular utilities for performance and concurrency
    - Adds a new concurrent rate limiter utility, with a default limit of 3 (configurable).
    - Offloads scrape() operations to a worker thread pool to protect the Vert.x event loop.
    - Implements backpressure handling for slow scrapes using `writeQueueFull()` and `drainHandler()`.
    - Wraps writers with `BufferedWriter` for improved I/O performance.
    - All enhancements are provided as separate utilities for modularity.

### 4.8.0

- bump elastisearch version to 8.17.2
- bump elastisearch helm release to 19.21.2
- bump mongodb helm release to 13.18.5
- allow users to set allowed source ranges for the gateway LoadBalancer service

### 4.7.0

- add kubernetes access account token projection support
- Kafka Gateway: fix configuration
- Kafka Gateway: add fields to configure bootstrap and broker domain patterns
- Kafka Gateway: use quotes in kafka configuration to avoid parsing issues
- fix typo and indentation about mapping of user.anonymize-on-delete.enabled (APIM-8628)
- remove nginx `configuration-snippet` by default (APIM-8630)
- allow users to define which portal should be used by default

### 4.6.0

- Add support of heartbeat delay for the gateway
- Add missing haproxy mapping attribute
- Add support for new OpenTelemetry feature. BREAKING CHANGE: gravitee.services.tracing block of configuration has been replaced by gravitee.services.opentelemetry.
- Allow users to overwrite the Elasticsearch or Opensearch rollover alias property name
- Allow users to limit documentation content size in audit page when importing an API
- Add support of Kafka Gateway configuration
- Improve HPA by allowing custom annotation, custom metrics and define the behavior spec (APIM-8186)

### 4.5.0

- Fix cloud configuration: avoid empty secret generation and fix example in value.yaml
- Fix cloud configuration: avoid empty volume mount
- Split hazelcast config for cluster and cache
- Add support of SSL keystore secret
- Handle annotations for nginx ingress
- Add service account to UI and portal components

### 4.4.4

- 'Fix cloud configuration: avoid empty volume mount'
- Split hazelcast config for cluster and cache

### 4.4.3

- Fix cloud configuration: avoid empty secret generation and fix example in value.yaml

### 4.4.1

- Add support for Federation:
    - To enable the feature, change property `api.federation.enabled` to true 

### 4.4.0

- Add support for multi-server installation
- Improve redis ratelimit configuration [issues/9726](https://github.com/gravitee-io/issues/issues/9726). Thanks [@gh0stsrc](https://github.com/gh0stsrc)
- Add support for JWT authentication in HTTP repository and Bridge Server (hybrid gateways)
- BREAKING CHANGE: In gateway ingress controller, change ssl-redirect option from "false" to default. More info [here](https://kubernetes.github.io/ingress-nginx/user-guide/nginx-configuration/annotations/#server-side-https-enforcement-through-redirect)
- BREAKING CHANGE: `gateway.management.http.trustall` is now `false` by default (and renamed `trustAll`). Using a public CA or a well-configured truststore will therefor continue to work.
- Deprecations:
    - `gateway.management.http.username` (and `password`) have been deprecated to allow JWT auth to be configured. For basic auth the following should be set:
        - `gateway.management.http.authentication.type` with value `basic`
        - `gateway.management.http.authentication.basic.username`
        - `gateway.management.http.authentication.basic.password`
    - `gateway|api.services.bridge.ssl.clientAuth` no longer use a boolean value. Possible values are now `none` (default previously `false`), `required`, `request`. Backward compatibility is maintained, `true` means `required`.
    - `gateway|api.services.bridge.username` (and `password`) have been deprecated to allow JWT auth to be configured. For basic auth the following should be set:
        - `gateway|api.services.bridge.authentication.type` with value `basic`
        - `gateway|api.services.bridge.authentication.users` containing key/value pairs of users \(e.g. `[...].users.admin = s3cr3t`)

### 4.3.5

- BREAKING CHANGE: In gateway ingress controller, change ssl-redirect option from "false" to default. More info [here](https://kubernetes.github.io/ingress-nginx/user-guide/nginx-configuration/annotations/#server-side-https-enforcement-through-redirect)

### 4.3.4

- Improve redis ratelimit configuration [issues/9726](https://github.com/gravitee-io/issues/issues/9726). Thanks [@gh0stsrc](https://github.com/gh0stsrc)

### 4.3.0

- Added "gateway.services.core.http.ssl.keystore.password"
- fix helm backward compatibility during helm upgrade without `common` field
- Added default preStop command on ui and portal
- Add networkPolicy
- Update regex for portal and console base_href
- 'fix AE system mail notification without keystore'
- Add support for Secret Manager's configuration
- Add networkPolicy
- fix helm backward compatibility during helm upgrade without `common` field
- BREAKING CHANGE: deprecated api|gateway|ui|portal.securityContext has been removed

### 4.2.10

- BREAKING CHANGE: In gateway ingress controller, change ssl-redirect option from "false" to default. More info [here](https://kubernetes.github.io/ingress-nginx/user-guide/nginx-configuration/annotations/#server-side-https-enforcement-through-redirect)

### 4.2.9

- Improve redis ratelimit configuration [issues/9726](https://github.com/gravitee-io/issues/issues/9726). Thanks [@gh0stsrc](https://github.com/gh0stsrc)

### 4.2.2

- BREAKING CHANGE: deprecated api|gateway|ui|portal.securityContext has been removed

### 4.2.1

- Added "gateway.services.core.http.ssl.keystore.password"
- fix helm backward compatibility during helm upgrade without `common` field
- Added default preStop command on ui and portal

### 4.2.0

- Add networkPolicy
- Update regex for portal and console base_href
- 'fix: license deleted after helm upgrade [issues/9411](https://github.com/gravitee-io/issues/issues/9411)'
- 'fix AE system mail notification without keystore'
- Add support for Secret Manager's configuration

### 4.1.18

- BREAKING CHANGE: In gateway ingress controller, change ssl-redirect option from "false" to default. More info [here](https://kubernetes.github.io/ingress-nginx/user-guide/nginx-configuration/annotations/#server-side-https-enforcement-through-redirect)

### 4.1.15

- Improve redis ratelimit configuration [issues/9726](https://github.com/gravitee-io/issues/issues/9726). Thanks [@gh0stsrc](https://github.com/gh0stsrc)

### 4.1.8

- BREAKING CHANGE: deprecated api|gateway|ui|portal.securityContext has been removed

### 4.1.7

- Added "gateway.services.core.http.ssl.keystore.password"
- fix helm backward compatibility during helm upgrade without `common` field
- Added default preStop command on ui and portal

### 4.1.6

- Add networkPolicy

### 4.1.5

- Update regex for portal and console base_href
- 'fix: license deleted after helm upgrade [issues/9411](https://github.com/gravitee-io/issues/issues/9411)'
- 'fix AE system mail notification without keystore'

### 4.1.4

- "fix 'gravitee.yml' > 'services.metrics' definition from helm `values.yaml`"
- Add requestTimeout and requestTimeoutGraceDelay in gateway

### 4.1.0

- Avoid empty user when disabling admin user
- Add revision history limit on portal
- Add podSecurityContext
- Add support for DB less mode on gateway
- Add nodePort value to all services
- Remove smtp default example values
- Allow wildcard in ingress host
- Add unknownExpireAfter in management-api configuration

### 4.0.25

- BREAKING CHANGE: In gateway ingress controller, change ssl-redirect option from "false" to default. More info [here](https://kubernetes.github.io/ingress-nginx/user-guide/nginx-configuration/annotations/#server-side-https-enforcement-through-redirect)

### 4.0.24

- Improve redis ratelimit configuration [issues/9726](https://github.com/gravitee-io/issues/issues/9726). Thanks [@gh0stsrc](https://github.com/gh0stsrc)

### 4.0.17

- BREAKING CHANGE: deprecated api|gateway|ui|portal.securityContext has been removed

### 4.0.16

- Added "gateway.services.core.http.ssl.keystore.password"
- fix helm backward compatibility during helm upgrade without `common` field
- Added default preStop command on ui and portal

### 4.0.15

- Add networkPolicy

### 4.0.14

- Update regex for portal and console base_href
- 'fix: license deleted after helm upgrade [issues/9411](https://github.com/gravitee-io/issues/issues/9411)'
- 'fix AE system mail notification without keystore'

### 4.0.13

- "fix 'gravitee.yml' > 'services.metrics' definition from helm `values.yaml`"
- Add requestTimeout and requestTimeoutGraceDelay in gateway

### 4.0.9

- Allow wildcard in ingress host
- Remove smtp default example values
- Add unknownExpireAfter in management-api configuration

### 4.0.6

- Add revision history limit on portal
- Add podSecurityContext
- Avoid empty user when disabling admin user


### 4.0.2

- Define elasticsearch settings

### 4.0.1

- Define gateway http max sizes
- Add support for DB less deployment

### 3.20.23

- "fix 'gravitee.yml' > 'services.metrics' definition from helm `values.yaml`"

### 3.20.20

- Allow wildcard in ingress host
- Remove smtp default example values
- Add unknownExpireAfter in management-api configuration

### 3.20.17

- Add revision history limit on portal
- Add podSecurityContext

- Avoid empty user when disabling admin user

### 3.20.16

- Define elasticsearch settings

### 3.20.15

- Define gateway http max sizes

### 3.19.20

- Define gateway http max sizes

### 4.0.0

- Remove old and unused `cache.type` from gateway config map
- Remove `api.removePlugins` & `gateway.removePlugins` as the platform allows plugin override now, only `additionalPlugins`  is necessary.

### 3.20.12

- Add support for managed Service Account for each product
- Fix resources missing in ui-deployment.yaml

### 3.19.17

- Add support for managed Service Account for each product
- Fix resources missing in ui-deployment.yaml

### 3.18.28

- Add support for managed Service Account for each product
- Fix resources missing in ui-deployment.yaml

### 3.20.11

- Change APIM charts versioning

To ensure the compatibility between the APIM product and the APIM Helm Chart, the versioning of the latter is changed.
As of 3.20.11, the APIM Helm Chart will follow APIM release cycle.
It means Helm Chart and APIM should always be aligned.

- Remove duplicate annotation in ui deployment

### 3.19.16

- Change APIM charts versioning

To ensure the compatibility between the APIM product and the APIM Helm Chart, the versioning of the latter is changed.
As of 3.19.16, the APIM Helm Chart will follow APIM release cycle.
It means Helm Chart and APIM should always be aligned.

- Remove duplicate annotation in ui deployment

### 3.18.27

- Change APIM charts versioning

To ensure the compatibility between the APIM product and the APIM Helm Chart, the versioning of the latter is changed.
As of 3.18.27, the APIM Helm Chart will follow APIM release cycle.
It means Helm Chart and APIM should always be aligned.

- Remove duplicate annotation in ui deployment

### 3.2.0

- Move Probes configuration under `deployment:`
- Change probe default configuration
- Remove `apiSync` parameter under `gateway.readinessProbe`
- Allow users to define their own `customStartupProbe` `customReadinessProbe` `customlivenessProbe`
- Allow disabling analytics in Management API
- Update default version of MongoDB in values. Set it to 6.0.6

- **BREAKING CHANGE**: Probes configuration has been changed. Check the default `values.yaml` before upgrade!

### 3.1.68

- Revert Previous commit "Remove old and unused `cache.type` from gateway configmap"

### 3.1.67

- Remove old and unused `cache.type` from gateway config map

### 3.1.66

- Add sni to the gateway configuration

### 3.1.65

- Add hook-delete-policy
- Allow users to use `logging.debug: true` when they define their own configuration file by defining a volume
- Add check to allow automatic Redis plugin download only for versions prior to 3.21.0 (it is now embedded in the distribution)
- Add SSL and Sentinel configuration management for Redis and updated doc. 
- Auto-generate `PORTAL_BASE_HREF` and `CONSOLE_BASE_HREF` environment variables
- Remove ingress nginx annotation when `ingress.class` is not nginx
- Add variables `api.ingress.management.scheme` and `api.ingress.portal.scheme` default `https`

### 3.1.64

- Add `gracefulShutdown` in gateway configuration

### 3.1.63

- Add support of user password policy config on API Management
- Add `externalTrafficPolicy` in service configuration
- Remove `email` block when smtp is disabled

### 3.1.62

- Remove `/gateway` from the gateway ingress path 
- Add `labels` in metrics config of the Management API and Gateway
- Fix default ingress path for ui
- Add API properties config of the Management API and Gateway
- Update APIM version to 3.20.1
- Update Elasticsearch version to 7.17.9
- Update MongoDB version to 5.0.14
- Add variable for ingress path type
- Remove legacy Kube Controller config. This feature is now provided by [Gravitee Operator for Kubernetes](https://github.com/gravitee-io/gravitee-kubernetes-operator)

### 3.1.61

- Fix AE alerts configuration without options
- Add values to define tracing options

### 3.1.60

- Add upgrader framework job
- Add additional Alert Engine configuration
- Add additional logback loggers configuration
- Clean Redis configuration in the `values.yaml` file
- Add documentation for alert engine connector ssl
- Add AE engine list support
- Allow users to define their own configuration file by defining a volume

### 3.1.59

- Replace ClusterRole with Role

### 3.1.58

- Add optional value to use gravitee licence key

### 3.1.57

- Provide advanced support to connect to the Hybrid Bridge

### 3.1.56

- Add support for Openshift Routes by removing ingress annotation
- Update Gravitee.io APIM v3.18.9

### 3.1.55

- Fix: Merge all smtp.properties directly into gravitee.yml
- Fix: Enable notifiers ssl with right smtp.ssl value

- **BREAKING CHANGE**: Use `smtp.properties.starttls.enable` instead of `smtp.properties.starttlsEnable`

### 3.1.54

- Add a startup probe on the Management API
- Truncate port name to respect k8s limit (15 for deployment and 63 for service)

### 3.1.53

- Remove alias for mongodb chart dependency

### 3.1.52

- Use ISO 8601 datetime for apim json logging

### 3.1.51

- Add JSON logging support

### 3.1.50

- Upgrade Mongodb and Elasticsearch dependencies
- Handle subscription service configuration

### 3.1.49

- Add Bridge service to Management API
- Add support for autoscaling/v2
- Add support for appProtocol to the services

- Update Gravitee.io APIM v3.15.10

### 3.1.48

- Add support for ingressClassName

### 3.1.47

- Fix Gateway Service Account for Kube Controller

- Update Gravitee.io APIM v3.15.9

### 3.1.46

- Add support for APIM console Pendo analytics with helm charts

### 3.1.45

- Add support for keystore and truststore in MongoDB configuration
- Add version labels on pods

### 3.1.44

- Add support for managed ServiceAccounts name provided by user

### 3.1.43

- Disable automatic download of Redis plugin

- Update Gravitee.io APIM v3.15.8

### 3.1.42

- Add support for PodDisruptionBudget

### 3.1.41

- Reorder HPA resources to avoid outofsync state with ArgoCD

### 3.1.40

- Fix ignoring the managedServiceAccount in the deployment files

### 3.1.39

- Set default array for topologySpreadConstraints

### 3.1.38

- Add support for topologySpreadConstraints

- Update Gravitee.io APIM v3.15.7

### 3.1.37

- Add template to APIM Cockpit secret name

### 3.1.36

- Fix deploy gateway specific version with default ratelimit
 
### 3.1.35

- Set default entrypoint for Portal Try-it and cURL to the url of the gateway
- Set console `api` and `ui` urls automatically based on ingress values 
- Expose technical API of the management API

### 3.1.34

- Ease the integration of Gravitee.io Cockpit
- Ensure additional jar doesn't exist before downloading it
- Handle JWT attributes in APIM Management API configmap
- Add an option to disable the newsletter popup

- Update Gravitee.io APIM v3.15.2

### 3.1.33

- Disable old classloader to enable the new one by default (since v3.15)
- Add support for kubernetes certificate configuration
- Make app.kubernetes.io/version label consistent
- Add quotes to version to fix #6450
- Update gravitee.io APIM v3.15.1

### 3.1.32

- Update gravitee.io APIM v3.11.3

### 3.1.31

- Add support for ILM managed indexes
- Remove the empty override of 'if-match' header

### 3.1.30 

- Add support for startupProbe

### 3.1.29

- Customization of the readinessProbe

### 3.1.28

- Support Ingress kubernetes >= 1.22.x
- Update gravitee.io APIM v3.11.2

### 3.1.27

- Manage redis repository plugin for nightly tag

### 3.1.25

- Extended configuration for init containers
- Support proxy at hybrid gateway level and system level

### 3.1.24

- Fix Management UI URL

### 3.1.23

- Fix init containers image repository and tag

### 3.1.22

- Configure init containers image repository and tag
- Update gravitee.io APIM v3.11.1

### 3.1.21

- Configure gateway sync service from ConfigMap

### 3.1.20

- Configure deployment strategy

### 3.1.19

- Provide a way to remove default plugins

### 3.1.18

- Fix alert-engine WS connection
- Configure ES timeout
- Fix typos in ES reporter lifecycle definitions
- Update gravitee.io APIM v3.10.0

### 3.1.17

- Fix issues with HTTP Bridge configuration

### 3.1.16

- Fix typo in API configmap

### 3.1.15

- Add support for tolerations for Portal

### 3.1.14

- Improve Deployment configurability

### 3.1.13

- Gateway Bridge Ingress based on networking.k8s.io

### 3.1.12

- Allow to configure Prometheus support for API Gateway and Management API
- Update gravitee.io APIM v3.8.4

### 3.1.11

- Allow to use the management node API as readinessProbe

### 3.1.10

- Fix Alert Engine configuration when alerting is disabled

### 3.1.9

- Rename Alert Engine connector when alerting is disabled

### 3.1.8

- Add support JDBC connection pool
- Fix baseURL generation issue
- Correctly evaluate ingress properties to customize constants.json file
- Enable only if the ssl dictionary is defined from values
- Downgrade required kube version to 1.14
- Update gravitee.io APIM v3.8.3

### 3.1.7

- Create an init container with JDBC driver for management API when JDBC is enabled

### 3.1.6

- Add support for policy configuration from gravitee.yml

### 3.1.5

- Client authentication support for HTTP bridge (hybrid deployment)

### 3.1.4

- [#94](https://github.com/gravitee-io/helm-charts/pull/94) Do not apply special treatment for nightly tag
- Update gravitee.io APIM v3.7.0

### 3.1.3

- Disable HTTP proxy by default

### 3.1.2

- Addition of configuration values for the kubernetes controller plugins
- Add configuration for Elasticsearch ILM
- Map handlers for API Gateway to override X-Transaction and X-Request
- Portal extraInitContainers mapped to ui

### 3.1.1

- Add support for extended reporters configurations
- Allow to configure trustAll for identity providers

### 3.1.0

- Manage default plugins
- Update gravitee.io APIM v3.6.0

### 3.0.21

- Add authSource field to ratelimit section
- Update gravitee.io APIM v3.5.3

### 3.0.20

- Allows to deploy nightly version of APIM
- Add mongo authSource field to configmaps when not using Mongo URI

### 3.0.19

- Externalize securityContext from deployments

### 3.0.18

- Enable technical api for api and gateway by default
- Add sane default value for technical api password
- Add gateway technical api spec to values.yaml
- Add technical ingress to gateway, like what was done for api-component
- Add technical api spec to gateway service
- Parametrize technical api portion of gateway configmap
- Add technical api enable flag and auth type options to api-configmap
- Update ui-deployment.yaml
- Minor ingress improvements 

### 3.0.17

- Update gravitee.io APIM v3.5.2

### 3.0.16

- Update gravitee.io APIM v3.5.0

### 3.0.15

- Fix mongo env var overloading using helm
- Add default company name to values.yaml
- Add company name to template
- Update Helm dependencies repository
- Allow to configure the fullname of services, deployments, ...
- Add condition for replica setting
- Simplify configuration of jdbc driver and other plugins

### 3.0.14

- Add custom management console URL handling resolve

- Update gravitee.io APIM v3.4.0

### 3.0.13

- Allow the configuration of an OIDC provider
- Fix helm requirements
- Add support for sidecar containers
- Add APIM redis example + remove values examples

### 3.0.12

- Add support for HTTP bridge deployment
- Fix issue with smtp templating values

- Update gravitee.io APIM v3.3.3
