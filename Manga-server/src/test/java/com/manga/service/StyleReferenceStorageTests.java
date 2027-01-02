package com.manga.service;

import com.manga.common.constant.MediaUploadConstants;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.config.properties.MediaUploadProperties;
import com.manga.service.storage.AliyunOssStorageStrategy;
import com.manga.service.storage.LocalStorageStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class StyleReferenceStorageTests {
    @Test
    void analysisOnlyReadsTheOwnersStyleUploadAndRespectsTheImageLimit(@TempDir Path directory) {
        var local = new LocalStorageStrategy(new MediaUploadProperties(directory, "/uploads", null));
        var storage = new MediaStorageService(mock(AliyunOssProperties.class), mock(AliyunOssStorageStrategy.class),
                local, List.of(local));
        storage.initializeStrategyMap();
        String image = storage.storeUserImage(2L, new byte[]{1, 2, 3}, MediaUploadConstants.ART_STYLE_REFERENCES, ".jpg");

        assertThat(storage.readStyleReference(image, 2L, 3)).isEqualTo("data:image/jpeg;base64,AQID");
        assertThatThrownBy(() -> storage.readStyleReference(image, 2L, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.readStyleReference(image, 3L, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThat(storage.isStyleReference("https://example.com/test.png", 2L)).isFalse();
        assertThat(storage.isStyleReference("/uploads/art-style-references/2/../3/test.png", 2L)).isFalse();
    }
}
