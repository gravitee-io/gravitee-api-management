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
package io.gravitee.definition.model.v4.listener.http;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.gravitee.definition.model.Cors;
import io.gravitee.definition.model.PathMapping;
import io.gravitee.definition.model.RequestValidation;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@Getter
@Setter
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
@Schema(name = "HttpListenerV4")
@SuperBuilder(toBuilder = true)
public class HttpListener extends Listener {

    @NotEmpty
    @NotNull
    private List<Path> paths;

    @JsonDeserialize(as = LinkedHashSet.class)
    private Set<String> pathMappings;

    /**
     * Compiled from {@link #pathMappings}. Excluded from equality: {@link Pattern} has no value equality,
     * so two listeners with the same templates would otherwise compare unequal.
     */
    @JsonIgnore
    @EqualsAndHashCode.Exclude
    private Map<String, Pattern> pathMappingsPattern;

    private Cors cors;

    private RequestValidation requestValidation;

    public HttpListener() {
        super(ListenerType.HTTP);
    }

    protected HttpListener(HttpListenerBuilder<?, ?> b) {
        super(ListenerType.HTTP, b);
        this.paths = b.paths;
        this.pathMappings = b.pathMappings;
        // Keep a pattern map the caller supplied. Otherwise compile from the templates, but do not fail
        // the build: an uncompilable template is reported later as InvalidPathMappingsException.
        this.pathMappingsPattern = b.pathMappingsPattern != null ? b.pathMappingsPattern : compilablePatterns(b.pathMappings);
        this.cors = b.cors;
        this.requestValidation = b.requestValidation;
    }

    public void setPathMappings(final Set<String> pathMappings) {
        this.pathMappings = pathMappings;
        // Drop the compiled patterns together with the templates. The gateway matches
        // pathMappingsPattern, so leaving it set would keep mapping after a clear.
        setPathMappingsPattern(pathMappings == null ? null : PathMapping.patternsOf(pathMappings));
    }

    private static Map<String, Pattern> compilablePatterns(final Set<String> pathMappings) {
        if (pathMappings == null) {
            return null;
        }
        try {
            return PathMapping.patternsOf(pathMappings);
        } catch (PatternSyntaxException e) {
            return null;
        }
    }
}
