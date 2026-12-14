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

import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.theme.exception.ThemeImageInvalidException;
import io.gravitee.apim.core.theme.model.ThemeImageDataUri;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;

@Service
public class ValidateApplicationImagesDomainServiceImpl implements ValidateApplicationImagesDomainService {

    private static final Tika TIKA = new Tika();
    private static final long MAX_PIXELS = 50_000_000;
    private static final int MAX_DECODED_SIDE = 1_000;

    @Override
    public Result<Input> validateAndSanitize(Input input) {
        var errors = new ArrayList<Error>();
        validate("picture", input.picture()).ifPresent(errors::add);
        validate("background", input.background()).ifPresent(errors::add);
        return Result.ofBoth(input, errors);
    }

    private Optional<Error> validate(String field, String value) {
        if (StringUtils.isEmpty(value) || ThemeImageDataUri.isHttpUrl(value)) {
            return Optional.empty();
        }
        try {
            checkContent(field, ThemeImageDataUri.parse(field, value).bytes());
            return Optional.empty();
        } catch (ThemeImageInvalidException e) {
            return Optional.of(Error.severe("Invalid application %s: %s", field, e.getReason()));
        }
    }

    private static void checkContent(String field, byte[] bytes) {
        // The content decides: an image declared as another raster type, such as a JPEG named .png, displays fine
        var mimeType = ThemeImageDataUri.canonicalMimeType(StringUtils.substringBefore(TIKA.detect(bytes), ";"));
        // Only what a decoder can check is accepted, which leaves out icons and WebP images
        var readers = mimeType == null ? Collections.<ImageReader>emptyIterator() : ImageIO.getImageReadersByMIMEType(mimeType);
        if (!readers.hasNext()) {
            throw new ThemeImageInvalidException(field, "image content is not a supported image format");
        }
        decode(field, readers.next(), bytes);
    }

    private static void decode(String field, ImageReader reader, byte[] bytes) {
        try (var content = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(content);
            decodeSample(field, reader);
        } catch (ThemeImageInvalidException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Decoders also report malformed content with runtime exceptions
            throw new ThemeImageInvalidException(field, "image content cannot be decoded", e);
        } finally {
            reader.dispose();
        }
    }

    /** Reads every row but keeps a sample only, so that a small file cannot take a large amount of memory. */
    private static void decodeSample(String field, ImageReader reader) throws IOException {
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if ((long) width * height > MAX_PIXELS) {
            throw new ThemeImageInvalidException(field, "image dimensions are too large");
        }
        int step = subsamplingStep(width, height);
        var parameters = reader.getDefaultReadParam();
        parameters.setSourceSubsampling(step, step, 0, 0);
        reader.read(0, parameters);
    }

    static int subsamplingStep(int width, int height) {
        return Math.max(1, Math.max(width, height) / MAX_DECODED_SIDE);
    }
}
