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
package io.gravitee.apim.core.api.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.exception.InvalidPathsException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.model.Path;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.installation.model.RestrictedDomain;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.core.utils.StringUtils;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Slf4j
@DomainService
public class VerifyApiPathDomainService implements Validator<VerifyApiPathDomainService.Input> {

    /**
     * @param caller who saves the paths, or {@code null} when unknown: then cross-host overlaps are rejected.
     */
    public record Input(String environmentId, String apiId, List<Path> paths, Caller caller) implements Validator.Input {
        public Input(String environmentId, String apiId, List<Path> paths) {
            this(environmentId, apiId, paths, null);
        }
    }

    public record Caller(String organizationId, String userId) {}

    private record HostAndPath(String host, String path) {
        static HostAndPath of(Path path) {
            return new HostAndPath(path.hasHost() ? path.getHost() : null, path.getPath());
        }
    }

    private final ApiQueryService apiSearchService;
    private final InstallationAccessQueryService installationAccessQueryService;
    private final ApiHostValidatorDomainService apiHostValidatorDomainService;
    private final PermissionDomainService permissionDomainService;

    public VerifyApiPathDomainService(
        ApiQueryService apiSearchService,
        InstallationAccessQueryService installationAccessQueryService,
        ApiHostValidatorDomainService apiHostValidatorDomainService,
        PermissionDomainService permissionDomainService
    ) {
        this.apiSearchService = apiSearchService;
        this.installationAccessQueryService = installationAccessQueryService;
        this.apiHostValidatorDomainService = apiHostValidatorDomainService;
        this.permissionDomainService = permissionDomainService;
    }

    @Override
    public Result<VerifyApiPathDomainService.Input> validateAndSanitize(VerifyApiPathDomainService.Input input) {
        if (CollectionUtils.isEmpty(input.paths)) {
            return Result.ofErrors(List.of(Error.severe("HTTP listener requires a minimum of one path")));
        }

        var sanitizedBuilder = input.paths.stream().map(Path::toBuilder).toList();

        var errors = new ArrayList<Error>();

        errors.addAll(invalidPathErrors(sanitizedBuilder));

        errors.addAll(duplicatePathErrors(sanitizedBuilder));

        errors.addAll(invalidDomainErrors(input.environmentId, sanitizedBuilder));

        errors.addAll(unavailablePathErrors(input, sanitizedBuilder));

        var sanitized = sanitizedBuilder.stream().map(Path.PathBuilder::build).toList();

        return Result.ofBoth(new Input(input.environmentId, input.apiId, sanitized, input.caller), errors);
    }

    private List<Error> invalidDomainErrors(String environmentId, List<Path.PathBuilder> sanitizedBuilder) throws InvalidPathsException {
        var errors = new ArrayList<Error>();

        var restrictedDomains = installationAccessQueryService.getGatewayRestrictedDomains(environmentId);

        if (CollectionUtils.isNotEmpty(restrictedDomains)) {
            for (var builder : sanitizedBuilder) {
                if (builder.build().hasHost()) {
                    invalidDomainError(builder.build(), restrictedDomains).ifPresent(errors::add);
                }
            }
            if (sanitizedBuilder.stream().noneMatch(builder -> builder.build().isOverrideAccess())) {
                sanitizedBuilder
                    .stream()
                    .findFirst()
                    .ifPresent(builder -> builder.overrideAccess(true));
            }
        }

        return errors;
    }

    private Optional<Validator.Error> invalidDomainError(Path path, List<RestrictedDomain> restrictedDomains) {
        var hostWithoutPort = extractHost(path.getHost());
        var hostPort = extractPort(path.getHost());

        var restrictedDomainsWithoutPort = restrictedDomains
            .stream()
            .map(restrictedDomainEntity -> extractHost(restrictedDomainEntity.getDomain()))
            .toList();

        var isValidDomain = apiHostValidatorDomainService.isValidDomainOrSubDomain(hostWithoutPort, restrictedDomainsWithoutPort);

        var isValidPort = isValidPort(hostPort, restrictedDomains);

        if (!isValidDomain || !isValidPort) {
            return Optional.of(Validator.Error.severe("Domain [%s] is invalid", path.getHost()));
        }
        return Optional.empty();
    }

