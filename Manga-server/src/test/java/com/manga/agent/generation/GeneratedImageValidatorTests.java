package com.manga.agent.generation;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 验证平台共享图片大小、格式与像素边界校验规则在多入口保持一致。 */
class GeneratedImageValidatorTests {
    private static final int MAX_BYTES = 1024 * 1024;

    @Test
    void acceptsValidPngBytesAndBase64() throws Exception {
        byte[] png = encodeImage(8, 8, "png");
        String base64 = Base64.getEncoder().encodeToString(png);

        assertThat(GeneratedImageValidator.validatePng(png, MAX_BYTES)).isEqualTo(png);
        assertThat(GeneratedImageValidator.decodePngBase64(base64, MAX_BYTES)).isEqualTo(png);
    }

    @Test
    void enforcesConsistentDimensionFormatAndSizeBounds() throws Exception {
        byte[] jpeg = encodeImage(8, 8, "jpg");
        assertThatThrownBy(() -> GeneratedImageValidator.validatePng(jpeg, MAX_BYTES))
                .isInstanceOf(GenerationException.class)
                .extracting(ex -> ((GenerationException) ex).error())
                .isEqualTo(GenerationError.PROTOCOL);

        var decodedJpeg = GeneratedImageValidator.decode(jpeg, MAX_BYTES, Set.of("png", "jpeg", "jpg"));
        try {
            assertThat(decodedJpeg.format()).isEqualTo("jpeg");
            assertThat(decodedJpeg.image().getWidth()).isEqualTo(8);
        } finally {
            decodedJpeg.image().flush();
        }

        // 单边超过平台统一上限（4096）时，PNG 校验入口与多格式解码入口一致拒绝
        byte[] oversizePng = encodeImage(GeneratedImageValidator.MAX_DIMENSION + 1, 1, "png");
        assertThatThrownBy(() -> GeneratedImageValidator.validatePng(oversizePng, MAX_BYTES))
                .isInstanceOf(GenerationException.class)
                .extracting(ex -> ((GenerationException) ex).error())
                .isEqualTo(GenerationError.PROTOCOL);
        assertThatThrownBy(() -> GeneratedImageValidator.decode(oversizePng, MAX_BYTES, Set.of("png", "jpeg", "jpg")))
                .isInstanceOf(GenerationException.class)
                .extracting(ex -> ((GenerationException) ex).error())
                .isEqualTo(GenerationError.PROTOCOL);

        byte[] smallPng = encodeImage(4, 4, "png");
        assertThatThrownBy(() -> GeneratedImageValidator.validatePng(smallPng, smallPng.length - 1))
                .isInstanceOf(GenerationException.class)
                .extracting(ex -> ((GenerationException) ex).error())
                .isEqualTo(GenerationError.PROTOCOL);

        assertThatThrownBy(() -> GeneratedImageValidator.decodePngBase64("not-valid-base64!!!", MAX_BYTES))
                .isInstanceOf(GenerationException.class)
                .extracting(ex -> ((GenerationException) ex).error())
                .isEqualTo(GenerationError.PROTOCOL);
    }

    private static byte[] encodeImage(int width, int height, String format) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }
}
