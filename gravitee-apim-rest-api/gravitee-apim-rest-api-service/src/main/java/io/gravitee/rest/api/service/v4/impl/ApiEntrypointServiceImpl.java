/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.rest.api.service.v4.impl;

import static io.gravitee.apim.core.utils.CollectionUtils.stream;

import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.tcp.TcpListener;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.nativeapi.mqtt.MqttListener;
import io.gravitee.rest.api.model.EntrypointEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.ApiEntrypointEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativeApiEntity;
import io.gravitee.rest.api.service.EntrypointService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.EntrypointNotFoundException;
import io.gravitee.rest.api.service.v4.ApiEntrypointService;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.springframework.stereotype.Component;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@Component
@CustomLog
public class ApiEntrypointServiceImpl implements ApiEntrypointService {

    private static final Pattern DUPLICATE_SLASH_REMOVER = Pattern.compile("(?<!(http:|https:))[//]+");
    // RFC 6454 section-7.1, serialized-origin regex from RFC 3986
    private static final String URI_PATH_SEPARATOR = "/";
    private static final String MQTT_SCHEME = "mqtts://";
    public static final Set<DefinitionVersion> APIS_WITHOUT_ENTRYPOINT = EnumSet.of(
        DefinitionVersion.FEDERATED,
        DefinitionVersion.FEDERATED_AGENT
    );

    private final ParameterService parameterService;
    private final EntrypointService entrypointService;
    private final AccessPointQueryService accessPointQueryService;

    public ApiEntrypointServiceImpl(
        final ParameterService parameterService,
        final EntrypointService entrypointService,
        final AccessPointQueryService accessPointQueryService
    ) {
        this.parameterService = parameterService;
        this.entrypointService = entrypointService;
        this.accessPointQueryService = accessPointQueryService;
    }

