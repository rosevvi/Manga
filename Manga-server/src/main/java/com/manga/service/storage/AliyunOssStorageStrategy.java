package com.manga.service.storage;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.ResponseHeaderOverrides;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.common.constant.StorageConstants;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.manga.common.constant.StorageConstants.ALIYUN_OSS_TYPE;
import static com.manga.common.constant.StorageConstants.ALIYUN_OSS_CONFIGURATION_INCOMPLETE;
import static com.manga.common.constant.StorageConstants.ALIYUN_OSS_ENDPOINT_INVALID;
import static com.manga.common.constant.StorageConstants.DEFAULT_UPLOAD_DIRECTORY;
import static com.manga.common.constant.StorageConstants.STORAGE_FILE_SAVE_FAILED;

/** 使用阿里云官方 SDK 将媒体文件保存到 OSS。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AliyunOssStorageStrategy implements StorageStrategy {

    /** 对象路径片段中需要移除的不安全字符规则。 */
    private static final Pattern UNSAFE_PATH_CHARACTER_PATTERN = Pattern.compile("[^A-Za-z0-9._-]");
    /** 上传图片路径和生成物路径只匹配应用自身生成的对象名。 */
    private static final Pattern UPLOADED_IMAGE_KEY = Pattern.compile(
            "[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.(?:jpe?g|png|webp|gif)");
    /** 上传音频路径只匹配应用自身生成的对象名。 */
    private static final Pattern UPLOADED_AUDIO_KEY = Pattern.compile(
            "[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.(?:mp3|wav|m4a|aac|ogg|webm)");
    /** 生成图片仅允许读取作业 UUID 和写入代次对应的 PNG。 */
    private static final Pattern GENERATED_MEDIA_KEY = Pattern.compile(
            "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}-[1-9][0-9]*\\.(?:png|mp4)");
    /** 预览链接每次随业务响应刷新，避免长期公开对象。 */
    private static final Duration PREVIEW_TTL = Duration.ofHours(1);
    /** 用户上传对象的所属路径。 */
    private static final String USER_UPLOAD_DIRECTORY = "users";
    /** 流式上传大媒体文件使用的磁盘读取缓冲区大小（64KB）。 */
    private static final int STREAM_UPLOAD_BUFFER_BYTES = 64 * 1024;

    private final AliyunOssProperties properties;
    /** 延迟创建并在应用生命周期内复用的 OSS 客户端。 */
    private volatile OSS client;

    /** 返回阿里云 OSS 存储策略类型。 */
    @Override
    public String getType() {
        return ALIYUN_OSS_TYPE;
    }

    /** 上传媒体数据并返回浏览器可访问的对象地址。 */
    @Override
    public String storeBytes(byte[] data, String subDir, String extension) {
        return storeNamedBytes(data, subDir, extension, UUID.randomUUID().toString());
    }

    /** 将上传人写入存储路径，后续可安全识别该用户上传的私有对象。 */
    public String storeUserImage(long userId, byte[] data, String subDir, String extension) {
        return storeBytes(data, USER_UPLOAD_DIRECTORY + "/" + userId + "/" + subDir, extension);
    }

    /** 将上传人写入音频存储路径，后续可安全识别该用户上传的私有音频。 */
    public String storeUserAudio(long userId, byte[] data, String subDir, String extension) {
        return storeBytes(data, USER_UPLOAD_DIRECTORY + "/" + userId + "/" + subDir, extension);
    }

    /** 在调用方校验业务访问权限后，签署上传者命名空间中的图片。 */
    public String previewUserImage(String url, long ownerId) {
        return signMedia(url, USER_UPLOAD_DIRECTORY + "/" + ownerId, UPLOADED_IMAGE_KEY);
    }

    /** 在调用方校验业务访问权限后，签署上传者命名空间中的音频。 */
    public String previewUserAudio(String url, long ownerId) {
        return signMedia(url, USER_UPLOAD_DIRECTORY + "/" + ownerId, UPLOADED_AUDIO_KEY);
    }

    /** 若链接指向当前应用托管的 OSS 对象，剥离临时签名查询参数以便稳定冻结。 */
    public String stripManagedQuery(String url) {
        if (Objects.isNull(url) || !properties.configured()) {
            return url;
        }
        int queryIndex = url.indexOf('?');
        if (queryIndex < 0) {
            return url;
        }
        String candidate = url.substring(0, queryIndex);
        try {
            String keyPrefix = normalizePath(properties.objectPrefix(), properties.objectPrefix());
            String publicPrefix = resolvePublicUrl(keyPrefix) + "/";
            String bucketPrefix = defaultPublicDomain() + "/" + encodeObjectKey(keyPrefix) + "/";
            if (candidate.startsWith(publicPrefix) || candidate.startsWith(bucketPrefix)) {
                return candidate;
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            return url;
        }
        return url;
    }

    /** 只为已授权的平台生成图片或视频签署预览地址。 */
    public String previewGeneratedMedia(String url) {
        return signMedia(url, StorageConstants.GENERATED_DIRECTORY, GENERATED_MEDIA_KEY);
    }

    /** 按已授权产物记录签署附件下载，跨域 OSS 地址也会返回下载响应头。 */
    public String downloadGeneratedMedia(String url) {
        return signMedia(url, StorageConstants.GENERATED_DIRECTORY, GENERATED_MEDIA_KEY, true);
    }

    /** 只解析当前存储桶中匹配目录和文件名规则的站内对象。 */
    private String mediaKey(String url, String directory, Pattern namePattern) {
        String keyPrefix = normalizePath(properties.objectPrefix(), properties.objectPrefix())
                + "/" + directory;
        String publicPrefix = resolvePublicUrl(keyPrefix) + "/";
        String bucketPrefix = defaultPublicDomain() + "/" + encodeObjectKey(keyPrefix) + "/";
        String matchedPrefix = url.startsWith(publicPrefix) ? publicPrefix : bucketPrefix;
        if (!url.startsWith(matchedPrefix)) {
            return null;
        }
        String name = url.substring(matchedPrefix.length());
        if (!namePattern.matcher(name).matches()) {
            return null;
        }
        return keyPrefix + "/" + name;
    }

    /** 通过 SDK 读取站内参考素材，不向用户指定的任意 URL 发起下载。 */
    public byte[] readVideoInput(String url, long ownerId, boolean audio, int byteLimit) {
        requireConfigured();
        String key = mediaKey(url, USER_UPLOAD_DIRECTORY + "/" + ownerId,
                audio ? UPLOADED_AUDIO_KEY : UPLOADED_IMAGE_KEY);
        if (key == null && !audio && url.endsWith(".png")) {
            key = mediaKey(url, StorageConstants.GENERATED_DIRECTORY, GENERATED_MEDIA_KEY);
        }
        if (key == null) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        return readObject(key, byteLimit);
    }

    /** 重新生成可读链接，仅接受当前 Bucket 中指定目录下的规范对象键。 */
    private String signMedia(String url, String directory, Pattern namePattern) {
        return signMedia(url, directory, namePattern, false);
    }

    /** 签名覆盖响应头，不能由浏览器在现有签名后追加下载参数。 */
    private String signMedia(String url, String directory, Pattern namePattern, boolean download) {
        if (Objects.isNull(url) || !properties.configured()) {
            return url;
        }
        try {
            String key = mediaKey(url, directory, namePattern);
            if (key == null) return url;
            String name = key.substring(key.lastIndexOf('/') + 1);
            GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(properties.bucketName(), key);
            request.setExpiration(Date.from(Instant.now().plus(PREVIEW_TTL)));
            if (download) {
                ResponseHeaderOverrides headers = new ResponseHeaderOverrides();
                headers.setContentDisposition("attachment; filename=\"" + name + "\"");
                request.setResponseHeaders(headers);
            }
            String signedUrl = ossClient().generatePresignedUrl(request).toExternalForm();
            String signingOrigin = defaultPublicDomain();
            // 自定义域名直连同一个 Bucket 时，可使用同一对象签名访问。
            if (Objects.nonNull(properties.publicDomain()) && signedUrl.startsWith(signingOrigin + "/")) {
                return normalizeDomain(properties.publicDomain()) + signedUrl.substring(signingOrigin.length());
            }
            return signedUrl;
        } catch (IllegalArgumentException | IllegalStateException | ClientException | OSSException exception) {
            log.warn("Unable to sign media preview directory={} reason={}", directory, exception.getClass().getSimpleName());
            return url;
        }
    }

    /** 同一作业使用同一对象键，重试只覆盖原转存内容。 */
    @Override
    public String storeNamedBytes(byte[] data, String subDir, String extension, String stableName) {
        if (!stableName.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        requireConfigured();
        String objectKey = buildObjectKey(subDir, extension, stableName);
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(data.length);
        metadata.setContentType(resolveContentType(extension));

        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(data)) {
            ossClient().putObject(properties.bucketName(), objectKey, inputStream, metadata);
            log.info("[AliyunOssStorageStrategy#storeBytes] stored bucket={} key={} size={}",
                    properties.bucketName(), objectKey, data.length);
            return resolvePublicUrl(objectKey);
        } catch (IOException exception) {
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } catch (OSSException exception) {
            log.warn("[AliyunOssStorageStrategy#storeBytes] OSS rejected upload errorCode={} requestId={}",
                    exception.getErrorCode(), exception.getRequestId());
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } catch (ClientException exception) {
            log.warn("[AliyunOssStorageStrategy#storeBytes] OSS client upload failed bucket={} key={}",
                    properties.bucketName(), objectKey);
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        }
    }

    /** 关闭复用的 OSS 客户端连接。 */
    @PreDestroy
    public void closeClient() {
        OSS current = client;
        if (current != null) {
            current.shutdown();
        }
    }

    /** 延迟创建并复用线程安全的 OSS 客户端。 */
    private OSS ossClient() {
        OSS current = client;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (client == null) {
                client = new OSSClientBuilder().build(
                        normalizeEndpoint(properties.endpoint()),
                        properties.accessKeyId(),
                        properties.accessKeySecret());
            }
            return client;
        }
    }

    /** 校验建立 OSS 客户端所需的环境配置。 */
    private void requireConfigured() {
        if (!properties.configured()) {
            throw new IllegalStateException(ALIYUN_OSS_CONFIGURATION_INCOMPLETE);
        }
        normalizeEndpoint(properties.endpoint());
    }

    /** 生成包含统一对象前缀和业务子目录的对象键。 */
    private String buildObjectKey(String subDir, String extension, String stableName) {
        String prefix = normalizePath(properties.objectPrefix(), properties.objectPrefix());
        String directory = normalizePath(subDir, DEFAULT_UPLOAD_DIRECTORY);
        return prefix + "/" + directory + "/" + stableName + normalizeExtension(extension);
    }

    /** 冻结 Bucket、前缀和 Endpoint 对应的对象位置，不保存密钥。 */
    @Override
    public GeneratedMediaReference generatedReference(String jobId, long epoch, GeneratedMediaFormat format) {
        requireConfigured();
        String name = GeneratedMediaNames.of(jobId, epoch);
        return new GeneratedMediaReference(getType(), generatedNamespace(), name,
                resolvePublicUrl(buildObjectKey(StorageConstants.GENERATED_DIRECTORY, format.extension(), name)), format);
    }
    /** 写入前再次确认物理位置，禁止静默切换 Bucket。 */
    @Override
    public void writeGenerated(byte[] data, GeneratedMediaReference reference) {
        requireConfigured(); GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        storeNamedBytes(data, StorageConstants.GENERATED_DIRECTORY, reference.format().extension(), reference.name());
    }

    /** 写入前再次确认物理位置并从本地临时文件流式上传，避免大视频整文件读入堆内存。 */
    @Override
    public void writeGenerated(Path sourceFile, long byteSize, GeneratedMediaReference reference) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (byteSize <= 0 || !Files.isRegularFile(sourceFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(STORAGE_FILE_SAVE_FAILED);
        }
        requireConfigured();
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        String objectKey = buildObjectKey(
                StorageConstants.GENERATED_DIRECTORY, reference.format().extension(), reference.name());
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(byteSize);
        metadata.setContentType(resolveContentType(reference.format().extension()));
        try {
            if (Files.size(sourceFile) != byteSize) {
                throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED);
            }
            try (InputStream inputStream = new BufferedInputStream(
                    Files.newInputStream(sourceFile, LinkOption.NOFOLLOW_LINKS), STREAM_UPLOAD_BUFFER_BYTES)) {
                ossClient().putObject(properties.bucketName(), objectKey, inputStream, metadata);
                log.info("[AliyunOssStorageStrategy#writeGenerated] stored bucket={} key={} size={}",
                        properties.bucketName(), objectKey, byteSize);
            }
        } catch (IOException exception) {
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } catch (OSSException exception) {
            log.warn("[AliyunOssStorageStrategy#writeGenerated] OSS rejected upload errorCode={} requestId={}",
                    exception.getErrorCode(), exception.getRequestId());
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        } catch (ClientException exception) {
            log.warn("[AliyunOssStorageStrategy#writeGenerated] OSS client upload failed bucket={} key={}",
                    properties.bucketName(), objectKey);
            throw new IllegalStateException(STORAGE_FILE_SAVE_FAILED, exception);
        }
    }
    /** 使用 OSS SDK 和登记对象键读取参考图，避免依赖临时预览地址。 */
    @Override
    public byte[] readGenerated(GeneratedMediaReference reference, int byteLimit) {
        requireConfigured();
        GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        String key = buildObjectKey(StorageConstants.GENERATED_DIRECTORY, reference.format().extension(), reference.name());
        return readObject(key, byteLimit);
    }

    private byte[] readObject(String key, int byteLimit) {
        try (var stream = ossClient().getObject(properties.bucketName(), key).getObjectContent()) {
            byte[] bytes = stream.readNBytes(byteLimit + 1);
            if (bytes.length == 0 || bytes.length > byteLimit) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
            return bytes;
        } catch (IOException exception) {
            throw new IllegalStateException(StorageConstants.GENERATED_REFERENCE_INVALID, exception);
        }
    }
    /** 幂等删除已登记对象，不使用用户提交的 URL 作为对象键。 */
    @Override
    public void deleteGenerated(GeneratedMediaReference reference) {
        requireConfigured(); GeneratedMediaNames.require(reference, getType(), generatedNamespace());
        ossClient().deleteObject(properties.bucketName(), buildObjectKey(StorageConstants.GENERATED_DIRECTORY, reference.format().extension(), reference.name()));
    }
    /** 命名空间不包含 AccessKey，配置改变后旧回收请求会安全失败。 */
    private String generatedNamespace() {
        return GeneratedMediaNames.namespace(normalizeEndpoint(properties.endpoint()) + "/" + properties.bucketName()
                + "/" + normalizePath(properties.objectPrefix(), properties.objectPrefix()));
    }

    /** 清理对象路径中的不安全片段。 */
    private String normalizePath(String value, String defaultValue) {
        String normalized = value == null || value.isBlank() ? defaultValue : value.trim();
        StringBuilder result = new StringBuilder();
        for (String part : normalized.replace('\\', '/').split("/")) {
            String safePart = UNSAFE_PATH_CHARACTER_PATTERN.matcher(part).replaceAll("");
            if (safePart.isBlank() || ".".equals(safePart) || "..".equals(safePart)) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(safePart);
        }
        return result.isEmpty() ? defaultValue : result.toString();
    }

    /** 规范上传文件扩展名。 */
    private String normalizeExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            return ".bin";
        }
        String normalized = extension.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return normalized.isBlank() ? ".bin" : "." + normalized;
    }

    /** 根据扩展名设置 OSS 对象内容类型。 */
    private String resolveContentType(String extension) {
        return switch (normalizeExtension(extension)) {
            case ".png" -> "image/png";
            case ".jpg", ".jpeg" -> "image/jpeg";
            case ".gif" -> "image/gif";
            case ".webp" -> "image/webp";
            case ".svg" -> "image/svg+xml";
            case ".mp4" -> "video/mp4";
            case ".webm" -> "video/webm";
            case ".mov" -> "video/quicktime";
            case ".mp3" -> "audio/mpeg";
            case ".wav" -> "audio/wav";
            case ".m4a" -> "audio/mp4";
            case ".aac" -> "audio/aac";
            case ".ogg" -> "audio/ogg";
            default -> "application/octet-stream";
        };
    }

    /** 生成自定义域名或 Bucket 默认域名下的公开地址。 */
    private String resolvePublicUrl(String objectKey) {
        String configuredDomain = properties.publicDomain();
        String baseUrl = configuredDomain == null || configuredDomain.isBlank()
                ? defaultPublicDomain()
                : normalizeDomain(configuredDomain);
        return baseUrl + "/" + encodeObjectKey(objectKey);
    }

    /** 根据 Endpoint 推导 Bucket 默认公开域名。 */
    private String defaultPublicDomain() {
        URI endpoint = URI.create(normalizeEndpoint(properties.endpoint()));
        return endpoint.getScheme() + "://" + properties.bucketName() + "." + endpoint.getAuthority();
    }

    /** 规范 OSS Endpoint 并校验协议和主机名。 */
    private String normalizeEndpoint(String endpoint) {
        try {
            String normalized = endpoint.startsWith("http://") || endpoint.startsWith("https://")
                    ? endpoint
                    : "https://" + endpoint;
            URI uri = URI.create(normalized.replaceAll("/+$", ""));
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            boolean rootPath = uri.getPath() == null || uri.getPath().isBlank() || "/".equals(uri.getPath());
            if (uri.getHost() == null || !supportedScheme || !rootPath
                    || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException(ALIYUN_OSS_ENDPOINT_INVALID);
            }
            return uri.toString();
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(ALIYUN_OSS_ENDPOINT_INVALID, exception);
        }
    }

    /** 为自定义公开域名补充协议并移除尾部斜杠。 */
    private String normalizeDomain(String domain) {
        String normalized = domain.trim();
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            normalized = "https://" + normalized;
        }
        return normalized.replaceAll("/+$", "");
    }

    /** 对对象键的每个路径片段进行 URL 编码。 */
    private String encodeObjectKey(String objectKey) {
        return String.join("/", Arrays.stream(objectKey.split("/"))
                .map(part -> URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20"))
                .toList());
    }
}
