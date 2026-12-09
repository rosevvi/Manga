package com.manga.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;

/** 绑定用户上传媒体文件的保存目录、访问路径和大小限制。 */
@ConfigurationProperties(prefix = "manga.upload")
public record MediaUploadProperties(
        /** 本地上传文件保存目录。 */
        Path directory,
        /** 媒体文件公开访问路径前缀。 */
        String publicPath,
        /** 允许上传的最大图片大小。 */
        DataSize maxImageSize,
        /** 允许上传的最大音频大小。 */
        DataSize maxAudioSize
) {

    public MediaUploadProperties(Path directory, String publicPath, DataSize maxImageSize) {
        this(directory, publicPath, maxImageSize, DataSize.ofMegabytes(15));
    }

    /** 显式标注全参规范构造作为 Spring Boot 配置绑定入口，避免多构造重载时绑定歧义。 */
    @ConstructorBinding
    public MediaUploadProperties {
        if (directory == null) {
            directory = Path.of("uploads");
        }
        if (publicPath == null || publicPath.isBlank()) {
            publicPath = "/uploads";
        }
        if (maxImageSize == null) {
            maxImageSize = DataSize.ofMegabytes(8);
        }
        if (maxAudioSize == null) {
            maxAudioSize = DataSize.ofMegabytes(15);
        }
    }
}
