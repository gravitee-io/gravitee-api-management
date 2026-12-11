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
package io.gravitee.rest.api.security.authentication;

import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;

/**
 * Basic authentication entry point that answers a user limit refusal with the 403 body of the API it protects.
 *
 * <p>Like Spring's default for {@code httpBasic()}, answers XHR calls with a bare 401 so browsers don't prompt for credentials.
 */
public class GraviteeBasicAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final GraviteeMapper MAPPER = new GraviteeMapper();
    private static final int FORBIDDEN = HttpServletResponse.SC_FORBIDDEN;
    private static final String X_REQUESTED_WITH = "X-Requested-With";
    private static final String XML_HTTP_REQUEST = "XMLHttpRequest";

    private final BasicAuthenticationEntryPoint basic = new BasicAuthenticationEntryPoint();
    private final Function<UserLimitReachedException, Object> errorBody;

    private GraviteeBasicAuthenticationEntryPoint(String realmName, Function<UserLimitReachedException, Object> errorBody) {
        basic.setRealmName(realmName);
        this.errorBody = errorBody;
    }

    public static GraviteeBasicAuthenticationEntryPoint managementV1(String realmName) {
        return new GraviteeBasicAuthenticationEntryPoint(realmName, e -> managementError("http_status", e));
    }

    public static GraviteeBasicAuthenticationEntryPoint managementV2(String realmName) {
        return new GraviteeBasicAuthenticationEntryPoint(realmName, e -> managementError("httpStatus", e));
    }

    public static GraviteeBasicAuthenticationEntryPoint portal(String realmName) {
        return new GraviteeBasicAuthenticationEntryPoint(realmName, e -> {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("status", String.valueOf(FORBIDDEN));
            error.put("code", "errors." + e.getTechnicalCode());
            error.put("message", e.getMessage());
            error.put("parameters", e.getParameters());
            return Map.of("errors", List.of(error));
        });
    }

    private static Map<String, Object> managementError(String statusField, UserLimitReachedException e) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", e.getMessage());
        error.put(statusField, FORBIDDEN);
        error.put("technicalCode", e.getTechnicalCode());
        error.put("parameters", e.getParameters());
        return error;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException)
        throws IOException {
        if (!(authException instanceof UserLimitAuthenticationException limit)) {
            if (XML_HTTP_REQUEST.equals(request.getHeader(X_REQUESTED_WITH))) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            } else {
                basic.commence(request, response, authException);
            }
            return;
        }
        response.setStatus(FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(MAPPER.writeValueAsString(errorBody.apply(limit.getReason())));
    }
}
