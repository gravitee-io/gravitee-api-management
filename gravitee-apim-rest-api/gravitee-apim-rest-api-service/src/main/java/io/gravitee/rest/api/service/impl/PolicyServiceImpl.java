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
package io.gravitee.rest.api.service.impl;

import io.github.classgraph.ClassGraph;
import io.github.classgraph.MethodInfoList;
import io.github.classgraph.ScanResult;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.definition.model.Policy;
import io.gravitee.definition.model.flow.Step;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.core.api.Plugin;
import io.gravitee.plugin.core.api.PluginClassLoader;
import io.gravitee.plugin.policy.PolicyClassLoaderFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.api.annotations.OnRequest;
import io.gravitee.policy.api.annotations.OnRequestContent;
import io.gravitee.policy.api.annotations.OnResponse;
import io.gravitee.policy.api.annotations.OnResponseContent;
import io.gravitee.policy.api.annotations.RequireResource;
import io.gravitee.rest.api.model.PluginEntity;
import io.gravitee.rest.api.model.PolicyDevelopmentEntity;
import io.gravitee.rest.api.model.PolicyEntity;
import io.gravitee.rest.api.model.platform.plugin.SchemaDisplayFormat;
import io.gravitee.rest.api.service.JsonSchemaService;
import io.gravitee.rest.api.service.PolicyService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class PolicyServiceImpl extends AbstractPluginService<PolicyPlugin<?>, PolicyEntity> implements PolicyService {

    private final Map<String, PolicyDevelopmentEntity> policies = new ConcurrentHashMap<>();

    private PolicyClassLoaderFactory policyClassLoaderFactory;

    private final CurrentOrganizationCustomPlugins customPlugins;

    public PolicyServiceImpl(
        JsonSchemaService jsonSchemaService,
        ConfigurablePluginManager<PolicyPlugin<?>> pluginManager,
        PolicyClassLoaderFactory policyClassLoaderFactory,
        CurrentOrganizationCustomPlugins customPlugins
    ) {
        super(jsonSchemaService, pluginManager);
        this.policyClassLoaderFactory = policyClassLoaderFactory;
        this.customPlugins = customPlugins;
    }

    @Override
    protected Optional<CustomPlugin> findCustomPlugin(String pluginId) {
        return customPlugins.find(CustomPlugin.Type.POLICY, pluginId);
    }

    @Override
    protected List<CustomPlugin> listCustomPlugins() {
        return customPlugins.findAll(CustomPlugin.Type.POLICY);
    }

    /**
     * Custom policies are listed whatever {@code withResource} says: telling whether a policy requires a resource
     * takes its class, which the Management API never loads for them.
     */
    @Override
    public Set<PolicyEntity> findAll(Boolean withResource) {
        Stream<PolicyPlugin<?>> policies = super.list().stream();

        if (Boolean.FALSE.equals(withResource)) {
            policies = policies.filter(policyPlugin -> !policyPlugin.policy().isAnnotationPresent(RequireResource.class));
        }

        return Stream.concat(
            policies.filter(PolicyServiceImpl::isProxyPolicy).map(policyDefinition -> convert(policyDefinition, true)),
            listCustom().filter(PolicyServiceImpl::isProxyPolicy).map(this::convertManifest)
        ).collect(Collectors.toSet());
    }

    private static boolean isProxyPolicy(Plugin policyPlugin) {
        return (
            StringUtils.isEmpty(policyPlugin.manifest().properties().get("message")) ||
            StringUtils.isNotEmpty(policyPlugin.manifest().properties().get("proxy"))
        );
    }

    @Override
    public Set<PolicyEntity> findAll() {
        return findAll(true);
    }

    @Override
    public PolicyEntity findById(String policyId) {
        Plugin policyDefinition = getInstalledOrCustom(policyId);
        return policyDefinition instanceof PolicyPlugin<?> installed ? convert(installed, true) : convertManifest(policyDefinition);
    }

    @Override
    public String validatePolicyConfiguration(String policyName, String configuration) {
        return validateConfiguration(policyName, configuration);
    }

    @Override
    public void validatePolicyConfiguration(Step step) {
        if (step != null) {
            step.setConfiguration(validatePolicyConfiguration(step.getPolicy(), step.getConfiguration()));
        }
    }

    @Override
    public void validatePolicyConfiguration(Policy policy) {
        if (policy != null) {
            policy.setConfiguration(validatePolicyConfiguration(policy.getName(), policy.getConfiguration()));
        }
    }

    @Override
    public String getSchema(String pluginId, SchemaDisplayFormat schemaDisplayFormat) {
        if (schemaDisplayFormat == SchemaDisplayFormat.GV_SCHEMA_FORM) {
            try {
                log.debug("Find plugin schema for format {} by ID: {}", schemaDisplayFormat, pluginId);
                String schema = getSchemaInSubFolder(pluginId, "display-gv-schema-form");
                if (schema != null) {
                    return schema;
                }
                log.debug("No specific schema-form exists for this display format. Fall back on default schema-form.");
            } catch (IOException ioex) {
                log.debug("Error while getting specific schema-form for this display format. Fall back on default schema-form.");
            }
        }
        return getSchema(pluginId);
    }

    private PolicyEntity convertManifest(Plugin plugin) {
        PolicyEntity entity = new PolicyEntity();

        entity.setId(plugin.id());
        entity.setDescription(plugin.manifest().description());
        entity.setName(plugin.manifest().name());
        entity.setVersion(plugin.manifest().version());
        entity.setCategory(plugin.manifest().category());
        entity.setDeployed(plugin.deployed());
        entity.setFeature(plugin.manifest().feature());

        return entity;
    }

    private PolicyEntity convert(PolicyPlugin policyPlugin, Boolean withPlugin) {
        PolicyEntity entity = convertManifest(policyPlugin);

        if (withPlugin) {
            // Plugin information
            PluginEntity pluginEntity = new PluginEntity();

            pluginEntity.setPlugin(policyPlugin.clazz());
            pluginEntity.setPath(policyPlugin.path().toString());
            pluginEntity.setType(((Plugin) policyPlugin).type().toLowerCase());
            pluginEntity.setDependencies(policyPlugin.dependencies());

            entity.setPlugin(pluginEntity);
            entity.setDevelopment(loadPolicy(policyPlugin));
        }

        return entity;
    }

    private PolicyDevelopmentEntity loadPolicy(PolicyPlugin policy) {
        return policies.computeIfAbsent(
            policy.id(),
            new Function<String, PolicyDevelopmentEntity>() {
                @Override
                public PolicyDevelopmentEntity apply(String s) {
                    // Policy development information
                    PolicyDevelopmentEntity developmentEntity = new PolicyDevelopmentEntity();
                    developmentEntity.setClassName(policy.policy().getName());
                    if (io.gravitee.gateway.reactive.api.policy.Policy.class.isAssignableFrom(policy.policy())) {
                        developmentEntity.setOnRequestMethod("setOnRequestMethod");
                        developmentEntity.setOnResponseMethod("setOnResponseMethod");
                    } else {
                        ScanResult scan = null;
                        PluginClassLoader policyClassLoader = null;

                        try {
                            policyClassLoader = policyClassLoaderFactory.getOrCreateClassLoader(policy);

                            scan = new ClassGraph()
                                .enableMethodInfo()
                                .enableAnnotationInfo()
                                .acceptClasses(policy.policy().getName())
                                .ignoreParentClassLoaders()
                                .overrideClassLoaders(policyClassLoader)
                                .scan(1);

                            MethodInfoList methodInfo = scan.getClassInfo(policy.policy().getName()).getMethodInfo();

                            MethodInfoList filter = methodInfo.filter(
                                methodInfo1 ->
                                    methodInfo1.hasAnnotation(OnRequest.class.getName()) ||
                                    methodInfo1.hasAnnotation(OnRequestContent.class.getName())
                            );

                            if (!filter.isEmpty()) {
                                developmentEntity.setOnRequestMethod(filter.get(0).getName());
                            }

                            filter = methodInfo.filter(
                                methodInfo12 ->
                                    methodInfo12.hasAnnotation(OnResponse.class.getName()) ||
                                    methodInfo12.hasAnnotation(OnResponseContent.class.getName())
                            );

                            if (!filter.isEmpty()) {
                                developmentEntity.setOnResponseMethod(filter.get(0).getName());
                            }
                        } catch (Throwable ex) {
                            log.error("An unexpected error occurs while loading policy", ex);
                            return null;
                        } finally {
                            if (policyClassLoader != null) {
                                try {
                                    policyClassLoader.close();
                                } catch (IOException e) {
                                    log.error("An error has occurred while trying to close policy class loader", e);
                                }
                            }

                            if (scan != null) {
                                scan.close();
                            }
                        }
                    }
                    return developmentEntity;
                }
            }
        );
    }
}
