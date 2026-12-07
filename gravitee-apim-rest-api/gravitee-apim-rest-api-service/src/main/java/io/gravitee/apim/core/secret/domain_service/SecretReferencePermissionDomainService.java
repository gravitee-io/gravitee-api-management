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
package io.gravitee.apim.core.secret.domain_service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.POJONode;
import com.fasterxml.jackson.databind.util.RawValue;
import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.credential.crud_service.CredentialCrudService;
import io.gravitee.apim.core.credential.exception.InvalidCredentialException;
import io.gravitee.apim.core.credential.model.SecretReference;
import io.gravitee.apim.core.credential.service_provider.SecretExpressionParser;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.secret.exception.InvalidSecretReferenceException;
import io.gravitee.apim.core.secret.exception.SecretReferenceNotAllowedException;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;

/**
 * The gateway resolves the {@code {#secrets.get(...)}} references of a definition with the rights of whoever deployed it,
 * so a save may only add references to Gravitee's secret store that its user could read: with {@code ENVIRONMENT_SECRET[READ]},
 * in the environment of the definition, and to the secret of a credential only for the owner of that credential or an
 * admin. A reference whose path the gateway works out per request can name any secret, so it needs the read permission too,
 * unless the text the path starts with already names another provider. The path is checked both as SpEL reads it and as
 * the gateway's own parser does, since the gateway resolves what its parser reads whatever the text around it; a path of
 * Gravitee's store that the checks cannot read needs an admin.
 * A definition may not use the {@code #secrets} variable in any other way, except in the places {@link DescriptivePaths}
 * lists for the kind of definition checked, names and descriptions that the gateway never evaluates, which are only
 * checked for references. A static reference the definition already had
 * at the same place with the same {@code enabled} state is kept whoever saves it; list elements are placed by id or name
 * where unique. A per-request reference to Gravitee's store needs the read permission on every save, because the saver
 * can edit the flows or the endpoint around it to make it resolve another secret.
 */
@DomainService
@RequiredArgsConstructor
public class SecretReferencePermissionDomainService {

    // Mirrors the gateway's RefFinder, which finds a reference anywhere in a string, plugin configurations included.
    private static final Pattern SECRETS_GET = Pattern.compile("\\{#secrets\\.get\\(.*?\\)}", Pattern.DOTALL);
    // SpEL's tokenizer skips these characters between # and a variable name, and the gateway's EL takes {( and { # for {#.
    private static final Pattern SECRETS_VARIABLE = Pattern.compile("#[ \\t\\r\\n\\x00]*secrets(?![\\w$])");
    private static final Pattern PLAIN_PROVIDER = Pattern.compile("[\\w-]+");
    // A plugin configuration is JSON, so the gateway decodes an escape such as \\u0023 into # before it evaluates the expression.
    private static final Pattern JSON_UNICODE_ESCAPE = Pattern.compile("\\\\u([0-9a-fA-F]{4})");
    private static final Pattern GATEWAY_TRIMMED = Pattern.compile("(^[ ']+)|([ ']+$)");
    private static final String SECRET_SCHEME = "secret://";

    private final SecretExpressionParser expressionParser;
    private final PermissionDomainService permissionDomainService;
    private final CredentialCrudService credentialCrudService;
    private final ObjectMapper objectMapper;

