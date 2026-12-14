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
package io.gravitee.apim.infra.domain_service.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.validation.Validator;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ValidateApplicationImagesDomainServiceImplTest {

    private static final short BITS_PER_SAMPLE_TAG = 258;
    private static final int ICON_HEADERS_SIZE = 22;
    private static final String WEBP = "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA";

    private final ValidateApplicationImagesDomainService cut = new ValidateApplicationImagesDomainServiceImpl();

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "https://example.test/picture.png", "http://example.test/picture.png" })
    void should_accept_absent_images_and_http_urls(String value) {
        assertThat(severeErrors(value, value)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(
        { "png,image/png", "png,IMAGE/PNG", "jpeg,image/jpeg", "jpeg,image/jpg", "gif,image/gif", "bmp,image/bmp", "tiff,image/tiff" }
    )
    void should_accept_raster_images(String format, String mimeType) throws IOException {
        var value = dataUri(mimeType, imageBytes(format, 300, 200));

        assertThat(severeErrors(value, value)).isEmpty();
    }

    @Test
    void should_accept_a_raster_image_declared_as_another_raster_type() throws IOException {
        var value = IOUtils.resourceToString("/images/4086_jpeg.b64", StandardCharsets.UTF_8);

        assertThat(severeErrors(value, value)).isEmpty();
    }

    @Test
    void should_refuse_icon_and_webp_images() throws IOException {
        var icon = dataUri("image/x-icon", icon(imageBytes("png", 16, 16)));
        var webp = "data:image/webp;base64," + WEBP;

        assertThat(severeErrors(icon, webp)).containsExactly(
            "Invalid application picture: image content is not a supported image format",
            "Invalid application background: image content is not a supported image format"
        );
    }

    @ParameterizedTest
    @CsvSource({ "1, 1, 1", "1000, 1000, 1", "1999, 10, 1", "4000, 10, 4", "10, 5000, 5", "7071, 7071, 7" })
    void should_decode_one_pixel_out_of_step_along_each_side(int width, int height, int step) {
        assertThat(ValidateApplicationImagesDomainServiceImpl.subsamplingStep(width, height)).isEqualTo(step);
    }

    @Test
    void should_accept_an_image_wider_than_the_decoded_sample() throws IOException {
        var value = dataUri("image/png", imageBytes("png", 4000, 10));

        assertThat(severeErrors(value, null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "image/svg+xml", "image/SVG+xml", "text/html", "application/pdf" })
    void should_refuse_other_media_types_and_name_the_field(String mimeType) {
        var value = dataUri(mimeType, "content".getBytes(StandardCharsets.UTF_8));

        assertThat(severeErrors(value, null)).containsExactly("Invalid application picture: unsupported image media type");
        assertThat(severeErrors(null, value)).containsExactly("Invalid application background: unsupported image media type");
    }

    @Test
    void should_report_both_images() {
        var value = dataUri("text/plain", "content".getBytes(StandardCharsets.UTF_8));

        assertThat(severeErrors(value, value)).containsExactly(
            "Invalid application picture: unsupported image media type",
            "Invalid application background: unsupported image media type"
        );
    }

    @Test
    void should_refuse_content_that_is_not_an_image() {
        var value = dataUri("image/png", "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes(StandardCharsets.UTF_8));

        assertThat(severeErrors(value, null)).containsExactly("Invalid application picture: image content is not a supported image format");
    }

    @ParameterizedTest
    @ValueSource(strings = { "png", "gif", "jpeg" })
    void should_refuse_an_image_that_cannot_be_decoded(String format) throws IOException {
        var truncated = Arrays.copyOf(imageBytes(format, 300, 200), 32);

        assertThat(severeErrors(dataUri("image/" + format, truncated), null)).containsExactly(
            "Invalid application picture: image content cannot be decoded"
        );
    }

    @Test
    void should_refuse_an_image_whose_pixel_data_the_decoder_cannot_handle() throws IOException {
        var value = dataUri("image/tiff", withTiffBitsPerSample(imageBytes("tiff", 2, 2), 32));

        assertThat(severeErrors(value, null)).containsExactly("Invalid application picture: image content cannot be decoded");
    }

    @Test
    void should_refuse_an_image_with_too_many_pixels() throws IOException {
        var value = dataUri("image/png", withPngDimensions(imageBytes("png", 1, 1), 100_000, 100_000));

        assertThat(severeErrors(value, null)).containsExactly("Invalid application picture: image dimensions are too large");
    }

    @Test
    void should_refuse_a_value_that_is_neither_a_data_uri_nor_an_http_url() {
        assertThat(severeErrors("picture.png", null)).containsExactly(
            "Invalid application picture: expected a base64 image data URI or an absolute HTTP(S) URL"
        );
    }

    private List<String> severeErrors(String picture, String background) {
        return cut
            .validateAndSanitize(new ValidateApplicationImagesDomainService.Input(picture, background))
            .severe()
            .orElse(List.of())
            .stream()
            .map(Validator.Error::getMessage)
            .toList();
    }

    private static byte[] imageBytes(String format, int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, output)).isTrue();
        return output.toByteArray();
    }

    private static byte[] withPngDimensions(byte[] png, int width, int height) {
        // The header chunk: type at offset 12, width at 16, height at 20, checksum of type and data at 29
        var buffer = ByteBuffer.wrap(png).putInt(16, width).putInt(20, height);
        var checksum = new CRC32();
        checksum.update(png, 12, 17);
        buffer.putInt(29, (int) checksum.getValue());
        return png;
    }

    /** Sets the first channel of a TIFF to the given bit depth, which its decoder fails on with a runtime exception. */
    private static byte[] withTiffBitsPerSample(byte[] tiff, int bits) {
        var buffer = ByteBuffer.wrap(tiff).order(tiff[0] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = buffer.getInt(4);
        for (int entry = 0; entry < buffer.getShort(directory); entry++) {
            int at = directory + 2 + 12 * entry;
            if (buffer.getShort(at) == BITS_PER_SAMPLE_TAG) {
                buffer.putShort(buffer.getInt(at + 8), (short) bits);
                return tiff;
            }
        }
        throw new IllegalStateException("No bits per sample tag in the TIFF");
    }

    /** An icon file with one entry holding the given image. */
    private static byte[] icon(byte[] image) {
        return ByteBuffer.allocate(ICON_HEADERS_SIZE + image.length)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putShort((short) 0)
            .putShort((short) 1)
            .putShort((short) 1)
            .put((byte) 16)
            .put((byte) 16)
            .put((byte) 0)
            .put((byte) 0)
            .putShort((short) 1)
            .putShort((short) 32)
            .putInt(image.length)
            .putInt(ICON_HEADERS_SIZE)
            .put(image)
            .array();
    }

    private static String dataUri(String mimeType, byte[] content) {
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(content);
    }
}
