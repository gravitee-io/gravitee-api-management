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
package fixtures;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.apache.commons.io.IOUtils;

public final class ImageFixtures {

    public static final String NOT_AN_IMAGE = "data:text/html;base64,Y29udGVudA==";
    public static final String SVG_IMAGE = "data:image/svg+xml;base64,Y29udGVudA==";

    private ImageFixtures() {}

    public static String validPng() {
        try {
            return IOUtils.resourceToString("/images/valid_png.b64", StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A PNG with a grey and an alpha channel, which ImageIO decodes to a custom image type. */
    public static String greyAndAlphaPng() {
        var colorModel = new ComponentColorModel(
            ColorSpace.getInstance(ColorSpace.CS_GRAY),
            true,
            false,
            Transparency.TRANSLUCENT,
            DataBuffer.TYPE_BYTE
        );
        return pngDataUri(new BufferedImage(colorModel, colorModel.createCompatibleWritableRaster(20, 10), false, null));
    }

    /** A small PNG whose header declares the given dimensions. */
    public static String pngDeclaring(int width, int height) {
        byte[] png = png(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
        // The header chunk: type at offset 12, width at 16, height at 20, checksum of type and data at 29
        var buffer = ByteBuffer.wrap(png).putInt(16, width).putInt(20, height);
        var checksum = new CRC32();
        checksum.update(png, 12, 17);
        buffer.putInt(29, (int) checksum.getValue());
        return dataUri(png);
    }

    public static String withImages(String apiDefinition, String picture, String background) throws IOException {
        ObjectNode node = (ObjectNode) new ObjectMapper().readTree(apiDefinition);
        node.put("picture", picture);
        node.put("background", background);
        return node.toString();
    }

    private static String pngDataUri(BufferedImage image) {
        return dataUri(png(image));
    }

    private static byte[] png(BufferedImage image) {
        try {
            var output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String dataUri(byte[] png) {
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
    }
}
