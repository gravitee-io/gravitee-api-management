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
package io.gravitee.rest.api.portal.rest.resource;

import io.gravitee.apim.core.portal.use_case.ResolvePortalUiUseCase.Entry;
import io.gravitee.apim.core.portal.use_case.ResolvePortalUiUseCase.Selection;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import java.util.Set;
import java.util.regex.Pattern;

/** Translates a normalized, deployment-relative UI path into one of the fixed Nginx destinations. */
record PortalUiRoute(Entry entry, Resource resource) {
    private static final Pattern SAFE_PATH = Pattern.compile("/[a-zA-Z0-9/_~.\\-:@+]*");
    private static final Set<String> BYPASS = Set.of("_portal-internal", "portal", "static-classic", "static-next", "assets", "icons");

    enum Resource {
        INDEX("index.html"),
        CONFIG("config.json"),
        SWAGGER_CALLBACK("oauth2-redirect.html"),
        BUILD("build.json");

        private final String filename;

        Resource(String filename) {
            this.filename = filename;
        }
    }

    static PortalUiRoute parse(String path) {
        if (
            path == null ||
            !SAFE_PATH.matcher(path).matches() ||
            path.contains("//") ||
            path.contains("/../") ||
            path.contains("/./") ||
            path.endsWith("/.") ||
            path.endsWith("/..")
        ) {
            throw new BadRequestException();
        }
        var entry = switch (firstSegment(path)) {
            case "next" -> Entry.NEXT;
            case "classic" -> Entry.CLASSIC;
            default -> Entry.ROOT;
        };
        var relative = switch (entry) {
            case ROOT -> path;
            case NEXT -> path.substring("/next".length());
            case CLASSIC -> path.substring("/classic".length());
        };
        var resource = switch (relative) {
            case "/assets/config.json" -> Resource.CONFIG;
            case "/oauth2-redirect.html" -> Resource.SWAGGER_CALLBACK;
            case "/build.json" -> Resource.BUILD;
            case "", "/", "/index.html" -> Resource.INDEX;
            default -> {
                if (
                    BYPASS.contains(firstSegment(relative)) ||
                    relative.contains("/.") ||
                    relative.lastIndexOf('.') > relative.lastIndexOf('/')
                ) {
                    throw new NotFoundException();
                }
                yield Resource.INDEX;
            }
        };
        return new PortalUiRoute(entry, resource);
    }

    private static String firstSegment(String path) {
        int slash = path.indexOf('/', 1);
        return path.substring(1, slash < 0 ? path.length() : slash);
    }

    String destination(Selection selection) {
        var folder = switch (selection) {
            case CLASSIC -> "classic";
            case NEXT -> entry == Entry.NEXT && resource == Resource.INDEX ? "next/prefixed" : "next";
            case DEPLOYMENT_DEFAULT -> "default";
            case UNAVAILABLE -> throw new NotFoundException();
        };
        return "/_portal-internal/" + folder + "/" + resource.filename;
    }
}
