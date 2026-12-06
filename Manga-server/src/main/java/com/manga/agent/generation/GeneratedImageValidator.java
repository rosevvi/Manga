package com.manga.agent.generation;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** 统一收敛生成图片的大小、像素边界和 PNG 解码校验，避免多入口规则漂移。 */
final class GeneratedImageValidator {
    /** 平台允许的生成图片最大单边像素。 */
    static final int MAX_DIMENSION = 4096;
    private static final Set<String> PNG_FORMATS = Set.of(GenerationConstants.FORMAT.toLowerCase(Locale.ROOT));

    private GeneratedImageValidator() { }

    /** 校验字节长度在平台允许范围内。 */
    static byte[] requireByteSize(byte[] bytes, int maxBytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > maxBytes) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        return bytes;
    }

    /** 在 Base64 解码前先做长度上界拦截，再完成解码。 */
    static byte[] decodeBase64(String base64, int maxBytes) {
        if (Objects.isNull(base64) || base64.length() > ((maxBytes + 2L) / 3) * 4) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        try {
            return requireByteSize(Base64.getDecoder().decode(base64), maxBytes);
        } catch (IllegalArgumentException exception) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
    }

    /** 校验字节大小、PNG 格式与像素上限，并验证图像可完整解码。 */
    static byte[] validatePng(byte[] bytes, int maxBytes) {
        DecodedImage decoded = decode(bytes, maxBytes, PNG_FORMATS);
        decoded.image().flush();
        return bytes;
    }

    /** 对 Base64 字符串执行长度拦截、解码和统一 PNG 校验。 */
    static byte[] decodePngBase64(String base64, int maxBytes) {
        byte[] data = decodeBase64(base64, maxBytes);
        return validatePng(data, maxBytes);
    }

    /** 在统一大小与像素边界校验下解码指定格式图片；调用方负责 flush 返回图像。 */
    static DecodedImage decode(byte[] bytes, int maxBytes, Set<String> allowedFormats) {
        requireByteSize(bytes, maxBytes);
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName();
                if (format == null || !allowedFormats.contains(format.toLowerCase(Locale.ROOT))) {
                    throw new GenerationException(GenerationError.PROTOCOL);
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
                    throw new GenerationException(GenerationError.PROTOCOL);
                }
                BufferedImage image = reader.read(0);
                if (Objects.isNull(image)) {
                    throw new GenerationException(GenerationError.PROTOCOL);
                }
                return new DecodedImage(format.toLowerCase(Locale.ROOT), image);
            } finally {
                reader.dispose();
            }
        } catch (GenerationException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
    }

    /** 已通过大小、格式和像素上限校验的解码结果。 */
    record DecodedImage(String format, BufferedImage image) { }
}
