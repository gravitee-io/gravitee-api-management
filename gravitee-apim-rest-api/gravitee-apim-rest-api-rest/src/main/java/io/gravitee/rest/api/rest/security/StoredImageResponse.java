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
package io.gravitee.rest.api.rest.security;

import io.gravitee.apim.core.theme.model.ThemeImageDataUri;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Serves an image whose bytes and media type were stored from user input, such as an application picture or a user avatar.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StoredImageResponse {

    public static final String CONTENT_SECURITY_POLICY = "default-src 'none'; frame-ancestors 'none'; sandbox";

    /**
     * Sets the content type of a stored image response. A raster image type is served inline under its canonical name;
     * any other type is served as a binary attachment, whatever the stored type claims.
     */
    public static Response.ResponseBuilder withContentType(Response.ResponseBuilder builder, String storedType) {
        // The security filter does not write its configured policy over one the response already has.
        builder.header("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        String rasterType = canonicalRasterType(storedType);
        if (rasterType == null) {
            return builder.type(MediaType.APPLICATION_OCTET_STREAM_TYPE).header(HttpHeaders.CONTENT_DISPOSITION, "attachment");
        }
        return builder.type(rasterType);
    }

    private static String canonicalRasterType(String storedType) {
        if (storedType == null) {
            return null;
        }
        int parameters = storedType.indexOf(';');
        return ThemeImageDataUri.canonicalMimeType((parameters < 0 ? storedType : storedType.substring(0, parameters)).trim());
    }
}
