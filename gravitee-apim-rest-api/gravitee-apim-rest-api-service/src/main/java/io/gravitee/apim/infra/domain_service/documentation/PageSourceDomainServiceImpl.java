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
package io.gravitee.apim.infra.domain_service.documentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.documentation.domain_service.PageSourceDomainService;
import io.gravitee.apim.core.documentation.exception.InvalidPageSourceException;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.model.PageSource;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.fetcher.api.Fetcher;
import io.gravitee.fetcher.api.FetcherConfiguration;
import io.gravitee.fetcher.api.FetcherException;
import io.gravitee.fetcher.api.Resource;
import io.gravitee.fetcher.api.ResourceNotFoundException;
import io.gravitee.fetcher.api.Sensitive;
import io.gravitee.plugin.core.api.PluginManager;
import io.gravitee.plugin.fetcher.FetcherPlugin;
import io.gravitee.rest.api.fetcher.FetcherConfigurationAddress;
import io.gravitee.rest.api.fetcher.FetcherConfigurationFactory;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.sanitizer.FetcherDestinationPolicy;
import io.gravitee.rest.api.service.sanitizer.SafeFetcher;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Service
@AllArgsConstructor
@Slf4j
public class PageSourceDomainServiceImpl implements PageSourceDomainService {

    public static final String SENSITIVE_DATA_REPLACEMENT = "********";

    private final FetcherConfigurationFactory fetcherConfigurationFactory;
    private final PluginManager<FetcherPlugin<?>> pluginManager;
    private final ApplicationContext applicationContext;
    private final ImportConfiguration importConfiguration;

    @Override
    public void setContentFromSource(Page page) {
        loadFetcher(page).ifPresentOrElse(fetcher -> fetchContent(fetcher, page), () -> page.setUseAutoFetch(false));
    }

    @Override
    public void removeSensitiveData(Page page) {
        maskSensitiveData(page, true);
    }

    @Override
    public PageSource withoutSensitiveData(PageSource source) {
        if (source == null) {
            return null;
        }
        // The map mirrors the configuration, secrets included, and only the configuration is masked
        var copy = Page.builder().source(source.toBuilder().configurationMap(null).build()).build();
        maskSensitiveData(copy, false);
        return copy.getSource();
    }

    @Override
    public void rejectSensitivePlaceholders(Page page) {
        loadFetcher(page).ifPresent(fetcher -> {
            FetcherConfiguration fetcherConfiguration = fetcher.getConfiguration();
            for (Field field : fetcherConfiguration.getClass().getDeclaredFields()) {
                if (field.isAnnotationPresent(Sensitive.class) && SENSITIVE_DATA_REPLACEMENT.equals(read(field, fetcherConfiguration))) {
                    throw InvalidPageSourceException.unresolvedSensitivePlaceholder(page.getName(), field.getName());
                }
            }
        });
    }

    private void maskSensitiveData(Page page, boolean maskUnsetSecrets) {
        // Without its fetcher plugin, which fields are secret is unknown: hide the whole configuration rather than return it raw
        if (page.getSource() != null && loadPlugin(page.getSource()).isEmpty()) {
            page.getSource().setConfiguration(null);
            return;
        }
        loadFetcher(page).ifPresent(fetcher -> {
            FetcherConfiguration fetcherConfiguration = fetcher.getConfiguration();
            Field[] fields = fetcherConfiguration.getClass().getDeclaredFields();
            for (Field field : fields) {
                if (field.isAnnotationPresent(Sensitive.class) && (maskUnsetSecrets || isSet(read(field, fetcherConfiguration)))) {
                    boolean accessible = field.isAccessible();
                    field.setAccessible(true);
                    try {
                        field.set(fetcherConfiguration, SENSITIVE_DATA_REPLACEMENT);
                    } catch (IllegalAccessException e) {
                        log.error("Error while removing fetcher sensitive data", e);
                    }
                    field.setAccessible(accessible);
                }
            }
            page.getSource().setConfiguration((new ObjectMapper().valueToTree(fetcherConfiguration).toString()));
        });
    }

    private static Object read(Field field, FetcherConfiguration fetcherConfiguration) {
        boolean accessible = field.isAccessible();
        field.setAccessible(true);
        try {
            return field.get(fetcherConfiguration);
        } catch (IllegalAccessException e) {
            throw new TechnicalDomainException("Unable to read the source configuration field %s".formatted(field.getName()), e);
        } finally {
            field.setAccessible(accessible);
        }
    }

    private static boolean isSet(Object value) {
        return value instanceof String text ? !text.isEmpty() : value != null;
    }

