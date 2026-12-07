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
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/**
 * The gateway resolves the {@code {#secrets.get(...)}} references of a definition with the rights of whoever deployed it,
 * so a save may only add references to Gravitee's secret store that its user could read: with {@code ENVIRONMENT_SECRET[READ]},
 * in the environment of the definition, and to the secret of a credential only for the owner of that credential or an
 * admin. A reference whose path the gateway works out per request cannot be checked, so it needs the read permission on
 * every save, and an admin to add it. The path is checked both as SpEL reads it and as the gateway's own parser does,
 * since the gateway resolves what its parser reads whatever the text around it; a path of Gravitee's store that the
 * checks cannot read needs an admin.
 * <p>
 * Inside the expressions of a text, as {@link ExpressionRegions} delimits them, a definition may not use the
 * {@code #secrets} variable in any other way. A {@code get} call that is not a reference, which older versions accepted,
 * is kept where the definition already had it, unchanged; any other use is refused wherever it is. Text outside the
 * expressions is never evaluated, a plugin configuration that is one plain JSON document is checked key by key and value
 * by value, as its plugin reads it, and the places {@link DescriptivePaths} lists for the kind of definition checked are
 * only checked for references.
 * <p>
 * On an update, a reference or a text is kept at the same place with the same {@code enabled} state: a place is a JSON
 * pointer whose list elements go by unique id, else by name and rank among the elements of that name, and in which a
 * plugin configuration carries the plugin it configures.
 */
@DomainService
@RequiredArgsConstructor
public class SecretReferencePermissionDomainService {

