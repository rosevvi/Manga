package com.manga.service.storage;

import com.manga.config.properties.MediaUploadProperties;
import com.manga.common.constant.StorageConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.LinkOption;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.manga.common.constant.StorageConstants.LOCAL_TYPE;
import static com.manga.common.constant.StorageConstants.DEFAULT_UPLOAD_DIRECTORY;
import static com.manga.common.constant.StorageConstants.STORAGE_FILE_SAVE_FAILED;

/** 将媒体文件保存到后端本地磁盘，并通过静态资源路径访问。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LocalStorageStrategy implements StorageStrategy {

    private final MediaUploadProperties uploadProperties;

    /** 返回本地存储策略类型。 */
    @Override
    public String getType() {
        return LOCAL_TYPE;
    }

    /** 将媒体二进制数据保存到本地磁盘。 */
    @Override
    public String storeBytes(byte[] data, String subDir, String extension) {
        return storeNamedBytes(data, subDir, extension, UUID.randomUUID().toString());
    }

    /** 以经过校验的稳定名称落盘；路径必须位于配置的媒体根目录内。 */
    @Override
    public String storeNamedBytes(byte[] data, String subDir, String extension, String stableName) {
        if (!stableName.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        Path baseDirectory = resolveBaseDirectory();
        String filename = stableName + normalizeExtension(extension);
        Path targetDirectory = baseDirectory.resolve(normalizeSubDir(subDir)).normalize().toAbsolutePath();
        Path targetPath = targetDirectory.resolve(filename).normalize();
        if (!targetDirectory.startsWith(baseDirectory) || !targetPath.startsWith(targetDirectory)) {
            throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        }

        Path temporary = null;
        try {
            Files.createDirectories(targetDirectory);
            boolean generated = StorageConstants.GENERATED_DIRECTORY.equals(subDir);
            if (generated && Files.isSymbolicLink(targetDirectory)) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            // 生成对象的临时文件也有可推导名称，进程崩溃后能够按登记记录回收。
            temporary = generated ? targetDirectory.resolve(filename + ".part") : Files.createTempFile(targetDirectory, filename, ".part");
            Files.write(temporary, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            try { Files.move(temporary, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException exception) { Files.move(temporary, targetPath, StandardCopyOption.REPLACE_EXISTING); }
            log.info("[LocalStorageStrategy#storeBytes] stored path={} size={}", targetPath, data.length);
            return normalizePublicPath() + "/" + normalizeSubDir(subDir) + "/" + filename;
        } catch (IOException exception) {
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } finally {
            if (Objects.nonNull(temporary)) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException exception) { log.warn("Media temporary file cleanup deferred filename={}", filename); }
            }
        }
    }

    /** 返回规范化后的本地公开路径前缀（例如 /uploads）。 */
    public String publicPathPrefix() {
        return normalizePublicPath();
    }

    /**
     * 安全解析站内公开路径对应的本地常规文件路径（用于服务端 FFmpeg 合片或探测，拒绝路径穿越与软链）。
     *
     * @param publicReference 站内公开相对路径（如 /uploads/generated/xxx.mp4）
     * @return 本地存在的常规文件路径，越界或不存在返回 empty
     */
    public java.util.Optional<Path> resolveLocalMediaPath(String publicReference) {
        if (publicReference == null || publicReference.isBlank()) {
            return java.util.Optional.empty();
        }
        String prefix = normalizePublicPath() + "/";
        if (!publicReference.startsWith(prefix)
                || publicReference.contains("..")
                || publicReference.contains("\\")
                || publicReference.indexOf('?') >= 0
                || publicReference.indexOf('#') >= 0
                || publicReference.indexOf('\0') >= 0) {
            return java.util.Optional.empty();
        }
        String relative = publicReference.substring(prefix.length());
        if (relative.isBlank()) {
            return java.util.Optional.empty();
        }
        Path baseDirectory = resolveBaseDirectory();
        Path target = baseDirectory.resolve(relative).normalize().toAbsolutePath();
        if (!target.startsWith(baseDirectory) || target.equals(baseDirectory)) {
            return java.util.Optional.empty();
        }
        Path cursor = baseDirectory;
        for (Path part : baseDirectory.relativize(target)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) {
                return java.util.Optional.empty();
            }
        }
        return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                ? java.util.Optional.of(target)
                : java.util.Optional.empty();
    }

    /** 读取本地上传目录内经过路径边界、无软链和扩展名校验的媒体文件，用于转码发送给外部模型。 */
    public byte[] readStoredMedia(String publicReference, Set<String> allowedExtensions, int byteLimit) {
        if (publicReference == null || publicReference.isBlank() || byteLimit <= 0) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        String prefix = normalizePublicPath() + "/";
        if (!publicReference.startsWith(prefix)
                || publicReference.contains("..")
                || publicReference.contains("\\")
                || publicReference.indexOf('?') >= 0
                || publicReference.indexOf('#') >= 0
                || publicReference.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        String relative = publicReference.substring(prefix.length());
        String lower = relative.toLowerCase(Locale.ROOT);
        boolean allowed = allowedExtensions.stream().anyMatch(lower::endsWith);
        if (relative.isBlank() || !allowed) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        Path baseDirectory = resolveBaseDirectory();
        Path target = baseDirectory.resolve(relative).normalize().toAbsolutePath();
        if (!target.startsWith(baseDirectory) || target.equals(baseDirectory)) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        Path cursor = baseDirectory;
        for (Path part : baseDirectory.relativize(target)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) {
                throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            }
        }
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        try (var stream = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(byteLimit + 1);
            if (bytes.length == 0 || bytes.length > byteLimit) {
                throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            }
            return bytes;
        } catch (IOException exception) {
            throw new IllegalStateException(StorageConstants.GENERATED_REFERENCE_INVALID, exception);
        }
    }

    /** 解析本地存储根目录。 */
    private Path resolveBaseDirectory() {
        return uploadProperties.directory().normalize().toAbsolutePath();
    }

    /** 位置只由当前配置根目录、固定生成目录和服务端代次名称构造。 */
    @Override
    public GeneratedMediaReference generatedReference(String jobId, long epoch, GeneratedMediaFormat format) {
        String name = GeneratedMediaNames.of(jobId, epoch);
        return new GeneratedMediaReference(getType(), generatedNamespace(), name,
                normalizePublicPath() + "/" + StorageConstants.GENERATED_DIRECTORY + "/" + name + "." + format.extension(), format);
    }
    /** 同代次只覆盖同一文件，发布前仍需数据库确认当前执行权。 */
    @Override
    public void writeGenerated(byte[] data, GeneratedMediaReference reference) {
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        storeNamedBytes(data, StorageConstants.GENERATED_DIRECTORY, reference.format().extension(), reference.name());
    }

    /** 将本地临时文件流式落盘到生成目录的同代次稳定路径，并沿用 .part 原子替换保证崩溃可回收。 */
    @Override
    public void writeGenerated(Path sourceFile, long byteSize, GeneratedMediaReference reference) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (byteSize <= 0 || !Files.isRegularFile(sourceFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        }
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        String filename = reference.name() + normalizeExtension(reference.format().extension());
        Path baseDirectory = resolveBaseDirectory();
        Path targetDirectory = baseDirectory.resolve(normalizeSubDir(StorageConstants.GENERATED_DIRECTORY))
                .normalize().toAbsolutePath();
        Path targetPath = targetDirectory.resolve(filename).normalize();
        if (!targetDirectory.startsWith(baseDirectory) || !targetPath.startsWith(targetDirectory)) {
            throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        }
        Path temporary = null;
        try {
            Files.createDirectories(targetDirectory);
            if (Files.isSymbolicLink(targetDirectory)) {
                throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            }
            temporary = targetDirectory.resolve(filename + ".part");
            long copied;
            try (InputStream input = Files.newInputStream(sourceFile, LinkOption.NOFOLLOW_LINKS);
                 OutputStream output = Files.newOutputStream(temporary,
                         StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                         StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                copied = input.transferTo(output);
            }
            if (copied != byteSize) {
                throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED);
            }
            try {
                Files.move(temporary, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            log.info("[LocalStorageStrategy#writeGenerated] stored path={} size={}", targetPath, copied);
        } catch (IOException exception) {
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } finally {
            if (Objects.nonNull(temporary)) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    log.warn("Media temporary file cleanup deferred filename={}", filename);
                }
            }
        }
    }
    /** 读取固定生成目录下的登记文件，拒绝软链接和超限输入。 */
    @Override
    public byte[] readGenerated(GeneratedMediaReference reference, int byteLimit) {
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        Path directory = resolveBaseDirectory().resolve(StorageConstants.GENERATED_DIRECTORY).normalize();
        Path target = directory.resolve(reference.name() + "." + reference.format().extension());
        if (Files.isSymbolicLink(directory) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        }
        try (var stream = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(byteLimit + 1);
            if (bytes.length == 0 || bytes.length > byteLimit) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            return bytes;
        } catch (IOException exception) {
            throw new IllegalStateException(StorageConstants.GENERATED_REFERENCE_INVALID, exception);
        }
    }
    /** 只删除固定生成目录内登记的普通文件，不递归删除目录。 */
    @Override
    public void deleteGenerated(GeneratedMediaReference reference) {
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        Path directory = resolveBaseDirectory().resolve(StorageConstants.GENERATED_DIRECTORY).normalize();
        Path target = directory.resolve(reference.name() + "." + reference.format().extension()).normalize();
        if (!target.getParent().equals(directory) || Files.isSymbolicLink(directory)) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        try { Files.deleteIfExists(target); Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".part")); }
        catch (IOException exception) { throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception); }
    }
    /** 固定目录 URI 的末尾斜杠，避免目录创建前后 Path.toUri() 变化导致重启后无法回收。 */
    private String generatedNamespace() {
        return GeneratedMediaNames.namespace(resolveBaseDirectory().toUri().toString().replaceAll("/+$", ""));
    }

    /** 规范媒体公开访问路径。 */
    private String normalizePublicPath() {
        String configured = uploadProperties.publicPath();
        String normalized = configured.trim().replaceAll("/+$", "");
        if (normalized.startsWith("http://") || normalized.startsWith("https://")) {
            return normalized;
        }
        return normalized.startsWith("/") ? normalized : "/" + normalized;
    }

    /** 规范媒体存储子目录。 */
    private String normalizeSubDir(String subDir) {
        String normalized = subDir == null || subDir.isBlank() ? DEFAULT_UPLOAD_DIRECTORY : subDir.trim();
        return normalized.replace("\\", "/").replaceAll("^/+", "").replaceAll("/+$", "");
    }

    /** 规范媒体文件扩展名。 */
    private String normalizeExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            return ".bin";
        }
        return extension.startsWith(".") ? extension : "." + extension;
    }
}
