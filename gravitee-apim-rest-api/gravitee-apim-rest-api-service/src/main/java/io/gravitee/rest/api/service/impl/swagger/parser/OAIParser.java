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
package io.gravitee.rest.api.service.impl.swagger.parser;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.SwaggerDescriptorException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.swagger.OAIDescriptor;
import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import io.swagger.v3.parser.util.DeserializationUtils;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.lang3.SystemUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public class OAIParser extends AbstractDescriptorParser<OAIDescriptor> {

    private final Logger logger = LoggerFactory.getLogger(OAIParser.class);

    private static final String REF = "$ref";
    private static final Pattern BARE_NAME = Pattern.compile("[A-Za-z0-9_-]+");
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(30))
        .proxy(ProxySelector.getDefault())
        .build();

    static {
        System.setProperty(String.format("%s.trustAll", io.swagger.v3.parser.util.RemoteUrl.class.getName()), Boolean.TRUE.toString());
    }

    public OAIDescriptor parse(String content, ParseOptions options) {
        OpenAPIParser parser = new OpenAPIParser();
        SwaggerParseResult parseResult;

        // Only the descriptor itself is read: a descriptor split across several documents has to be bundled.
        String descriptorContent = content;
        boolean location = isLocationUrl(content);
        boolean resolvesReferences = resolvesReferences(options);
        if (resolvesReferences && location) {
            descriptorContent = fetchDescriptor(content);
            location = false;
        }
        if (!location) {
            JsonNode document = readTree(descriptorContent);
            if (document != null) {
                checkNoSwagger1ResourceListing(document);
                if (resolvesReferences) {
                    checkOnlyInternalReferences(document);
                }
            }
        }

        String path = descriptorContent;
        Path tmp = null;

        if (!location) {
            // Swagger v1 supports only a URL to read swagger: create temporary file for Swagger parser
            try {
                tmp = createTempFile(descriptorContent);
                path = tmp.toAbsolutePath().toString();
            } catch (RuntimeException e) {
                logger.warn("Unable to create temporary file, raw content will be passed to OAI parser: {}", e.getMessage());
            }
        }

        try {
            parseResult = parser.readLocation(path, null, options);
        } finally {
            // Always clean up the temp file, even when the parser throws on an invalid descriptor.
            if (tmp != null) {
                deleteTempFile(tmp);
            }
        }

        /* Hack due to swagger v1 converting issue
         * See https://github.com/swagger-api/swagger-parser/issues/1451
         */
        if (parseResult.getMessages() != null) {
            final List<String> filteredMessages = parseResult
                .getMessages()
                .stream()
                .filter(message -> message != null && !message.matches("^attribute info.contact.*"))
                .collect(Collectors.toList());
            parseResult.setMessages(filteredMessages);
        }

        if (parseResult.getOpenAPI() == null) {
            throw new SwaggerDescriptorException("Malformed descriptor");
        }

        OAIDescriptor descriptor = new OAIDescriptor(parseResult.getOpenAPI());
        descriptor.setMessages(parseResult.getMessages());
        return descriptor;
    }

    @Override
    public OAIDescriptor parse(String content) {
        return parse(content, null);
    }

    private static boolean resolvesReferences(ParseOptions options) {
        return options != null && (options.isResolve() || options.isResolveFully());
    }

    private static String fetchDescriptor(String location) {
        String scheme = location.toLowerCase(Locale.ROOT);
        if (!scheme.startsWith("http://") && !scheme.startsWith("https://")) {
            throw new SwaggerDescriptorException("Only http and https descriptor URLs are supported");
        }
        HttpResponse<String> response;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(location))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json, application/yaml, */*")
                .GET()
                .build();
            response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SwaggerDescriptorException("Unable to fetch the descriptor", e);
        } catch (IOException | IllegalArgumentException e) {
            throw new SwaggerDescriptorException("Unable to fetch the descriptor", e);
        }
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            throw new SwaggerDescriptorException("Redirects are not followed when reading a descriptor URL");
        }
        if (status < 200 || status >= 300) {
            throw new SwaggerDescriptorException("Unable to fetch the descriptor (HTTP " + status + ")");
        }
        return response.body();
    }

    private static JsonNode readTree(String content) {
        try {
            return DeserializationUtils.deserializeIntoTree(content, null);
        } catch (RuntimeException e) {
            throw new SwaggerDescriptorException("Malformed descriptor", e);
        }
    }

    /**
     * A Swagger 1.x resource listing only gives the paths of its API declarations, which the parser then loads from
     * the descriptor location.
     */
    private static void checkNoSwagger1ResourceListing(JsonNode document) {
        if (!document.has("swaggerVersion")) {
            return;
        }
        for (JsonNode api : document.path("apis")) {
            if (!api.has("operations")) {
                throw new SwaggerDescriptorException(
                    "Swagger 1.x resource listings are not supported. Import an API declaration, with its operations, instead."
                );
            }
        }
    }

    private static void checkOnlyInternalReferences(JsonNode document) {
        // Swagger 1.x/2.0 and OpenAPI 3.0 read a bare name ("Pet") as a model of the document; later versions read
        // it as a URI relative to the document.
        String openApiVersion = document.path("openapi").asText("");
        boolean bareNameIsInternal = openApiVersion.isEmpty() || openApiVersion.startsWith("3.0");
        checkOnlyInternalReferences(document, bareNameIsInternal);
    }

    private static void checkOnlyInternalReferences(JsonNode node, boolean bareNameIsInternal) {
        JsonNode ref = node.get(REF);
        if (ref != null && ref.isTextual() && !isInternalReference(ref.textValue(), bareNameIsInternal)) {
            throw new SwaggerDescriptorException(
                "External references are not supported: '" + ref.textValue() + "'. Bundle the descriptor into a single document."
            );
        }
        node.forEach(child -> checkOnlyInternalReferences(child, bareNameIsInternal));
    }

    private static boolean isInternalReference(String ref, boolean bareNameIsInternal) {
        return ref.startsWith("#") || (bareNameIsInternal && BARE_NAME.matcher(ref).matches());
    }

    private Path createTempFile(String content) {
        Path temp = createSecuredTempFile();

        try (FileWriter out = new FileWriter(temp.toFile()); BufferedWriter bw = new BufferedWriter(out)) {
            bw.write(content);
        } catch (IOException ioe) {
            throw new TechnicalManagementException("An error occurs while trying to create temp file", ioe);
        }

        return temp;
    }

    private Path createSecuredTempFile() {
        String fileName = "gio_swagger_" + UuidString.generateRandom() + "_" + System.currentTimeMillis();
        if (SystemUtils.IS_OS_UNIX) {
            return createPosixSecuredFile(fileName);
        } else {
            return createNonPosixSecuredFile(fileName);
        }
    }

    private Path createPosixSecuredFile(String fileName) {
        FileAttribute<Set<PosixFilePermission>> attr = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
        try {
            return Files.createTempFile(fileName, ".tmp", attr);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /*
     * Ignoring security-sensitive usage of publicly writable directories as:
     *   - file name is not predictable
     *   - secured permissions will not be set only if something goes wrong system wise in setNonPosixPermissions
     *
     * see https://sonarcloud.io/organizations/gravitee-io/rules?open=java%3AS5443&rule_key=java%3AS5443
     */
    @SuppressWarnings("java:S5443")
    private Path createNonPosixSecuredFile(String fileName) {
        try {
            Path path = Files.createTempFile(fileName, ".tmp");
            setNonPosixPermissions(path.toFile());
            return path;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void setNonPosixPermissions(File file) {
        if (!file.setReadable(true, true) || !file.setWritable(true, true) || !file.setExecutable(false)) {
            logger.warn("Unable to set permissions on file {}, using default permissions", file.getAbsolutePath());
        }
    }

    private void deleteTempFile(Path path) {
        try {
            Files.delete(path);
        } catch (IOException e) {
            logger.warn("Unable to delete temporary file {}", path);
        }
    }
}
