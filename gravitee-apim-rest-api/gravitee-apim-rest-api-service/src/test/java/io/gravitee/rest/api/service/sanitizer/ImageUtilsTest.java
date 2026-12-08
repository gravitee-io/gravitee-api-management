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
package io.gravitee.rest.api.service.sanitizer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fixtures.ImageFixtures;
import io.gravitee.rest.api.exception.InvalidImageException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.apache.commons.io.IOUtils;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@RunWith(MockitoJUnitRunner.class)
public class ImageUtilsTest {

    @Test(expected = InvalidImageException.class)
    public void shouldNotVerify_svgFormat() throws InvalidImageException {
        ImageUtils.verify(
            "data:image/SVG+xml;base64,PHNWZw0KdmVyc2lvbj0iMS4xIiBiYXNlUHJvZmlsZT0iZnVsbCIgeG1sbnM9Imh0dHA6Ly93d3cudzMub3JnLzIwMDAvc3ZnIj4NCiAgIDxyZWN0IHdpZHRoPSIzMDAiIGhlaWdodD0iMTAwIiBzdHlsZT0iZmlsbDpyZ2IoMCwwLDI1NSk7c3Ryb2tlLXdpZHRoOjM7c3Ryb2tlOnJnYigwLDAsMCkiIC8+DQogICA8c2NyaXB0PmFsZXJ0KDEpPC9zY3JpcHQ+DQo8L3NWZz4="
        );
    }

    @Test(expected = InvalidImageException.class)
    public void shouldNotVerify_invalidBase64Format() throws InvalidImageException {
        ImageUtils.verify("data:image/SVG+xml;base64,invalid_base64");
    }

    @Test
    public void shouldVerify_pngFormat() throws InvalidImageException, IOException, ClassNotFoundException {
        InputStream inputStream = this.getClass().getResourceAsStream("/images/valid_png.b64");
        String picture = IOUtils.toString(inputStream, StandardCharsets.UTF_8);
        ImageUtils.verify(picture);
    }

    @Test
    public void shouldVerify_jpegFormat_issue4086() throws InvalidImageException, IOException {
        InputStream inputStream = this.getClass().getResourceAsStream("/images/4086_jpeg.b64");
        String picture = IOUtils.toString(inputStream, StandardCharsets.UTF_8);
        ImageUtils.verify(picture);
    }

    @Test
    public void should_verify_and_rescale_an_image_that_decodes_to_a_custom_type() {
        assertThatNoException().isThrownBy(() -> ImageUtils.verify(ImageFixtures.greyAndAlphaPng()));
        assertThatNoException().isThrownBy(() -> ImageUtils.verifyAndRescale(ImageFixtures.greyAndAlphaPng()));
    }

    @Test
    public void should_refuse_an_image_with_too_many_pixels() {
        var picture = ImageFixtures.pngDeclaring(50_000, 50_000);

        assertThat(assertThrows(InvalidImageException.class, () -> ImageUtils.verify(picture))).hasMessage(
            "Image dimensions are too large"
        );
    }
}
