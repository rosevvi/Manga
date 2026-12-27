package com.manga.agent.generation;

import com.manga.service.MediaStorageService;
import java.util.Locale;

/** 发送顺序由清单决定。地址在确认时从具体产物解析，不在作业执行时跟随基准图。 */
public record ImageReference(Long visualId, Long artifactId, String role, String url) {
    public String extension() {
        return url.substring(url.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    public String mimeType() {
        return "image/" + ("jpg".equals(extension()) ? "jpeg" : extension());
    }

    byte[] read(MediaStorageService storage, long userId, int limit) {
        try {
            return storage.readImageInput(url, userId, limit);
        } catch (RuntimeException e) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
        }
    }
}