    /**
     * @param previous the definition the save replaces, {@code null} on create
     * @param userId the user who saves, {@code null} for a system call, which skips the permission checks
     */
    public void validate(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        @Nullable Object previous,
        Object definition
    ) {
        var texts = texts(definition);
        texts
            .stream()
            .filter(text -> !text.descriptive() && usesSecretsOtherwise(text.value()))
            .findFirst()
            .ifPresent(text -> {
                throw new InvalidSecretReferenceException(
                    "This definition uses #secrets at " +
                        (text.path().isEmpty() ? "/" : text.path()) +
                        " other than as a {#secrets.get(...)} reference, the only form the gateway resolves. " +
                        "Reference a secret with {#secrets.get(...)} only, written exactly so."
                );
            });
        var current = references(texts);
        var stored = references(texts(previous));
        var added = current
            .stream()
            .filter(reference -> !stored.contains(reference) && !stored.contains(reference.enabledAgain()))
            .map(Reference::expression)
            .collect(Collectors.toCollection(TreeSet::new));
        var needsSecretRead = false;
        var needsAdmin = false;
        var checkedStorePaths = new HashSet<String>();
        for (String expression : added) {
            var path = pathUnlessDynamic(expression);
            if (path.isEmpty()) {
                needsSecretRead |= isDynamicStoreReference(expression);
            } else {
                var storeReference = asStoreReference(path.get());
                if (storeReference.isPresent()) {
                    needsSecretRead = true;
                    validateStoreReference(organizationId, environmentId, userId, parseStoreReference(storeReference.get()));
                    checkedStorePaths.add(storeReference.get());
                }
            }
            var gatewayNeed = gatewayNeed(organizationId, environmentId, userId, expression, checkedStorePaths);
            needsSecretRead |= gatewayNeed != Need.NOTHING;
            needsAdmin |= gatewayNeed == Need.ADMIN;
        }
        if (!needsSecretRead) {
            needsSecretRead = current
                .stream()
                .filter(Reference::enabled)
                .map(Reference::expression)
                .distinct()
                .anyMatch(this::isDynamicStoreReference);
        }
        if (userId == null) {
            return;
        }
        if (needsSecretRead && !canReadSecrets(organizationId, environmentId, userId)) {
            throw new SecretReferenceNotAllowedException(
                "This definition references secrets that Gravitee stores, so saving it needs the secret read permission."
            );
        }
        if (needsAdmin && !permissionDomainService.isAdmin(organizationId, environmentId, userId)) {
            throw new SecretReferenceNotAllowedException(
                "Only an admin can save a reference to a secret that Gravitee stores when its path cannot be checked. " +
                    "Write it as {#secrets.get('/gravitee/{key}:value?envId=" +
                    environmentId +
                    "')}."
            );
        }
    }

    /** What the reference needs as the gateway reads it, which may resolve a path SpEL does not see in the text. */
    private Need gatewayNeed(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        String expression,
        Set<String> checkedStorePaths
    ) {
        var reference = GatewaySecretRef.read(expression);
        return switch (reference.kind()) {
            case EL -> Need.SECRET_READ;
            case NAME -> asStoreReference(reference.spec()).isPresent() ? Need.SECRET_READ : Need.NOTHING;
            case URI -> reference
                .path()
                .flatMap(SecretReferencePermissionDomainService::asStoreReference)
                .map(path -> storePathNeed(organizationId, environmentId, userId, path, checkedStorePaths))
                .orElse(Need.NOTHING);
            // The gateway resolves nothing then, unless its parser and this copy of it part ways: only an admin saves that.
            case UNREADABLE -> reference.spec() != null && asStoreReference(reference.spec()).isEmpty() ? Need.NOTHING : Need.ADMIN;
        };
    }

    private Need storePathNeed(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        String path,
        Set<String> checkedStorePaths
    ) {
        if (!checkedStorePaths.add(path)) {
            return Need.SECRET_READ;
        }
        SecretReference reference;
        try {
            reference = SecretReference.parse(path, path);
        } catch (InvalidCredentialException e) {
            return Need.ADMIN;
        }
        validateStoreReference(organizationId, environmentId, userId, reference);
        return Need.SECRET_READ;
    }

    private static SecretReference parseStoreReference(String path) {
        try {
            return SecretReference.parse(path, path);
        } catch (InvalidCredentialException e) {
            throw new InvalidSecretReferenceException(e.getMessage());
        }
    }

    // The owner rule comes first, so that no other part of the path decides whether it applies.
    private void validateStoreReference(String organizationId, String environmentId, @Nullable String userId, SecretReference reference) {
        reference.credentialId().ifPresent(credentialId -> requireCredentialOwner(organizationId, environmentId, userId, credentialId));
        if (!environmentId.equals(reference.graviteeEnvironmentId())) {
            throw new InvalidSecretReferenceException(
                "The secret reference " +
                    reference.reference() +
                    " must name the environment of this definition, as ?envId=" +
                    environmentId +
                    "."
            );
        }
    }

    private void requireCredentialOwner(String organizationId, String environmentId, @Nullable String userId, String credentialId) {
        var credential = credentialCrudService
            .findById(organizationId, environmentId, credentialId)
            .orElseThrow(() ->
                new InvalidSecretReferenceException("The secret reference names credential [" + credentialId + "], which does not exist.")
            );
        if (
            userId != null &&
            !userId.equals(credential.ownerId()) &&
            !permissionDomainService.isAdmin(organizationId, environmentId, userId)
        ) {
            throw new SecretReferenceNotAllowedException(
                "Only the owner of credential [" + credentialId + "] or an admin can reference its secrets in a definition."
            );
        }
    }