    @Override
    public void mergeSensitiveData(Page oldPage, Page newPage) {
        if (oldPage.getSource() == null || newPage.getSource() == null) {
            return;
        }
        // The read hid this configuration because its plugin is missing: sent back as is, it must not erase the stored one
        if (
            newPage.getSource().getConfiguration() == null &&
            Objects.equals(oldPage.getSource().getType(), newPage.getSource().getType()) &&
            loadPlugin(oldPage.getSource()).isEmpty()
        ) {
            newPage.getSource().setConfiguration(oldPage.getSource().getConfiguration());
            return;
        }
        if (oldPage.getSource().getConfiguration() == null || newPage.getSource().getConfiguration() == null) {
            return;
        }

        var oldFetcherOpt = loadFetcher(oldPage);
        var newFetcherOpt = loadFetcher(newPage);

        if (oldFetcherOpt.isPresent() && newFetcherOpt.isPresent()) {
            var oldFetcher = oldFetcherOpt.get();
            var newFetcher = newFetcherOpt.get();

            FetcherConfiguration originalFetcherConfiguration = oldFetcher.getConfiguration();
            FetcherConfiguration updatedFetcherConfiguration = newFetcher.getConfiguration();
            var sameAddress = FetcherConfigurationAddress.sameAddress(
                oldPage.getSource().getConfiguration(),
                newPage.getSource().getConfiguration()
            );
            boolean updated = false;

            Field[] fields = originalFetcherConfiguration.getClass().getDeclaredFields();
            for (Field field : fields) {
                if (field.isAnnotationPresent(Sensitive.class)) {
                    boolean accessible = field.isAccessible();
                    field.setAccessible(true);
                    try {
                        Object updatedValue = field.get(updatedFetcherConfiguration);
                        if (SENSITIVE_DATA_REPLACEMENT.equals(updatedValue)) {
                            var storedValue = field.get(originalFetcherConfiguration);
                            // A stored secret is only handed back to the address it was configured for
                            if (!sameAddress && storedValue != null) {
                                throw InvalidPageSourceException.unresolvedSensitivePlaceholder(newPage.getName(), field.getName());
                            }
                            updated = true;
                            field.set(updatedFetcherConfiguration, storedValue);
                        }
                    } catch (IllegalAccessException | IllegalArgumentException e) {
                        log.error("Error while merging original fetcher sensitive data to new fetcher", e);
                    }
                    field.setAccessible(accessible);
                }
            }
            if (updated) {
                newPage.getSource().setConfiguration((new ObjectMapper().valueToTree(updatedFetcherConfiguration).toString()));
            }
        }
    }

    private void fetchContent(Fetcher fetcher, Page page) {
        if (page.getType() != Page.Type.ROOT) {
            page.setContent(readContent(fetcher, page));
        }
        page.setUseAutoFetch(fetcher.getConfiguration().isAutoFetch());
    }

    /**
     * The failure message reaches the caller and the logs, so it never carries the source configuration: on update it holds
     * the stored secrets, restored over the masked placeholder. Only the fetcher's own message is kept, stripped of any
     * secret it might echo. The stack trace is logged at debug only, as third-party causes cannot be redacted.
     */
    private String readContent(Fetcher fetcher, Page page) {
        var sourceType = page.getSource().getType();
        try {
            return readAll(fetcher.fetch(), page);
        } catch (UrlForbiddenException e) {
            throw new InvalidPageSourceException(
                "The page source [%s] points to an address that is not allowed: %s".formatted(sourceType, e.getMessage()),
                e
            );
        } catch (FetcherException e) {
            var message = "Unable to fetch the page content from source [%s]: %s".formatted(
                sourceType,
                redactSecrets(Objects.toString(e.getMessage(), e.getClass().getSimpleName()), fetcher.getConfiguration())
            );
            log.warn("Unable to fetch the content of page [id={}]: {}", page.getId(), message);
            log.debug("Fetch failure of page [id={}] from source [type={}]", page.getId(), sourceType, e);
            if (e instanceof ResourceNotFoundException) {
                throw new InvalidPageSourceException(message, e);
            }
            throw new TechnicalDomainException(message, e);
        }
    }

    private static String readAll(Resource resource, Page page) {
        var sourceType = page.getSource().getType();
        try (var content = resource.getContent()) {
            return new String(content.readAllBytes(), Charset.defaultCharset());
        } catch (IOException e) {
            log.warn("Unable to read the content of page [id={}] fetched from source [type={}]", page.getId(), sourceType);
            log.debug("Read failure of page [id={}] content fetched from source [type={}]", page.getId(), sourceType, e);
            throw new TechnicalDomainException("Unable to read the page content fetched from source [%s]".formatted(sourceType), e);
        }
    }

    private static String redactSecrets(String message, FetcherConfiguration configuration) {
        JsonNode values = new ObjectMapper().valueToTree(configuration);
        var redacted = message;
        for (Field field : configuration.getClass().getDeclaredFields()) {
            if (!field.isAnnotationPresent(Sensitive.class)) {
                continue;
            }
            var value = values.get(field.getName());
            if (value == null) {
                // A secret that cannot be read cannot be stripped: hide the whole message rather than risk echoing it
                return SENSITIVE_DATA_REPLACEMENT;
            }
            if (value.isTextual() && !value.asText().isBlank()) {
                var secret = value.asText();
                redacted = redacted
                    .replace(secret, SENSITIVE_DATA_REPLACEMENT)
                    .replace(URLEncoder.encode(secret, StandardCharsets.UTF_8), SENSITIVE_DATA_REPLACEMENT);
            }
        }
        return redacted;
    }

    private Optional<Fetcher> loadFetcher(Page page) {
        return Optional.ofNullable(page.getSource())
            .flatMap(this::loadPlugin)
            .map(plugin -> buildFetcher(plugin, page.getSource()));
    }

    private Optional<FetcherPlugin<?>> loadPlugin(PageSource source) {
        return Optional.ofNullable(pluginManager.get(source.getType()));
    }

    @SuppressWarnings("unchecked")
    private Fetcher buildFetcher(FetcherPlugin<?> plugin, PageSource source) {
        try {
            var classLoader = plugin.fetcher().getClassLoader();
            var configClass = (Class<? extends FetcherConfiguration>) classLoader.loadClass(plugin.configuration().getName());
            var config = fetcherConfigurationFactory.create(configClass, source.getConfiguration());
            var fetcherClass = (Class<? extends Fetcher>) classLoader.loadClass(plugin.clazz());
            var fetcher = fetcherClass.getConstructor(configClass).newInstance(config);
            applicationContext.getAutowireCapableBeanFactory().autowireBean(fetcher);
            return SafeFetcher.wrap(fetcher, FetcherDestinationPolicy.of(importConfiguration));
        } catch (Exception e) {
            throw new TechnicalDomainException("unable to build fetcher instance", e);
        }
    }
}