    private List<Error> unavailablePathErrors(Input input, List<Path.PathBuilder> sanitizedBuilder) {
        var errors = new ArrayList<Error>();
        var paths = sanitizedBuilder.stream().map(Path.PathBuilder::build).toList();
        var storedPaths = new ArrayList<Path>();
        var pathsByOtherApiId = new LinkedHashMap<String, List<Path>>();

        apiSearchService
            .search(
                ApiSearchCriteria.builder()
                    .environmentId(input.environmentId)
                    .definitionVersion(List.of(DefinitionVersion.V2, DefinitionVersion.V4))
                    .build(),
                null,
                ApiFieldFilter.builder().pictureExcluded(true).build()
            )
            .forEach(api -> {
                var apiPaths = extractPaths(api);
                if (api.getId().equals(input.apiId)) {
                    storedPaths.addAll(apiPaths);
                } else if (CollectionUtils.isNotEmpty(apiPaths)) {
                    pathsByOtherApiId.put(api.getId(), apiPaths);
                }
            });

        pathsByOtherApiId
            .values()
            .forEach(existingPaths -> {
                var pathsWithHost = getPathsWithHost(paths);
                var existingPathsWithHost = getPathsWithHost(existingPaths);

                pathsWithHost.forEach((host, hostPaths) ->
                    hostPaths.forEach(hostPath -> {
                        var existingHostPaths = existingPathsWithHost.getOrDefault(host, List.of());
                        findConflictingPathError(hostPath, existingHostPaths).ifPresent(errors::add);
                    })
                );

                var pathsWithoutHosts = getPathsWithoutHost(paths);
                var existingPathsWithoutHost = getPathsWithoutHost(existingPaths);
                pathsWithoutHosts.forEach(path -> findConflictingPathError(path, existingPathsWithoutHost).ifPresent(errors::add));
            });

        hostCoverageError(input.caller, pathsNotStored(paths, storedPaths), pathsByOtherApiId).ifPresent(errors::add);

        return errors;
    }

    /**
     * Acceptors with a host are tried before host-less ones on the gateway, so a path with a host takes the requests
     * of the host-less paths it overlaps, on that host. Covering another API's paths reroutes its traffic, so only a
     * caller who may update that API may do it. Only paths the API does not already have are checked, so that APIs
     * overlapping before this check existed stay saveable. Overlaps beyond the first the caller may not make add no
     * information and one permission lookup each.
     */
    private Optional<Error> hostCoverageError(Caller caller, List<Path> newPaths, Map<String, List<Path>> pathsByOtherApiId) {
        var mayCover = coverageAllowance(caller);
        return pathsByOtherApiId
            .entrySet()
            .stream()
            .flatMap(entry ->
                newPaths
                    .stream()
                    .flatMap(candidate ->
                        entry
                            .getValue()
                            .stream()
                            .filter(existing -> overlapAcrossHost(candidate, existing))
                            .findFirst()
                            .map(existing -> Map.entry(entry.getKey(), coverageError(candidate, existing)))
                            .stream()
                    )
            )
            .filter(conflict -> !mayCover.test(conflict.getKey()))
            .map(Map.Entry::getValue)
            .findFirst();
    }

    private Predicate<String> coverageAllowance(Caller caller) {
        if (caller == null || caller.userId() == null) {
            return apiId -> false;
        }
        var answers = new HashMap<String, Boolean>();
        return apiId ->
            answers.computeIfAbsent(apiId, id ->
                permissionDomainService.hasPermission(
                    caller.organizationId(),
                    caller.userId(),
                    RolePermission.API_DEFINITION,
                    id,
                    RolePermissionAction.UPDATE
                )
            );
    }

    private static List<Path> pathsNotStored(List<Path> candidatePaths, List<Path> storedPaths) {
        var stored = storedPaths.stream().map(HostAndPath::of).collect(Collectors.toSet());
        return candidatePaths
            .stream()
            .filter(path -> !stored.contains(HostAndPath.of(path)))
            .toList();
    }

    private static boolean overlapAcrossHost(Path first, Path second) {
        boolean onlyOneHasHost = first.hasHost() != second.hasHost();
        boolean pathsOverlap = first.getPath().startsWith(second.getPath()) || second.getPath().startsWith(first.getPath());
        return onlyOneHasHost && pathsOverlap;
    }

    private static Error coverageError(Path candidate, Path existing) {
        if (candidate.hasHost()) {
            return Error.severe(
                "Path [%s%s] would take requests to path [%s] of another API",
                candidate.getHost(),
                candidate.getPath(),
                existing.getPath()
            );
        }
        return Error.severe(
            "Path [%s] would be shadowed on host [%s] by path [%s%s] of another API",
            candidate.getPath(),
            existing.getHost(),
            existing.getHost(),
            existing.getPath()
        );
    }

