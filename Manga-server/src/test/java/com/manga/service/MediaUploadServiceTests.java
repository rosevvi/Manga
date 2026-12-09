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

/** 覆盖参考音频上传格式校验、本地存储读取与 Data URI 编码边界。 */
class MediaUploadServiceTests {

    @TempDir
    Path tempDir;

    @Test
    void uploadsValidAudioAndResolvesLocalMediaAsDataUri() {
        var uploadProps = new MediaUploadProperties(tempDir, "/uploads", DataSize.ofMegabytes(8), DataSize.ofMegabytes(15));
        var ossProps = new AliyunOssProperties(false, "", "", "", "", "manga", "");
        var oss = new AliyunOssStorageStrategy(ossProps);
        var local = new LocalStorageStrategy(uploadProps);
        var storage = new MediaStorageService(ossProps, oss, local, List.of(local, oss));
        storage.initializeStrategyMap();
        var service = new MediaUploadService(uploadProps, storage);

        byte[] mp3Header = new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0, 0, 10, 1, 2, 3, 4};
        var mp3File = new MockMultipartFile("file", "dialogue.mp3", "audio/mpeg", mp3Header);
        var request = new MockHttpServletRequest("POST", "/api/v1/uploads/audios");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);

        var uploaded = service.uploadAudio(1L, mp3File, "video-audios", request);
        assertThat(uploaded.path()).startsWith("/uploads/video-audios/").endsWith(".mp3");
        assertThat(uploaded.url()).isEqualTo("http://localhost:8080" + uploaded.path());
        assertThat(storage.normalizeStoredMediaReference(uploaded.url())).isEqualTo(uploaded.path());

        var resolved = storage.resolveExternalMediaForProvider(uploaded.path(), 1L, true, 1024 * 1024);
        assertThat(resolved.value()).startsWith("data:audio/mpeg;base64,");
        assertThat(resolved.localBytes()).isEqualTo(mp3Header.length);

        byte[] wavHeader = new byte[]{'R', 'I', 'F', 'F', 36, 0, 0, 0, 'W', 'A', 'V', 'E', 'f', 'm', 't', ' '};
        var wavFile = new MockMultipartFile("file", "sfx.wav", "application/octet-stream", wavHeader);
        var wavUploaded = service.uploadAudio(1L, wavFile, "video-audios", request);
        assertThat(wavUploaded.path()).endsWith(".wav");
        assertThat(storage.resolveExternalMediaForProvider(wavUploaded.path(), 1L, true, 1024).value())
                .startsWith("data:audio/wav;base64,");

        assertThatThrownBy(() -> local.readStoredMedia("/uploads/../secret.mp3", MediaUploadConstants.SUPPORTED_AUDIO_EXTENSIONS, 1024))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> local.readStoredMedia("/uploads/video-audios/not-allowed.txt", MediaUploadConstants.SUPPORTED_AUDIO_EXTENSIONS, 1024))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDisguisedOrOversizedAudioUploads() {
        var uploadProps = new MediaUploadProperties(tempDir, "/uploads", DataSize.ofMegabytes(8), DataSize.ofBytes(16));
        var ossProps = new AliyunOssProperties(false, "", "", "", "", "manga", "");
        var oss = new AliyunOssStorageStrategy(ossProps);
        var local = new LocalStorageStrategy(uploadProps);
        var storage = new MediaStorageService(ossProps, oss, local, List.of(local, oss));
        storage.initializeStrategyMap();
        var service = new MediaUploadService(uploadProps, storage);
        var request = new MockHttpServletRequest("POST", "/api/v1/uploads/audios");

        var disguised = new MockMultipartFile("file", "fake.mp3", "audio/mpeg", "not-an-mp3".getBytes());
        assertThatThrownBy(() -> service.uploadAudio(1L, disguised, "video-audios", request))
                .isInstanceOf(BusinessException.class);

        byte[] oversized = new byte[32];
        oversized[0] = 'I';
        oversized[1] = 'D';
        oversized[2] = '3';
        var tooLarge = new MockMultipartFile("file", "big.mp3", "audio/mpeg", oversized);
        assertThatThrownBy(() -> service.uploadAudio(1L, tooLarge, "video-audios", request))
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
                    assertThat(props.maxAudioSize()).isEqualTo(DataSize.ofMegabytes(15));
                });

        new ApplicationContextRunner()
                .withUserConfiguration(MediaUploadPropertiesBindingConfig.class)
                .withPropertyValues(
                        "manga.upload.directory=custom-uploads",
                        "manga.upload.public-path=/media",
                        "manga.upload.max-image-size=10MB",
                        "manga.upload.max-audio-size=20MB"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MediaUploadProperties props = context.getBean(MediaUploadProperties.class);
                    assertThat(props.directory()).isEqualTo(Path.of("custom-uploads"));
                    assertThat(props.publicPath()).isEqualTo("/media");
                    assertThat(props.maxImageSize()).isEqualTo(DataSize.ofMegabytes(10));
                    assertThat(props.maxAudioSize()).isEqualTo(DataSize.ofMegabytes(20));
                });
    }

    /** 仅用于验证 MediaUploadProperties 配置绑定的最小测试配置。 */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MediaUploadProperties.class)
    static class MediaUploadPropertiesBindingConfig {
    }
}
