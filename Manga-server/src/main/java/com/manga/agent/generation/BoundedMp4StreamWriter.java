package com.manga.agent.generation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 有界 MP4 流式落盘器：按块写入临时文件、实时校验容器头与字节上限并计算 SHA-256，避免整文件驻留堆内存。 */
@Slf4j
final class BoundedMp4StreamWriter implements AutoCloseable {

    /** MP4 容器最小头长度（前 16 字节包含 ftyp box 标识）。 */
    static final int MP4_HEADER_BYTES = 16;
    /** MP4 文件类型箱（ftyp）在头部的字节偏移量。 */
    static final int MP4_FILE_TYPE_OFFSET = 4;
    /** MP4 文件类型箱 ASCII 标识 'ftyp' 的大端整数值。 */
    static final int MP4_FILE_TYPE_BOX = 0x66747970;
    private static final int WRITE_BUFFER_BYTES = 64 * 1024;
    private static final int COPY_BUFFER_BYTES = 32 * 1024;
    private static final long BYTES_PER_MEGABYTE = 1024L * 1024L;
    private static final long BYTES_PER_GIGABYTE = 1024L * 1024L * 1024L;
    private static final String TEMP_FILE_PREFIX = "manga-video-";
    private static final String TEMP_FILE_SUFFIX = ".part";
    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final Path tempFile;
    private final long maxBytes;
    private final OutputStream outputStream;
    private final MessageDigest digest;
    private final byte[] header = new byte[MP4_HEADER_BYTES];
    private final byte[] copyBuffer = new byte[COPY_BUFFER_BYTES];
    private int headerLength;
    private boolean headerValidated;
    private long totalBytes;
    private boolean closed;
    private boolean committed;

    /** 初始化临时文件输出流和内容摘要计算器。 */
    private BoundedMp4StreamWriter(Path tempFile, long maxBytes, OutputStream outputStream, MessageDigest digest) {
        this.tempFile = tempFile;
        this.maxBytes = maxBytes;
        this.outputStream = outputStream;
        this.digest = digest;
    }

    /** 创建新的受限 MP4 临时文件流式写入器。 */
    static BoundedMp4StreamWriter open(long maxBytes) {
        if (maxBytes < MP4_HEADER_BYTES) {
            throw new IllegalArgumentException("maxBytes must be at least " + MP4_HEADER_BYTES);
        }
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX);
            OutputStream outputStream = new BufferedOutputStream(
                    Files.newOutputStream(tempFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING),
                    WRITE_BUFFER_BYTES);
            MessageDigest digest = MessageDigest.getInstance(DIGEST_ALGORITHM);
            return new BoundedMp4StreamWriter(tempFile, maxBytes, outputStream, digest);
        } catch (IOException exception) {
            deleteQuietly(tempFile);
            throw new GenerationException(GenerationError.STORAGE, "创建视频临时文件失败，请检查磁盘空间后重试");
        } catch (NoSuchAlgorithmException exception) {
            deleteQuietly(tempFile);
            throw new IllegalStateException(GenerationError.PROTOCOL.message(), exception);
        }
    }

    /** 格式化面向用户的视频体积超限提示文案。 */
    static String sizeLimitMessage(long maxBytes) {
        return "供应商返回的视频超过平台大小上限（" + formatByteLimit(maxBytes) + "）";
    }

    /** 消费单个网络数据块，写入磁盘、更新摘要并立即释放底层 DataBuffer。 */
    void accept(DataBuffer buffer) {
        if (buffer == null) {
            return;
        }
        try {
            int remaining = buffer.readableByteCount();
            if (remaining <= 0) {
                return;
            }
            if (totalBytes > maxBytes - remaining) {
                throw new GenerationException(GenerationError.PROTOCOL, sizeLimitMessage(maxBytes));
            }
            while (remaining > 0) {
                int chunkSize = Math.min(remaining, copyBuffer.length);
                buffer.read(copyBuffer, 0, chunkSize);
                captureAndValidateHeader(copyBuffer, chunkSize);
                outputStream.write(copyBuffer, 0, chunkSize);
                digest.update(copyBuffer, 0, chunkSize);
                totalBytes += chunkSize;
                remaining -= chunkSize;
            }
        } catch (IOException exception) {
            throw new GenerationException(GenerationError.STORAGE, "写入视频临时文件失败，请检查磁盘空间后重试");
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    /** 完成流式写入、校验 MP4 容器头完整性并移交临时文件所有权。 */
    DownloadedMediaFile finish() {
        if (!headerValidated || totalBytes < MP4_HEADER_BYTES) {
            throw new GenerationException(GenerationError.PROTOCOL, "供应商返回的内容不是有效的 MP4 视频文件");
        }
        try {
            outputStream.flush();
            outputStream.close();
            closed = true;
            committed = true;
            String sha256 = HexFormat.of().formatHex(digest.digest());
            return new DownloadedMediaFile(tempFile, totalBytes, sha256);
        } catch (IOException exception) {
            throw new GenerationException(GenerationError.STORAGE, "刷盘视频临时文件失败，请稍后重试");
        }
    }

    /** 关闭底层输出流；若尚未通过 finish 提交成功，则自动清理残留临时文件。 */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            try {
                outputStream.close();
            } catch (IOException exception) {
                log.warn("Failed to close video temporary stream exceptionType={}", exception.getClass().getSimpleName());
            }
        }
        if (!committed) {
            deleteQuietly(tempFile);
        }
    }

    /** 在收到前 16 字节时立即校验 ftyp 容器标识，非法响应无需继续下载剩余字节。 */
    private void captureAndValidateHeader(byte[] chunk, int chunkSize) {
        if (headerValidated) {
            return;
        }
        int needed = MP4_HEADER_BYTES - headerLength;
        int copyCount = Math.min(needed, chunkSize);
        System.arraycopy(chunk, 0, header, headerLength, copyCount);
        headerLength += copyCount;
        if (headerLength >= MP4_HEADER_BYTES) {
            if (ByteBuffer.wrap(header).getInt(MP4_FILE_TYPE_OFFSET) != MP4_FILE_TYPE_BOX) {
                throw new GenerationException(GenerationError.PROTOCOL, "供应商返回的内容不是有效的 MP4 视频文件");
            }
            headerValidated = true;
        }
    }

    /** 将字节上限转换为可读容量描述。 */
    private static String formatByteLimit(long bytes) {
        if (bytes >= BYTES_PER_GIGABYTE && bytes % BYTES_PER_GIGABYTE == 0) {
            return (bytes / BYTES_PER_GIGABYTE) + "GB";
        }
        if (bytes >= BYTES_PER_MEGABYTE && bytes % BYTES_PER_MEGABYTE == 0) {
            return (bytes / BYTES_PER_MEGABYTE) + "MB";
        }
        return bytes + " 字节";
    }

    /** 静默删除临时文件，避免掩盖原始下载异常。 */
    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            log.warn("Video temporary file cleanup deferred exceptionType={}", exception.getClass().getSimpleName());
        }
    }
}