    private Optional<Error> findConflictingPathError(String path, List<String> existingPaths) {
        return existingPaths
            .stream()
            .filter(existingPath -> existingPath.startsWith(path) || path.startsWith(existingPath))
            .findFirst()
            .map(conflictingPath -> Error.severe("Path [%s] already exists", conflictingPath));
    }

    private List<Error> invalidPathErrors(List<Path.PathBuilder> sanitizedBuilder) {
        var errors = new ArrayList<Error>();

        sanitizedBuilder.forEach(builder -> {
            var path = builder.build();
            try {
                var sanitized = path.sanitize();
                builder.path(sanitized.getPath());
            } catch (InvalidPathsException e) {
                errors.add(Error.severe("Path [%s] is invalid", path.getPath()));
            }
        });

        return errors;
    }

    private List<Error> duplicatePathErrors(List<Path.PathBuilder> sanitizedBuilder) {
        var seen = new HashSet<>();
        return sanitizedBuilder
            .stream()
            .map(Path.PathBuilder::build)
            .filter(path -> !seen.add(path))
            .map(duplicate -> Error.severe("Path [%s] is duplicated", duplicate.getPath()))
            .toList();
    }

    private static Map<String, List<String>> getPathsWithHost(List<Path> paths) {
        return paths
            .stream()
            .filter(path -> StringUtils.isNotEmpty(path.getHost()))
            .collect(Collectors.groupingBy(Path::getHost, Collectors.mapping(Path::getPath, Collectors.toList())));
    }

    private static List<String> getPathsWithoutHost(List<Path> paths) {
        return paths
            .stream()
            .filter(path -> StringUtils.isEmpty(path.getHost()))
            .map(Path::getPath)
            .toList();
    }

    private static List<Path> extractPaths(Api api) {
        return switch (api.getApiDefinitionValue()) {
            case io.gravitee.definition.model.v4.Api v4Api -> getHttpV4Paths(v4Api);
            case io.gravitee.definition.model.Api v2Api -> getV2Paths(v2Api);
            case null, default -> new ArrayList<>();
        };
    }

    private static List<Path> getHttpV4Paths(io.gravitee.definition.model.v4.Api v4Api) {
        return v4Api
            .getListeners()
            .stream()
            .flatMap(listener -> listener instanceof HttpListener httpListener ? Stream.of(httpListener) : Stream.of())
            .flatMap(httpListener ->
                httpListener
                    .getPaths()
                    .stream()
                    .map(path ->
                        Path.builder().host(path.getHost()).path(path.getPath()).overrideAccess(path.isOverrideAccess()).build().sanitize()
                    )
            )
            .toList();
    }

    private static List<Path> getV2Paths(io.gravitee.definition.model.Api apiDefinition) {
        return apiDefinition
            .getProxy()
            .getVirtualHosts()
            .stream()
            .map(virtualHost ->
                Path.builder()
                    .host(virtualHost.getHost())
                    .path(virtualHost.getPath())
                    .overrideAccess(virtualHost.isOverrideEntrypoint())
                    .build()
                    .sanitize()
            )
            .toList();
    }

    private static boolean isValidPort(final String port, final List<RestrictedDomain> restrictedDomainEntities) {
        return restrictedDomainEntities
            .stream()
            .anyMatch(restrictedDomainEntity -> {
                String restrictedDomain = restrictedDomainEntity.getDomain();
                String restrictedPort = extractPort(restrictedDomain);
                return isValidPort(port, restrictedPort);
            });
    }

    private static boolean isValidPort(String port, String restrictedPort) {
        if (port == null && restrictedPort == null) {
            return true;
        }
        if (port == null && isDefaultHttp(restrictedPort)) {
            return true;
        }
        if (restrictedPort == null && isDefaultHttp(port)) {
            return true;
        }
        return Objects.equals(port, restrictedPort);
    }

    private static boolean isDefaultHttp(final String domainRestrictionOnlyPort) {
        return "80".equals(domainRestrictionOnlyPort) || "443".equals(domainRestrictionOnlyPort);
    }

    private static String extractHost(final String hostAndPort) {
        return hostAndPort.split(":")[0];
    }

    private static String extractPort(final String hostAndPort) {
        String[] split = hostAndPort.split(":");
        if (split.length > 1) {
            return split[1];
        }
        return null;
    }
}