    private boolean canReadSecrets(String organizationId, String environmentId, String userId) {
        return permissionDomainService.hasPermission(
            organizationId,
            userId,
            RolePermission.ENVIRONMENT_SECRET,
            environmentId,
            RolePermissionAction.READ
        );
    }

    /**
     * The gateway strips the spaces and quotes around a path, drops its first character and trims the provider name, so
     * a path only escapes these checks when the provider it names that way is clearly another one.
     *
     * @return the path as a reference to Gravitee's store, empty for a path of another provider
     */
    private static Optional<String> asStoreReference(String path) {
        var trimmed = GATEWAY_TRIMMED.matcher(path).replaceAll("").trim();
        var schemeLess = trimmed.startsWith(SECRET_SCHEME)
            ? trimmed.substring(SECRET_SCHEME.length())
            : trimmed.substring(Math.min(1, trimmed.length()));
        var providerEnd = schemeLess.indexOf('/');
        var provider = providerEnd < 0 ? "" : schemeLess.substring(0, providerEnd).trim();
        if (!provider.isEmpty() && !provider.equalsIgnoreCase(SecretReference.GRAVITEE_PROVIDER)) {
            return Optional.empty();
        }
        return Optional.of("/" + SecretReference.GRAVITEE_PROVIDER + "/" + schemeLess.substring(providerEnd + 1).trim());
    }

    // A fixed start that names another provider stays that provider whatever the request adds after it.
    private boolean isDynamicStoreReference(String expression) {
        var reference = GatewaySecretRef.read(expression);
        if (reference.kind() == GatewaySecretRef.Kind.EL) {
            return true;
        }
        if (namesAnotherProvider(reference) || pathUnlessDynamic(expression).isPresent()) {
            return false;
        }
        var prefix = expressionParser.pathPrefix(expression);
        return prefix.isEmpty() || asStoreReference(prefix.get()).isPresent();
    }

    /**
     * Whether the gateway reads a path of another provider, which it resolves at deploy time from that provider or not at
     * all, whatever SpEL makes of the text. A name says nothing of its provider, so it does not count.
     */
    private static boolean namesAnotherProvider(GatewaySecretRef reference) {
        var spec = reference.spec();
        if (reference.kind() == GatewaySecretRef.Kind.EL || reference.kind() == GatewaySecretRef.Kind.NAME || spec == null) {
            return false;
        }
        var providerEnd = spec.indexOf('/', 1);
        if (!spec.startsWith("/") || providerEnd < 0) {
            return false;
        }
        var provider = spec.substring(1, providerEnd).trim();
        return PLAIN_PROVIDER.matcher(provider).matches() && !provider.equalsIgnoreCase(SecretReference.GRAVITEE_PROVIDER);
    }

    private Optional<String> pathUnlessDynamic(String expression) {
        try {
            return expressionParser.literalPath(expression, expression);
        } catch (InvalidCredentialException e) {
            return Optional.empty();
        }
    }

    // Only the #secrets that opens a {#secrets.get(...)} reference is resolved at deploy time; any other reaches the
    // gateway's internal secret functions or text the gateway reads otherwise.
    private static boolean usesSecretsOtherwise(String text) {
        var openings = SECRETS_GET.matcher(text)
            .results()
            .map(reference -> reference.start() + 1)
            .collect(Collectors.toSet());
        return SECRETS_VARIABLE.matcher(text)
            .results()
            .anyMatch(use -> !openings.contains(use.start()));
    }

    private static Set<Reference> references(List<Text> texts) {
        return texts
            .stream()
            .flatMap(text ->
                SECRETS_GET.matcher(text.value())
                    .results()
                    .map(reference -> new Reference(text.pointer(), reference.group(), text.enabled()))
            )
            .collect(Collectors.toSet());
    }

    private List<Text> texts(@Nullable Object definition) {
        var texts = new ArrayList<Text>();
        if (definition != null) {
            collect(objectMapper.valueToTree(definition), new Place("", "", true, true, false, DescriptivePaths.of(definition)), texts);
        }
        return texts;
    }

