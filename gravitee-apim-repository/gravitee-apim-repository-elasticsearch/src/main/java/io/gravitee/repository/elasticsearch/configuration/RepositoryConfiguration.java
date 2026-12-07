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
package io.gravitee.repository.elasticsearch.configuration;

import io.gravitee.common.util.EnvironmentUtils;
import io.gravitee.elasticsearch.config.Endpoint;
import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Elasticsearch repository configuration.
 *
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class RepositoryConfiguration {

    private static final String DEFAULT_ELASTICSEARCH_ENDPOINT = "http://localhost:9200";
    public static final String MAX_TERMS_COUNT_KEY = "analytics.elasticsearch.index.max_terms_count";
    private static final int DEFAULT_MAX_TERMS_COUNT = 65_536;

    @Autowired
    private Environment environment;

    /**
     * Prefix index name.
     */
    @Value("${analytics.elasticsearch.index:gravitee}")
    private String indexName;

    /**
     * Single index or index per type?
     */
    @Value("${analytics.elasticsearch.index_per_type:false}")
    private boolean perTypeIndex;

    /**
     * Index mode normal (daily index) vs ILM (managed by ILM). Left unset, it depends on the flavor.
     */
    @Value("${analytics.elasticsearch.index_mode:#{null}}")
    private String indexMode;

    /**
     * Kind of cluster: auto (detected from the cluster), classic or serverless.
     */
    @Value("${" + Flavor.SETTING + ":auto}")
    private String flavor = "auto";

    /**
     * Elasticsearch basic oauth login.
     */
    @Value("${analytics.elasticsearch.security.username:#{null}}")
    private String username;

    /**
     * Elasticsearch basic oauth password.
     */
    @Value("${analytics.elasticsearch.security.password:#{null}}")
    private String password;

    /**
     * Elasticsearch ssl keystore type. (jks, pkcs12,)
     */
    @Value("${analytics.elasticsearch.ssl.keystore.type:#{null}}")
    private String sslKeystoreType;

    /**
     * Elasticsearch ssl keystore path.
     */
    @Value("${analytics.elasticsearch.ssl.keystore.path:#{null}}")
    private String sslKeystore;

    /**
     * Elasticsearch ssl keystore password.
     */
    @Value("${analytics.elasticsearch.ssl.keystore.password:#{null}}")
    private String sslKeystorePassword;

    /**
     * Elasticsearch ssl pem certs paths
     */
    private List<String> sslPemCerts;

    /**
     * Elasticsearch ssl pem keys paths
     */
    private List<String> sslPemKeys;

    /**
     * Configurable request timeout for http requests to elasticsearch
     */
    @Value("${analytics.elasticsearch.http.timeout:10000}")
    private Long requestTimeout;

    /**
     * The cluster's {@code index.max_result_window}, past which Elasticsearch refuses a from/size page.
     *
     * <p>Configurable because it is an index setting, not a protocol limit: operators routinely raise it on
     * log and metrics indices, and a query layer that assumed the default would refuse pages the cluster
     * would happily serve. The default here is Elasticsearch's own.
     */
    @Value("${analytics.elasticsearch.index.max_result_window:10000}")
    private int maxResultWindow;

    /**
     * The cluster's {@code index.max_terms_count}: the most values one terms query may hold. A search that
     * filters on the request ids another search found sends them all in one terms query.
     *
     * <p>Configurable for the reason {@link #maxResultWindow} is; the default is Elasticsearch's own. Set above
     * the cluster's value, every index holding the matches refuses a search with more ids than that. Elasticsearch
     * still answers with the other indices, and the client does not report the refused ones: the search shows fewer
     * logs, and fails only when every index refuses it.
     */
    @Value("${" + MAX_TERMS_COUNT_KEY + ":" + DEFAULT_MAX_TERMS_COUNT + "}")
    private int maxTermsCount = DEFAULT_MAX_TERMS_COUNT;

    @Value("${analytics.elasticsearch.http.proxy.type:HTTP}")
    private String proxyType;

    @Value("${analytics.elasticsearch.http.proxy.http.host:#{systemProperties['http.proxyHost'] ?: 'localhost'}}")
    private String proxyHttpHost;

    @Value("${analytics.elasticsearch.http.proxy.http.port:#{systemProperties['http.proxyPort'] ?: 3128}}")
    private int proxyHttpPort;

    @Value("${analytics.elasticsearch.http.proxy.http.username:#{null}}")
    private String proxyHttpUsername;

    @Value("${analytics.elasticsearch.http.proxy.http.password:#{null}}")
    private String proxyHttpPassword;

    @Value("${analytics.elasticsearch.http.proxy.https.host:#{systemProperties['https.proxyHost'] ?: 'localhost'}}")
    private String proxyHttpsHost;

    @Value("${analytics.elasticsearch.http.proxy.https.port:#{systemProperties['https.proxyPort'] ?: 3128}}")
    private int proxyHttpsPort;

    @Value("${analytics.elasticsearch.http.proxy.https.username:#{null}}")
    private String proxyHttpsUsername;

    @Value("${analytics.elasticsearch.http.proxy.https.password:#{null}}")
    private String proxyHttpsPassword;

    /**
     * Elasticsearch endpoints
     */
    private List<Endpoint> endpoints;

    private Map<String, String> crossClusterMapping;

    public int getMaxResultWindow() {
        return maxResultWindow;
    }

    @PostConstruct
    void warnOnInvalidMaxTermsCount() {
        if (maxTermsCount <= 0) {
            log.warn("{} is {}: it must be above zero, {} is used instead", MAX_TERMS_COUNT_KEY, maxTermsCount, DEFAULT_MAX_TERMS_COUNT);
        }
    }

    /** @return {@code index.max_terms_count} as configured, or Elasticsearch's default when it is zero or less */
    public int getMaxTermsCount() {
        return maxTermsCount > 0 ? maxTermsCount : DEFAULT_MAX_TERMS_COUNT;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Long getRequestTimeout() {
        return requestTimeout;
    }

    public List<Endpoint> getEndpoints() {
        if (endpoints == null) {
            endpoints = initializeEndpoints();
        }

        return endpoints;
    }

    public void setEndpoints(List<Endpoint> endpoints) {
        this.endpoints = endpoints;
    }

    public String getIndexName() {
        return indexName;
    }

    public void setIndexName(String indexName) {
        this.indexName = indexName;
    }

    public boolean isPerTypeIndex() {
        return perTypeIndex;
    }

    public void setPerTypeIndex(boolean perTypeIndex) {
        this.perTypeIndex = perTypeIndex;
    }

    public String getSslKeystoreType() {
        return sslKeystoreType;
    }

    public void setSslKeystoreType(String sslKeystoreType) {
        this.sslKeystoreType = sslKeystoreType;
    }

    public String getSslKeystore() {
        return sslKeystore;
    }

    public void setSslKeystore(String sslKeystore) {
        this.sslKeystore = sslKeystore;
    }

    public String getSslKeystorePassword() {
        return sslKeystorePassword;
    }

    public void setSslKeystorePassword(String sslKeystorePassword) {
        this.sslKeystorePassword = sslKeystorePassword;
    }

    public List<String> getSslPemCerts() {
        if (sslPemCerts == null) {
            sslPemCerts = readPropertyAsList("analytics.elasticsearch.ssl.keystore.certs");
        }

        return sslPemCerts;
    }

    public void setSslPemCerts(List<String> sslPemCerts) {
        this.sslPemCerts = sslPemCerts;
    }

    public List<String> getSslPemKeys() {
        if (sslPemKeys == null) {
            sslPemKeys = readPropertyAsList("analytics.elasticsearch.ssl.keystore.keys");
        }

        return sslPemKeys;
    }

    public void setSslPemKeys(List<String> sslPemKeys) {
        this.sslPemKeys = sslPemKeys;
    }

    public String getIndexMode() {
        return indexMode;
    }

    public void setIndexMode(String indexMode) {
        this.indexMode = indexMode;
    }

    /**
     * @return the index mode as configured, or empty when it is left to the flavor
     */
    public Optional<String> getConfiguredIndexMode() {
        return StringUtils.hasText(indexMode) ? Optional.of(indexMode.trim()) : Optional.empty();
    }

    public String getFlavor() {
        return flavor;
    }

    private boolean crossClusterInitialized;

    public Map<String, String> getCrossClusterMapping() {
        if (!crossClusterInitialized) {
            crossClusterMapping = initializeCrossClusterMapping();
        }

        return crossClusterMapping;
    }

    public boolean hasCrossClusterMapping() {
        Map<String, String> mapping = getCrossClusterMapping();
        return mapping != null && !mapping.isEmpty();
    }

    private Map<String, String> initializeCrossClusterMapping() {
        crossClusterInitialized = true;

        // Try new prefix first, fall back to legacy prefix
        Map<String, Object> tenantMapping = EnvironmentUtils.getPropertiesStartingWith(
            (ConfigurableEnvironment) environment,
            "repositories.analytics.elasticsearch.cross_cluster.mapping."
        );

        if (tenantMapping == null || tenantMapping.isEmpty()) {
            tenantMapping = EnvironmentUtils.getPropertiesStartingWith(
                (ConfigurableEnvironment) environment,
                "analytics.elasticsearch.cross_cluster.mapping."
            );
        }

        if (tenantMapping != null && !tenantMapping.isEmpty()) {
            Map<String, String> mapping = new HashMap<>(tenantMapping.size());
            tenantMapping.forEach((s, o) -> mapping.put(s.substring(s.lastIndexOf('.') + 1), (String) o));

            return mapping;
        }

        return null;
    }

    public void setCrossClusterMapping(Map<String, String> crossClusterMapping) {
        this.crossClusterMapping = crossClusterMapping;
    }

    private List<String> readPropertyAsList(String property) {
        String key = String.format("%s[%s]", property, 0);
        List<String> properties = new ArrayList<>();

        while (environment.containsProperty(key)) {
            String p = environment.getProperty(key);
            properties.add(p);

            key = String.format("%s[%s]", property, properties.size());
        }

        // fallback to single value style for backward compatibility
        if (properties.isEmpty()) {
            properties.add(environment.getProperty(property));
        }

        return properties;
    }

    private List<Endpoint> initializeEndpoints() {
        String key = String.format("analytics.elasticsearch.endpoints[%s]", 0);
        List<Endpoint> endpoints = new ArrayList<>();

        while (environment.containsProperty(key)) {
            String url = environment.getProperty(key);
            endpoints.add(new Endpoint(url));

            key = String.format("analytics.elasticsearch.endpoints[%s]", endpoints.size());
        }

        // Use default host if required
        if (endpoints.isEmpty()) {
            endpoints.add(new Endpoint(DEFAULT_ELASTICSEARCH_ENDPOINT));
        }

        return endpoints;
    }

    public void setRequestTimeout(Long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public String getProxyType() {
        return proxyType;
    }

    public void setProxyType(String proxyType) {
        this.proxyType = proxyType;
    }

    public String getProxyHttpHost() {
        return proxyHttpHost;
    }

    public void setProxyHttpHost(String proxyHttpHost) {
        this.proxyHttpHost = proxyHttpHost;
    }

    public int getProxyHttpPort() {
        return proxyHttpPort;
    }

    public void setProxyHttpPort(int proxyHttpPort) {
        this.proxyHttpPort = proxyHttpPort;
    }

    public String getProxyHttpUsername() {
        return proxyHttpUsername;
    }

    public void setProxyHttpUsername(String proxyHttpUsername) {
        this.proxyHttpUsername = proxyHttpUsername;
    }

    public String getProxyHttpPassword() {
        return proxyHttpPassword;
    }

    public void setProxyHttpPassword(String proxyHttpPassword) {
        this.proxyHttpPassword = proxyHttpPassword;
    }

    public String getProxyHttpsHost() {
        return proxyHttpsHost;
    }

    public void setProxyHttpsHost(String proxyHttpsHost) {
        this.proxyHttpsHost = proxyHttpsHost;
    }

    public int getProxyHttpsPort() {
        return proxyHttpsPort;
    }

    public void setProxyHttpsPort(int proxyHttpsPort) {
        this.proxyHttpsPort = proxyHttpsPort;
    }

    public String getProxyHttpsUsername() {
        return proxyHttpsUsername;
    }

    public void setProxyHttpsUsername(String proxyHttpsUsername) {
        this.proxyHttpsUsername = proxyHttpsUsername;
    }

    public String getProxyHttpsPassword() {
        return proxyHttpsPassword;
    }

    public void setProxyHttpsPassword(String proxyHttpsPassword) {
        this.proxyHttpsPassword = proxyHttpsPassword;
    }

    public boolean isProxyConfigured() {
        boolean configured = !EnvironmentUtils.getPropertiesStartingWith(
            (ConfigurableEnvironment) environment,
            "repositories.analytics.elasticsearch.http.proxy"
        ).isEmpty();

        if (!configured) {
            configured = !EnvironmentUtils.getPropertiesStartingWith(
                (ConfigurableEnvironment) environment,
                "analytics.elasticsearch.http.proxy"
            ).isEmpty();
        }

        return configured;
    }

    public boolean isCrossClusterInitialized() {
        return crossClusterInitialized;
    }

    public void setCrossClusterInitialized(boolean crossClusterInitialized) {
        this.crossClusterInitialized = crossClusterInitialized;
    }
}
