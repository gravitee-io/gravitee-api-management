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

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class StoredImageResponseTest {

    @ParameterizedTest
    @CsvSource(
        {
            "image/png, image/png",
            "IMAGE/PNG, image/png",
            "image/png;charset=UTF-8, image/png",
            "' image/jpeg ', image/jpeg",
            "image/jpg, image/jpeg",
            "image/gif, image/gif",
            "image/webp, image/webp",
            "image/bmp, image/bmp",
            "image/tiff, image/tiff",
            "image/x-icon, image/vnd.microsoft.icon",
        }
    )
    void should_serve_a_raster_image_inline_with_its_canonical_type(String storedType, String expectedType) {
        Response response = StoredImageResponse.withContentType(Response.ok(new byte[] { 1 }), storedType).build();

        assertThat(response.getMediaType()).isEqualTo(MediaType.valueOf(expectedType));
        assertThat(response.getHeaderString(HttpHeaders.CONTENT_DISPOSITION)).isNull();
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo("default-src 'none'; frame-ancestors 'none'; sandbox");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "text/html", "image/svg+xml", "image/SVG+xml", "application/xml", "image/png+html", "not a media type" })
    void should_serve_any_other_type_as_a_binary_attachment(String storedType) {
        Response response = StoredImageResponse.withContentType(Response.ok(new byte[] { 1 }), storedType).build();

        assertThat(response.getMediaType()).isEqualTo(MediaType.APPLICATION_OCTET_STREAM_TYPE);
        assertThat(response.getHeaderString(HttpHeaders.CONTENT_DISPOSITION)).isEqualTo("attachment");
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo(StoredImageResponse.CONTENT_SECURITY_POLICY);
    }
}