    @Override
    public List<ApiEntrypointEntity> getApiEntrypoints(final ExecutionContext executionContext, final GenericApiEntity genericApiEntity) {
        List<ApiEntrypointEntity> apiEntrypoints = new ArrayList<>();

        if (APIS_WITHOUT_ENTRYPOINT.contains(genericApiEntity.getDefinitionVersion()) || isWithoutProxy(genericApiEntity)) {
            return apiEntrypoints;
        }

        String defaultTcpPort = parameterService.find(
            executionContext,
            Key.PORTAL_TCP_PORT,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
        boolean mqttApi = isMqttApi(genericApiEntity);
        String defaultNativeDomain = parameterService.find(
            executionContext,
            mqttApi ? Key.PORTAL_MQTT_DOMAIN : Key.PORTAL_KAFKA_DOMAIN,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
        String defaultNativePort = parameterService.find(
            executionContext,
            mqttApi ? Key.PORTAL_MQTT_PORT : Key.PORTAL_KAFKA_PORT,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );

        if (genericApiEntity.getTags() != null && !genericApiEntity.getTags().isEmpty()) {
            List<EntrypointEntity> organizationEntrypoints = entrypointService.findAll(executionContext);

            organizationEntrypoints.forEach(entrypoint -> {
                // Check if organizationEntrypoints is matching all tags of the API
                boolean isEntrypointMatching = Arrays.stream(entrypoint.getTags()).allMatch(tag ->
                    genericApiEntity.getTags().stream().toList().contains(tag)
                );
                if (!isEntrypointMatching) {
                    return;
                }
                // Filter by environment
                String[] entrypointEnvironmentIds = entrypoint.getEnvironmentIds();
                if (entrypointEnvironmentIds != null && entrypointEnvironmentIds.length > 0) {
                    if (!Arrays.asList(entrypointEnvironmentIds).contains(executionContext.getEnvironmentId())) {
                        return;
                    }
                }
                if (!hasSupportedListeners(genericApiEntity)) {
                    return;
                }
                // Check if entrypoint is matching the API target
                if (entrypoint.getTarget() != getApiTarget(genericApiEntity)) {
                    return;
                }

                final String entrypointValue = mqttApi ? withoutScheme(entrypoint.getValue()) : entrypoint.getValue();

                apiEntrypoints.addAll(
                    getEntrypoints(
                        genericApiEntity,
                        entrypointValue,
                        defaultTcpPort,
                        entrypointValue.lastIndexOf(":") > 0
                            ? entrypointValue.substring(0, entrypointValue.lastIndexOf(":"))
                            : defaultNativeDomain,
                        entrypointValue.lastIndexOf(":") > 0
                            ? entrypointValue.substring(entrypointValue.lastIndexOf(":") + 1)
                            : defaultNativePort,
                        genericApiEntity.getTags(),
                        executionContext.getEnvironmentId()
                    )
                );
            });
        }

        // If empty, get the default entrypoint
        if (apiEntrypoints.isEmpty()) {
            String defaultEntrypoint = parameterService.find(
                executionContext,
                Key.PORTAL_ENTRYPOINT,
                executionContext.getEnvironmentId(),
                ParameterReferenceType.ENVIRONMENT
            );

            apiEntrypoints.addAll(
                getEntrypoints(
                    genericApiEntity,
                    defaultEntrypoint,
                    defaultTcpPort,
                    defaultNativeDomain,
                    defaultNativePort,
                    null,
                    executionContext.getEnvironmentId()
                )
            );
        }

        return deduplicateByTarget(apiEntrypoints);
    }

    /**
     * Removes duplicate entrypoints sharing the same target URL.
     * Duplicates appear whenever the resolved {@code target} does not depend on the matched
     * organization entrypoint mapping, so iterating over multiple matching mappings produces
     * identical entries. This is the case for:
     * <ul>
     *   <li>V4 HTTP listener paths with {@code overrideAccess=true} (target is built from the virtual host)</li>
     *   <li>V2 {@code VirtualHost} with {@code overrideEntrypoint=true} (same as above for legacy APIs)</li>
     *   <li>V4 TCP listeners (target is always {@code tcpHost:tcpPort}, where the port is the env-level
     *       {@code PORTAL_TCP_PORT} parameter, independent of the matched mapping)</li>
     * </ul>
     * Insertion order is preserved so the UI keeps a deterministic display.
     * <p>
     * The dedupe key is the raw {@code target} string; we assume host casing has been normalized
     * upstream (paths are intentionally not lower-cased because they are case-sensitive).
     */
    private List<ApiEntrypointEntity> deduplicateByTarget(final List<ApiEntrypointEntity> apiEntrypoints) {
        Map<String, ApiEntrypointEntity> deduplicated = new LinkedHashMap<>();
        for (ApiEntrypointEntity entrypoint : apiEntrypoints) {
            deduplicated.putIfAbsent(entrypoint.getTarget(), entrypoint);
        }
        return new ArrayList<>(deduplicated.values());
    }

    private List<ApiEntrypointEntity> getEntrypoints(
        final GenericApiEntity genericApiEntity,
        final String entrypointValue,
        final String tcpPort,
        final String nativeDomain,
        final String nativePort,
        final Set<String> tagEntrypoints,
        final String environmentId
    ) {
        if (genericApiEntity.getDefinitionVersion() != DefinitionVersion.V4) {
            ApiEntity api = (ApiEntity) genericApiEntity;
            return api
                .getProxy()
                .getVirtualHosts()
                .stream()
                .flatMap(virtualHost ->
                    getHttpApiEntrypointEntity(
                        entrypointValue,
                        virtualHost.getHost(),
                        virtualHost.getPath(),
                        virtualHost.isOverrideEntrypoint(),
                        tagEntrypoints,
                        environmentId
                    ).stream()
                )
                .toList();
        } else if (genericApiEntity.getDefinitionVersion() == DefinitionVersion.V4 && genericApiEntity instanceof NativeApiEntity api) {
            return api
                .getListeners()
                .stream()
                .flatMap(listener ->
                    switch (listener) {
                        case KafkaListener kafkaListener -> getKafkaNativeApiEntrypointEntity(
                            kafkaListener.getHost(),
                            nativeDomain,
                            nativePort,
                            tagEntrypoints,
                            environmentId
                        ).stream();
                        case MqttListener mqttListener -> getMqttNativeApiEntrypointEntity(
                            mqttListener.getHost(),
                            nativeDomain,
                            nativePort,
                            tagEntrypoints,
                            environmentId
                        ).stream();
                        default -> Stream.<ApiEntrypointEntity>empty();
                    }
                )
                .toList();
        } else {
            io.gravitee.rest.api.model.v4.api.ApiEntity api = (io.gravitee.rest.api.model.v4.api.ApiEntity) genericApiEntity;
            return api
                .getListeners()
                .stream()
                .flatMap(listener -> {
                    if (listener instanceof HttpListener httpListener) {
                        return httpListener
                            .getPaths()
                            .stream()
                            .flatMap(path ->
                                getHttpApiEntrypointEntity(
                                    entrypointValue,
                                    path.getHost(),
                                    path.getPath(),
                                    path.isOverrideAccess(),
                                    tagEntrypoints,
                                    environmentId
                                ).stream()
                            );
                    } else if (listener instanceof TcpListener tcpListener) {
                        return tcpListener
                            .getHosts()
                            .stream()
                            .map(tcpHost -> getTcpApiEntrypointEntity(tcpHost, tcpPort, entrypointValue, tagEntrypoints));
                    } else return Stream.empty();
                })
                .toList();
        }
    }

    private List<ApiEntrypointEntity> getHttpApiEntrypointEntity(
        final String entrypointHost,
        final String host,
        final String path,
        final boolean isOverride,
        final Set<String> tags,
        final String environmentId
    ) {
        final String defaultScheme = getScheme(entrypointHost);

        List<ApiEntrypointEntity> entrypoints = new ArrayList<>();

        if (host == null || !isOverride) {
            List<AccessPoint> accessPoints = this.accessPointQueryService.getGatewayAccessPoints(environmentId);
            if (accessPoints.isEmpty() || (tags != null && !tags.isEmpty())) {
                entrypoints.add(createHttpApiEntrypointEntity(defaultScheme, entrypointHost, path, tags, host));
            } else {
                for (AccessPoint accessPoint : accessPoints) {
                    String targetHost = accessPoint.getHost();
                    String scheme = accessPoint.isSecured() ? "https" : "http";
                    entrypoints.add(createHttpApiEntrypointEntity(scheme, targetHost, path, tags, targetHost));
                }
            }
        } else {
            entrypoints.add(createHttpApiEntrypointEntity(defaultScheme, host, path, tags, host));
        }

        return entrypoints;
    }

    ApiEntrypointEntity createHttpApiEntrypointEntity(
        String defaultScheme,
        String host,
        String path,
        Set<String> tags,
        String originalHost
    ) {
        if (!host.toLowerCase().startsWith("http")) {
            host = defaultScheme + "://" + host;
        }

        String url = DUPLICATE_SLASH_REMOVER.matcher(host + URI_PATH_SEPARATOR + path).replaceAll(URI_PATH_SEPARATOR);
        if (url.endsWith(URI_PATH_SEPARATOR)) {
            url = url.substring(0, url.length() - URI_PATH_SEPARATOR.length());
        }

        return new ApiEntrypointEntity(tags, url, originalHost);
    }

    private ApiEntrypointEntity getTcpApiEntrypointEntity(
        final String tcpHost,
        final String tcpPort,
        final String host,
        final Set<String> tags
    ) {
        String target = String.join(":", tcpHost, tcpPort);
        return new ApiEntrypointEntity(tags, target, host);
    }

    private List<ApiEntrypointEntity> getKafkaNativeApiEntrypointEntity(
        final String host,
        final String domain,
        final String port,
        final Set<String> tags,
        final String environmentId
    ) {
        List<ApiEntrypointEntity> entrypoints = new ArrayList<>();
        List<AccessPoint> accessPoints = this.accessPointQueryService.getKafkaGatewayAccessPoints(environmentId);

        if (accessPoints.isEmpty() || (tags != null && !tags.isEmpty())) {
            entrypoints.add(createKafkaNativeApiEntrypointEntity(host, domain, port, tags));
        } else {
            for (AccessPoint accessPoint : accessPoints) {
                String accessPointDomain = accessPoint.getHost();
                String targetDomain = accessPointDomain.contains(":")
                    ? accessPointDomain.substring(0, accessPointDomain.indexOf(":"))
                    : accessPointDomain;
                String targetPort = accessPointDomain.contains(":")
                    ? accessPointDomain.substring(accessPointDomain.indexOf(":") + 1)
                    : port;

                entrypoints.add(createKafkaNativeApiEntrypointEntity(host, targetDomain, targetPort, tags));
            }
        }
        return entrypoints;
    }

    private ApiEntrypointEntity createKafkaNativeApiEntrypointEntity(
        final String host,
        final String domain,
        final String port,
        final Set<String> tags
    ) {
        var target = nativeApiHostname(host, domain) + ":" + port;
        return new ApiEntrypointEntity(tags, target, host);
    }

    private List<ApiEntrypointEntity> getMqttNativeApiEntrypointEntity(
        final String host,
        final String domain,
        final String port,
        final Set<String> tags,
        final String environmentId
    ) {
        List<AccessPoint> accessPoints = this.accessPointQueryService.getMqttGatewayAccessPoints(environmentId);
        if (accessPoints.isEmpty() || (tags != null && !tags.isEmpty())) {
            return List.of(createMqttNativeApiEntrypointEntity(host, domain, port, tags));
        }
        return accessPoints
            .stream()
            .map(accessPoint -> {
                String accessPointHost = accessPoint.getHost();
                int portSeparator = accessPointHost.indexOf(":");
                return portSeparator >= 0
                    ? createMqttNativeApiEntrypointEntity(
                        host,
                        accessPointHost.substring(0, portSeparator),
                        accessPointHost.substring(portSeparator + 1),
                        tags
                    )
                    : createMqttNativeApiEntrypointEntity(host, accessPointHost, port, tags);
            })
            .toList();
    }

    private ApiEntrypointEntity createMqttNativeApiEntrypointEntity(
        final String host,
        final String domain,
        final String port,
        final Set<String> tags
    ) {
        var target = MQTT_SCHEME + nativeApiHostname(host, domain) + ":" + port;
        return new ApiEntrypointEntity(tags, target, host);
    }

    private static String withoutScheme(final String value) {
        int schemeSeparator = value.indexOf("://");
        return schemeSeparator >= 0 ? value.substring(schemeSeparator + 3) : value;
    }

    private static String nativeApiHostname(final String host, final String domain) {
        if (domain == null || domain.isBlank()) {
            return host;
        }
        if (domain.contains("{apiHost}")) {
            return domain.replace("{apiHost}", host);
        }
        return host + "." + domain;
    }

    private String getScheme(String entrypointValue) {
        String scheme = "https";
        if (entrypointValue != null) {
            try {
                scheme = new URL(entrypointValue).getProtocol();
            } catch (MalformedURLException e) {
                // return default scheme
            }
        }
        return scheme;
    }

    public String getApiEntrypointsListenerType(GenericApiEntity genericApiEntity) {
        if (genericApiEntity.getDefinitionVersion() == DefinitionVersion.V2) {
            return "HTTP";
        }

        if (genericApiEntity instanceof NativeApiEntity api) {
            return api
                .getListeners()
                .stream()
                .findFirst()
                .map(listener -> listener.getType().toString())
                .orElseThrow(() -> new EntrypointNotFoundException(api.getId()));
        }
        io.gravitee.rest.api.model.v4.api.ApiEntity api = (io.gravitee.rest.api.model.v4.api.ApiEntity) genericApiEntity;
        return api
            .getListeners()
            .stream()
            .findFirst()
            .map(listener -> listener.getType().toString())
            .orElseThrow(() -> new EntrypointNotFoundException(api.getId()));
    }

    private EntrypointEntity.Target getApiTarget(final GenericApiEntity genericApiEntity) {
        // V1 or V2 API
        if (genericApiEntity.getDefinitionVersion() != DefinitionVersion.V4) {
            return EntrypointEntity.Target.HTTP;
        }
        // V4 Native API
        if (genericApiEntity instanceof NativeApiEntity nativeApiEntity) {
            if (
                nativeApiEntity
                    .getListeners()
                    .stream()
                    .anyMatch(listener -> listener instanceof KafkaListener)
            ) {
                return EntrypointEntity.Target.KAFKA;
            }
            if (isMqttApi(nativeApiEntity)) {
                return EntrypointEntity.Target.MQTT;
            }
        }
        // V4 API
        if (genericApiEntity instanceof io.gravitee.rest.api.model.v4.api.ApiEntity apiEntity) {
            if (
                apiEntity
                    .getListeners()
                    .stream()
                    .anyMatch(listener -> listener instanceof TcpListener)
            ) {
                return EntrypointEntity.Target.TCP;
            }
            if (
                apiEntity
                    .getListeners()
                    .stream()
                    .anyMatch(listener -> listener instanceof HttpListener)
            ) {
                return EntrypointEntity.Target.HTTP;
            }
        }

        throw new EntrypointNotFoundException(genericApiEntity.getId());
    }

    /**
     * A federated API read by the v1 services is an {@link ApiEntity} with no definition version and no proxy. Like the
     * {@link #APIS_WITHOUT_ENTRYPOINT}, it has no Gravitee entrypoint: consumers call the provider.
     */
    private static boolean isWithoutProxy(GenericApiEntity api) {
        return api instanceof ApiEntity v2Api && v2Api.getProxy() == null;
    }

    private static boolean isMqttApi(GenericApiEntity api) {
        return api instanceof NativeApiEntity nativeApi && stream(nativeApi.getListeners()).anyMatch(MqttListener.class::isInstance);
    }

    private boolean hasSupportedListeners(GenericApiEntity api) {
        // V1/V2 are always supported (HTTP)
        if (api.getDefinitionVersion() != DefinitionVersion.V4) {
            log.debug("API [{}] has supported listener", api.getId());
            return true;
        }
        if (api instanceof io.gravitee.rest.api.model.v4.api.ApiEntity v4Api) {
            boolean hasCompatibleListener = v4Api
                .getListeners()
                .stream()
                .anyMatch(listener -> listener instanceof TcpListener || listener instanceof HttpListener);
            if (!hasCompatibleListener) {
                log.debug("API [{}] has no TCP or HTTP listeners — entrypoint checks will be skipped", api.getId());
            }
            return hasCompatibleListener;
        }
        // V4 Native APIs (Kafka, MQTT) don't need HTTP/TCP
        log.debug("API [{}] is a V4 Native API — skipping HTTP/TCP listener check", api.getId());
        return true;
    }
}
