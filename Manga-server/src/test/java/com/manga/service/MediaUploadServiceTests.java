package com.manga.service;

import com.manga.common.constant.MediaUploadConstants;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.config.properties.MediaUploadProperties;
import com.manga.service.storage.AliyunOssStorageStrategy;
import com.manga.service.storage.LocalStorageStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 覆盖参考图片上传格式校验、本地存储读取与 Data URI 编码边界。 */
class MediaUploadServiceTests {

    @TempDir
    Path tempDir;

    @Test
    void uploadsImageAndResolvesLocalReferenceAsDataUri() {
        var uploadProps = new MediaUploadProperties(tempDir, "/uploads", DataSize.ofMegabytes(8));
        var ossProps = new AliyunOssProperties(false, "", "", "", "", "manga", "");
        var oss = new AliyunOssStorageStrategy(ossProps);
        var local = new LocalStorageStrategy(uploadProps);
        var storage = new MediaStorageService(ossProps, oss, local, List.of(local, oss));
        storage.initializeStrategyMap();
        var service = new MediaUploadService(uploadProps, storage);

        byte[] bytes = new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        var image = new MockMultipartFile("file", "asset.png", "image/png", bytes);
        var request = new MockHttpServletRequest("POST", "/api/v1/uploads/images");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);

        var uploaded = service.uploadImage(1L, image, "assets", request);
        assertThat(uploaded.path()).startsWith("/uploads/assets/").endsWith(".png");
        assertThat(uploaded.url()).isEqualTo("http://localhost:8080" + uploaded.path());
        assertThat(storage.normalizeStoredMediaReference(uploaded.url())).isEqualTo(uploaded.path());

        assertThat(storage.readImageInput(uploaded.path(), 1L, 1024)).isEqualTo(bytes);
        assertThat(storage.resolveExternalImageForProvider(uploaded.path(), 1L, 1024))
                .startsWith("data:image/png;base64,");

        assertThatThrownBy(() -> local.readStoredMedia("/uploads/../secret.png", MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS, 1024))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> local.readStoredMedia("/uploads/assets/not-allowed.txt", MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS, 1024))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnsupportedOrOversizedImageUploads() {
        var uploadProps = new MediaUploadProperties(tempDir, "/uploads", DataSize.ofBytes(16));
        var ossProps = new AliyunOssProperties(false, "", "", "", "", "manga", "");
        var oss = new AliyunOssStorageStrategy(ossProps);
        var local = new LocalStorageStrategy(uploadProps);
        var storage = new MediaStorageService(ossProps, oss, local, List.of(local, oss));
        storage.initializeStrategyMap();
        var service = new MediaUploadService(uploadProps, storage);
        var request = new MockHttpServletRequest("POST", "/api/v1/uploads/images");

        var unsupported = new MockMultipartFile("file", "fake.png", "text/plain", "plain".getBytes());
        assertThatThrownBy(() -> service.uploadImage(1L, unsupported, "assets", request))
                .isInstanceOf(BusinessException.class);
        var tooLarge = new MockMultipartFile("file", "big.png", "image/png", new byte[32]);
        assertThatThrownBy(() -> service.uploadImage(1L, tooLarge, "assets", request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void mediaUploadPropertiesBindDefaultsAndCustomValues() {
        new ApplicationContextRunner()
                .withUserConfiguration(MediaUploadPropertiesBindingConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MediaUploadProperties props = context.getBean(MediaUploadProperties.class);
                    assertThat(props.directory()).isEqualTo(Path.of("uploads"));
                    assertThat(props.publicPath()).isEqualTo("/uploads");
                    assertThat(props.maxImageSize()).isEqualTo(DataSize.ofMegabytes(8));
                });

        new ApplicationContextRunner()
                .withUserConfiguration(MediaUploadPropertiesBindingConfig.class)
                .withPropertyValues(
                        "manga.upload.directory=custom-uploads",
                        "manga.upload.public-path=/media",
                        "manga.upload.max-image-size=10MB"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MediaUploadProperties props = context.getBean(MediaUploadProperties.class);
                    assertThat(props.directory()).isEqualTo(Path.of("custom-uploads"));
                    assertThat(props.publicPath()).isEqualTo("/media");
                    assertThat(props.maxImageSize()).isEqualTo(DataSize.ofMegabytes(10));
                });
    }

    /** 仅用于验证 MediaUploadProperties 配置绑定的最小测试配置。 */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MediaUploadProperties.class)
    static class MediaUploadPropertiesBindingConfig {
    }
}