    private void collect(JsonNode node, Place place, List<Text> texts) {
        if (node.isTextual()) {
            collectEmbedded(node.textValue(), place, texts);
        } else if (node instanceof POJONode pojo && pojo.getPojo() instanceof RawValue raw) {
            // A plugin configuration is a @JsonRawValue string, which valueToTree keeps unparsed.
            collectEmbedded(String.valueOf(raw.rawValue()), place, texts);
        } else if (node.isArray()) {
            var places = placesOf(node);
            for (var i = 0; i < node.size(); i++) {
                collect(node.get(i), place.element(places.get(i), i), texts);
            }
        } else {
            // The gateway ignores unknown fields of a plugin configuration, so an enabled field in one disables nothing.
            var enabled = place.model() ? place.enabled() && node.path("enabled").asBoolean(true) : place.enabled();
            node.properties().forEach(field -> collect(field.getValue(), place.field(field.getKey(), enabled), texts));
        }
    }

    // Jackson stops at the end of the first JSON value, so the raw text is kept too, after the fields it parses into.
    private void collectEmbedded(String text, Place place, List<Text> texts) {
        embeddedJson(text).ifPresent(embedded -> collect(embedded, place.embedded(), texts));
        // A plugin configuration is JSON held in a string, so its quotes reach this text escaped.
        var unescaped = JSON_UNICODE_ESCAPE.matcher(text.replace("\\\"", "\"")).replaceAll(escape ->
            Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(escape.group(1), 16)))
        );
        texts.add(new Text(unescaped, place.pointer(), place.path(), place.enabled(), place.descriptive()));
    }

    private Optional<JsonNode> embeddedJson(String text) {
        var trimmed = text.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(objectMapper.readTree(trimmed)).filter(JsonNode::isContainerNode);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    private static List<String> placesOf(JsonNode array) {
        return IntStream.range(0, array.size())
            .mapToObj(index ->
                uniqueValue(array, index, "id")
                    .map(id -> "id:" + id)
                    .or(() -> uniqueValue(array, index, "name").map(name -> "name:" + name))
                    .orElse(String.valueOf(index))
            )
            .toList();
    }

    private static Optional<String> uniqueValue(JsonNode array, int index, String field) {
        var value = array.get(index).path(field);
        if (!value.isTextual() || value.textValue().isEmpty()) {
            return Optional.empty();
        }
        var count = 0;
        for (var element : array) {
            if (value.equals(element.path(field))) {
                count++;
            }
        }
        return count == 1 ? Optional.of(jsonPointerSegment(value.textValue())) : Optional.empty();
    }

    private static String jsonPointerSegment(String segment) {
        return segment.replace("~", "~0").replace("/", "~1");
    }

    /**
     * @param pointer where the text sits, with list elements placed by id or name, to match a stored reference
     * @param path where the text sits, with list elements placed by index, to tell the user and to find descriptive places
     * @param descriptive whether the text sits in a place the gateway never evaluates
     */
    private record Text(String value, String pointer, String path, boolean enabled, boolean descriptive) {}

    /**
     * @param model whether the node belongs to the definition model rather than to JSON parsed out of one of its strings
     * @param descriptive whether the node sits in a place the gateway never evaluates, which holds for all below it
     */
    private record Place(String pointer, String path, boolean enabled, boolean model, boolean descriptive, DescriptivePaths paths) {
        Place element(String place, int index) {
            return below(pointer + "/" + place, path + "/" + index, enabled);
        }

        Place field(String name, boolean fieldEnabled) {
            var segment = jsonPointerSegment(name);
            return below(pointer + "/" + segment, path + "/" + segment, fieldEnabled);
        }

        Place embedded() {
            return new Place(pointer, path, enabled, false, descriptive, paths);
        }

        private Place below(String childPointer, String childPath, boolean childEnabled) {
            var childDescriptive = descriptive || (model && paths.matches(childPath));
            return new Place(childPointer, childPath, childEnabled, model, childDescriptive, paths);
        }
    }

    private record Reference(String pointer, String expression, boolean enabled) {
        // The gateway does not resolve a reference in a disabled step or flow, so disabling a stored one needs no check.
        Reference enabledAgain() {
            return enabled ? this : new Reference(pointer, expression, true);
        }
    }

    private enum Need {
        NOTHING,
        SECRET_READ,
        ADMIN,
    }
}
