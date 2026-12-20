package com.manga.agent.generation;

import java.nio.file.Path;
import java.util.Objects;

/** 承载已流式落盘的临时媒体文件及其字节大小与 SHA-256 摘要，由调用方在转存结束后清理临时文件。 */
public record DownloadedMediaFile(Path path, long byteSize, String sha256) {

    /** 校验落盘结果字段完整性。 */
    public DownloadedMediaFile {
        Objects.requireNonNull(path, "path");
        if (byteSize < 0) {
            throw new IllegalArgumentException("byteSize must not be negative");
        }
        Objects.requireNonNull(sha256, "sha256");
    }
}