    // Mirrors the gateway's RefFinder, which finds a reference anywhere in a string, plugin configurations included.
    private static final String SECRETS_GET_START = "{#secrets.get(";
    private static final Pattern SECRETS_GET = Pattern.compile("\\{#secrets\\.get\\(.*?\\)}", Pattern.DOTALL);
    // SpEL's tokenizer skips these characters between the tokens of an expression.
    private static final String SPEL_SPACE = "[ \\t\\r\\n\\x00]*";
    private static final Pattern SECRETS_VARIABLE = Pattern.compile("#" + SPEL_SPACE + "secrets(?![\\w$])");
    // At runtime, get only reports that the secrets service is missing, whereas the other members include the internal functions.
    private static final Pattern SECRETS_GET_CALL = Pattern.compile(
        "#" + SPEL_SPACE + "secrets" + SPEL_SPACE + "\\??\\." + SPEL_SPACE + "get" + SPEL_SPACE + "\\("
    );
    // HttpSecurityPlan evaluates a selection rule starting with # as one expression, without braces.
    private static final String SELECTION_RULE = "/selectionRule";
    private static final Set<String> PLUGIN_CONFIGURATIONS = Set.of("configuration", "sharedConfiguration", "sharedConfigurationOverride");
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
     * @param userId the user who saves, {@code null} for a system call, which skips the permission checks but not the
     *               check of how the definition uses {@code #secrets}
     */
    public void validate(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        @Nullable Object previous,
        Object definition
    ) {
        var texts = texts(definition);
        var storedTexts = texts(previous);
        refuseOtherSecretsUses(texts, storedTexts);
        var current = references(texts);
        var stored = references(storedTexts);
        var added = current
            .stream()
            .filter(reference -> !reference.isIn(stored))
            .map(Placed::value)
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
                .filter(Placed::enabled)
                .map(Placed::value)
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
                "Only an admin can add a reference to a secret that Gravitee stores when its path cannot be checked, " +
                    "as when it is worked out per request. " +
                    "Write it as {#secrets.get('/gravitee/{key}:value?envId=" +
                    environmentId +
                    "')}."
            );
        }
    }

    /**
     * What the reference a save adds needs as the gateway reads it, which may resolve a path SpEL does not see in the text.
     * A path the gateway works out per request cannot be checked when saving, so only an admin adds one.
     */
    private Need gatewayNeed(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        String expression,
        Set<String> checkedStorePaths
    ) {
        var reference = GatewaySecretRef.read(expression);
        return switch (reference.kind()) {
            case EL -> Need.ADMIN;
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

    private static void refuseOtherSecretsUses(List<Text> texts, List<Text> storedTexts) {
        Set<Placed> kept = null;
        for (var text : texts) {
            var use = text.formChecked() ? otherSecretsUse(text) : OtherSecretsUse.NONE;
            if (use == OtherSecretsUse.NONE) {
                continue;
            }
            if (use == OtherSecretsUse.GET_CALL) {
                if (kept == null) {
                    kept = storedTexts.stream().map(Text::placed).collect(Collectors.toSet());
                }
                if (text.placed().isIn(kept)) {
                    continue;
                }
            }
            throw new InvalidSecretReferenceException(
                "This definition uses #secrets at " +
                    (text.path().isEmpty() ? "/" : text.path()) +
                    " other than as a {#secrets.get(...)} reference, the only form the gateway resolves. " +
                    "Reference a secret with {#secrets.get(...)} only, written exactly so."
            );
        }
    }

    /**
     * The gateway evaluates a text of the definition, and a value its plugin parses out of a configuration, as it is. Only
     * the raw text of a configuration reaches a plugin with its JSON escapes decoded, so a text is checked both as it is
     * and decoded: a use that either form puts inside an expression counts.
     */
    private static OtherSecretsUse otherSecretsUse(Text text) {
        var asIs = otherSecretsUse(text.value(), text.bare());
        var decoded = unescaped(text.value());
        if (asIs == OtherSecretsUse.OTHER || decoded.equals(text.value())) {
            return asIs;
        }
        var whenDecoded = otherSecretsUse(decoded, text.bare());
        return asIs.compareTo(whenDecoded) >= 0 ? asIs : whenDecoded;
    }

    // Only the #secrets that opens a {#secrets.get(...)} reference is resolved at deploy time; any other the gateway
    // evaluates reaches its internal secret functions.
    private static OtherSecretsUse otherSecretsUse(String value, boolean bare) {
        if (value.indexOf('#') < 0) {
            return OtherSecretsUse.NONE;
        }
        var uses = SECRETS_VARIABLE.matcher(value);
        Set<Integer> openings = null;
        ExpressionRegions regions = null;
        var found = OtherSecretsUse.NONE;
        while (uses.find()) {
            if (openings == null) {
                openings = SECRETS_GET.matcher(value)
                    .results()
                    .map(reference -> reference.start() + 1)
                    .collect(Collectors.toSet());
                regions = bare ? ExpressionRegions.whole(value) : ExpressionRegions.of(value);
            }
            if (openings.contains(uses.start()) || !regions.covers(uses.start())) {
                continue;
            }
            if (!SECRETS_GET_CALL.matcher(value).region(uses.start(), value.length()).lookingAt()) {
                return OtherSecretsUse.OTHER;
            }
            found = OtherSecretsUse.GET_CALL;
        }
        return found;
    }

    // Decoded, so that a reference a plugin would only see once its configuration is parsed is checked too.
    private static Set<Placed> references(List<Text> texts) {
        return texts
            .stream()
            .filter(Text::referencesChecked)
            .flatMap(text -> {
                var decoded = unescaped(text.value());
                if (!decoded.contains(SECRETS_GET_START)) {
                    return Stream.empty();
                }
                return SECRETS_GET.matcher(decoded)
                    .results()
                    .map(reference -> new Placed(text.pointer(), reference.group(), text.enabled()));
            })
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
        var text = textOf(node);
        if (text.isPresent()) {
            collectEmbedded(text.get(), place, texts);
        } else if (node.isArray()) {
            var places = placesOf(node);
            for (var i = 0; i < node.size(); i++) {
                collect(node.get(i), place.element(places.get(i), i), texts);
            }
        } else {
            // The gateway ignores unknown fields of a plugin configuration, so an enabled field in one disables nothing.
            var enabled = place.model() ? place.enabled() && node.path("enabled").asBoolean(true) : place.enabled();
            var plugin = place.model() ? pluginOf(node) : Optional.<String>empty();
            node
                .properties()
                .forEach(field -> {
                    var configuration = place.model() && PLUGIN_CONFIGURATIONS.contains(field.getKey());
                    var fieldPlace = configuration && plugin.isPresent()
                        ? place.pluginConfiguration(plugin.get(), field.getKey(), enabled)
                        : place.field(field.getKey(), enabled);
                    if (!place.model()) {
                        // A plugin may read a key of JSON as text, as a header name for instance.
                        texts.add(new Text(field.getKey(), fieldPlace.key(), false, Checked.FORM_ONLY));
                    }
                    if (configuration) {
                        collectConfiguration(field.getValue(), fieldPlace, texts);
                    } else {
                        collect(field.getValue(), fieldPlace, texts);
                    }
                });
        }
    }

    private static Optional<String> textOf(JsonNode node) {
        if (node.isTextual()) {
            return Optional.of(node.textValue());
        }
        // A plugin configuration is a @JsonRawValue string, which valueToTree keeps unparsed.
        if (node instanceof POJONode pojo && pojo.getPojo() instanceof RawValue raw) {
            return Optional.of(String.valueOf(raw.rawValue()));
        }
        return Optional.empty();
    }

    /**
     * A plugin parses its configuration and evaluates each value on its own, so when the configuration is one plain JSON
     * document, its keys and values are checked as texts of their own. Its raw text is still searched for references,
     * as the gateway does before it parses the configuration.
     */
    private void collectConfiguration(JsonNode node, Place place, List<Text> texts) {
        var text = textOf(node);
        var document = text.flatMap(this::jsonDocument);
        if (document.isEmpty()) {
            collect(node, place, texts);
            return;
        }
        collect(document.get(), place.embedded(), texts);
        texts.add(new Text(text.get(), place, false, Checked.REFERENCES_ONLY));
    }

    // A step names its policy, and an endpoint, a resource, an entrypoint or a service the type of its plugin.
    private static Optional<String> pluginOf(JsonNode node) {
        var policy = node.path("policy");
        var plugin = policy.isTextual() ? policy : node.path("type");
        return plugin.isTextual() ? Optional.of(plugin.textValue()) : Optional.empty();
    }

    // Jackson stops at the end of the first JSON value, so the raw text is kept too, after the fields it parses into.
    private void collectEmbedded(String text, Place place, List<Text> texts) {
        embeddedJson(text).ifPresent(embedded -> collect(embedded, place.embedded(), texts));
        var bare = place.model() && place.path().endsWith(SELECTION_RULE);
        texts.add(new Text(text, place, bare, Checked.ALL));
    }

    // A plugin configuration is JSON held in a string, so its quotes reach this text escaped.
    private static String unescaped(String text) {
        if (text.indexOf('\\') < 0) {
            return text;
        }
        return JSON_UNICODE_ESCAPE.matcher(text.replace("\\\"", "\"")).replaceAll(escape ->
            Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(escape.group(1), 16)))
        );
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

    // Parsers may differ on a repeated key or on text after the document, so either leaves the text to be checked whole.
    private Optional<JsonNode> jsonDocument(String text) {
        try {
            var document = objectMapper
                .reader()
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .readTree(text.trim());
            return Optional.ofNullable(document).filter(JsonNode::isContainerNode);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    /**
     * A list element goes by its id where unique, else by its name and its rank among the elements placed by that name,
     * else by its index. Adding or removing an element of another name, or one of the same name after it, leaves its place
     * as it was; one of the same name before it changes its rank, so what it holds is checked again.
     * <p>
     * A field name is escaped as in a JSON pointer, so its {@code ~} is always followed by {@code 0} or {@code 1}: the
     * {@code ~[...]} of a list element, the {@code ~(...)} of a plugin and the {@code ~key} of a key cannot be spelled by one.
     */
    private static List<String> placesOf(JsonNode array) {
        var ids = new HashMap<String, Integer>();
        for (var element : array) {
            nonEmptyText(element, "id").ifPresent(id -> ids.merge(id, 1, Integer::sum));
        }
        var ranks = new HashMap<String, Integer>();
        var places = new ArrayList<String>(array.size());
        for (var index = 0; index < array.size(); index++) {
            var element = array.get(index);
            var id = nonEmptyText(element, "id").filter(value -> ids.get(value) == 1);
            var name = nonEmptyText(element, "name");
            if (id.isPresent()) {
                places.add("~[id=" + jsonPointerSegment(id.get()) + "]");
            } else if (name.isPresent()) {
                var rank = ranks.merge(name.get(), 1, Integer::sum) - 1;
                places.add("~[name=" + jsonPointerSegment(name.get()) + "#" + rank + "]");
            } else {
                places.add("~[" + index + "]");
            }
        }
        return places;
    }

    private static Optional<String> nonEmptyText(JsonNode element, String field) {
        var value = element.path(field);
        return value.isTextual() && !value.textValue().isEmpty() ? Optional.of(value.textValue()) : Optional.empty();
    }

    private static String jsonPointerSegment(String segment) {
        return segment.replace("~", "~0").replace("/", "~1");
    }

    /**
     * @param pointer where the text sits, as {@link Place} describes it, to match what the stored definition had there
     * @param path where the text sits, with list elements placed by index, to tell the user and to find descriptive places
     * @param descriptive whether the text sits in a place the gateway never evaluates
     * @param bare whether the gateway evaluates the whole text as one expression
     */
    private record Text(String value, String pointer, String path, boolean enabled, boolean descriptive, boolean bare, Checked checked) {
        Text(String value, Place place, boolean bare, Checked checked) {
            this(value, place.pointer(), place.path(), place.enabled(), place.descriptive(), bare, checked);
        }

        boolean formChecked() {
            return !descriptive && checked != Checked.REFERENCES_ONLY;
        }

        boolean referencesChecked() {
            return checked != Checked.FORM_ONLY;
        }

        Placed placed() {
            return new Placed(pointer, value, enabled);
        }
    }

    private enum Checked {
        ALL,
        /** The raw text of a configuration whose keys and values are checked on their own. */
        REFERENCES_ONLY,
        /** A key of JSON held in a text, whose raw text holds its references. */
        FORM_ONLY,
    }

    /**
     * @param pointer a JSON pointer whose list elements go as {@code placesOf} places them, and in which a plugin
     *                configuration carries the plugin it configures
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

        // The same text configures another plugin when the step or the endpoint holding it changes plugin.
        Place pluginConfiguration(String plugin, String name, boolean fieldEnabled) {
            var segment = jsonPointerSegment(name);
            return below(pointer + "/~(" + jsonPointerSegment(plugin) + ")/" + segment, path + "/" + segment, fieldEnabled);
        }

        Place embedded() {
            return new Place(pointer, path, enabled, false, descriptive, paths);
        }

        // Its own place, so that a key and the value it names never stand for one another.
        Place key() {
            return new Place(pointer + "/~key", path, enabled, model, descriptive, paths);
        }

        private Place below(String childPointer, String childPath, boolean childEnabled) {
            var childDescriptive = descriptive;
            if (model && !childDescriptive) {
                childDescriptive = paths.matches(childPath);
            }
            return new Place(childPointer, childPath, childEnabled, model, childDescriptive, paths);
        }
    }

    private record Placed(String pointer, String value, boolean enabled) {
        // The gateway evaluates nothing in a disabled step or flow, so disabling what the stored definition had needs no check.
        boolean isIn(Set<Placed> stored) {
            if (stored.contains(this)) {
                return true;
            }
            return !enabled && stored.contains(new Placed(pointer, value, true));
        }
    }

    private enum OtherSecretsUse {
        NONE,
        GET_CALL,
        OTHER,
    }

    private enum Need {
        NOTHING,
        SECRET_READ,
        ADMIN,
    }
}
