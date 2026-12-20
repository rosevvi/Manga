package com.manga.service;

import com.manga.common.constant.MediaUploadConstants;
import com.manga.common.constant.StorageConstants;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.service.storage.StorageStrategy;
import com.manga.service.storage.AliyunOssStorageStrategy;
import com.manga.service.storage.LocalStorageStrategy;
import com.manga.service.storage.GeneratedMediaReference;
import com.manga.service.storage.GeneratedMediaFormat;
import java.net.URI;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 按默认存储配置选择策略，统一保存上传和生成产生的媒体文件。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MediaStorageService {

    private final AliyunOssProperties aliyunOssProperties;
    private final AliyunOssStorageStrategy aliyunOss;
    private final LocalStorageStrategy localStorage;
    private final List<StorageStrategy> strategies;
    /** 按存储类型索引的策略注册表。 */
    private Map<String, StorageStrategy> strategyMap;

    /** 按类型注册可用媒体存储策略。 */
    @PostConstruct
    void initializeStrategyMap() {
        strategyMap = strategies.stream().collect(Collectors.toMap(StorageStrategy::getType, Function.identity()));
    }

    /** 保存用户图片，OSS 使用上传人目录以限定后续预览授权。 */
    public String storeUserImage(long userId, byte[] data, String subDir, String extension) {
        StorageStrategy strategy = resolveStrategy();
        log.info("[MediaStorageService#storeUserImage] request size={} subDir={} strategy={}",
                data.length, subDir, strategy.getType());
        if (StorageConstants.ALIYUN_OSS_TYPE.equals(strategy.getType())) {
            return aliyunOss.storeUserImage(userId, data, subDir, extension);
        }
        return strategy.storeBytes(data, subDir, extension);
    }

    /** 保存用户音频，OSS 使用上传人目录以限定后续预览授权。 */
    public String storeUserAudio(long userId, byte[] data, String subDir, String extension) {
        StorageStrategy strategy = resolveStrategy();
        log.info("[MediaStorageService#storeUserAudio] request size={} subDir={} strategy={}",
                data.length, subDir, strategy.getType());
        if (StorageConstants.ALIYUN_OSS_TYPE.equals(strategy.getType())) {
            return aliyunOss.storeUserAudio(userId, data, subDir, extension);
        }
        return strategy.storeBytes(data, subDir, extension);
    }

    /** 为调用方已授权的用户图片生成短期链接，外链与本地路径直接返回。 */
    public String previewUserImage(String url, long uploadOwnerId) {
        return aliyunOss.previewUserImage(url, uploadOwnerId);
    }

    /** 为调用方已授权的用户音频生成短期链接，外链与本地路径直接返回。 */
    public String previewUserAudio(String url, long uploadOwnerId) {
        return aliyunOss.previewUserAudio(url, uploadOwnerId);
    }

    /** 规范化媒体引用：本地回环地址还原为站内相对路径，自有 OSS 预览地址剥离过期签名查询参数。 */
    public String normalizeStoredMediaReference(String reference) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String trimmed = reference.trim();
        String localPrefix = localStorage.publicPathPrefix() + "/";
        if (trimmed.startsWith(localPrefix)) {
            return trimmed;
        }
        try {
            URI uri = URI.create(trimmed);
            String host = uri.getHost();
            String path = uri.getRawPath();
            if (host != null && path != null && path.startsWith(localPrefix)
                    && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host))) {
                return path;
            }
        } catch (IllegalArgumentException ignored) {
            return trimmed;
        }
        return aliyunOss.stripManagedQuery(trimmed);
    }

    /** 判断媒体引用是否为当前本地存储的站内路径。 */
    public boolean isLocalUploadPath(String reference) {
        if (reference == null || reference.isBlank()) {
            return false;
        }
        return reference.startsWith(localStorage.publicPathPrefix() + "/");
    }

    /** 需要二进制上传的供应商只能读取站内素材。 */
    public byte[] readVideoInput(String reference, long userId, boolean audio, int maxBytes) {
        if (!isLocalUploadPath(reference)) {
            return aliyunOss.readVideoInput(reference, userId, audio, maxBytes);
        }
        return localStorage.readStoredMedia(reference, audio ? MediaUploadConstants.SUPPORTED_AUDIO_EXTENSIONS
                : MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS, maxBytes);
    }

    /** 将站内本地文件转码为 Data URI，或为自有 OSS 对象签署新鲜可读链接；外部公网链接原样返回。 */
    public ResolvedProviderMedia resolveExternalMediaForProvider(
            String reference, long userId, boolean audio, int maxBytes) {
        if (isLocalUploadPath(reference)) {
            var allowedExtensions = audio
                    ? MediaUploadConstants.SUPPORTED_AUDIO_EXTENSIONS
                    : MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS;
            byte[] bytes = localStorage.readStoredMedia(reference, allowedExtensions, maxBytes);
            String mimeType = resolveMimeType(reference, audio);
            String dataUri = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
            return new ResolvedProviderMedia(dataUri, bytes.length);
        }
        String signed = aliyunOss.previewGeneratedMedia(reference);
        if (Objects.equals(signed, reference)) {
            signed = audio
                    ? aliyunOss.previewUserAudio(reference, userId)
                    : aliyunOss.previewUserImage(reference, userId);
        }
        return new ResolvedProviderMedia(signed, 0);
    }

    /** 承载发送给外部供应商的已解析媒体值及本次读取的本地字节数。 */
    public record ResolvedProviderMedia(String value, int localBytes) { }

    private static String resolveMimeType(String path, boolean audio) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (audio) {
            if (lower.endsWith(".wav")) return "audio/wav";
            if (lower.endsWith(".m4a")) return "audio/mp4";
            if (lower.endsWith(".aac")) return "audio/aac";
            if (lower.endsWith(".ogg")) return "audio/ogg";
            if (lower.endsWith(".webm")) return "audio/webm";
            return "audio/mpeg";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/png";
    }

    /** 为调用方从受保护产物记录取得的地址生成短期预览链接。 */
    public String previewGeneratedMedia(String url) {
        return aliyunOss.previewGeneratedMedia(url);
    }

    /** 业务层验证产物所有者后，为本地媒体或 OSS 返回可下载链接。 */
    public String downloadGeneratedMedia(String url) {
        return aliyunOss.downloadGeneratedMedia(url);
    }

    /** 先生成位置并登记，再允许执行物理写入。 */
    public GeneratedMediaReference prepareGenerated(String jobId, long epoch) { return resolveStrategy().generatedReference(jobId, epoch); }
    /** 为视频或图片登记转存位置。 */
    public GeneratedMediaReference prepareGenerated(String jobId, long epoch, GeneratedMediaFormat format) {
        return format == GeneratedMediaFormat.PNG ? prepareGenerated(jobId, epoch)
                : resolveStrategy().generatedReference(jobId, epoch, format);
    }
    /** 写入已登记位置，禁止客户端上传任意删除或写入地址。 */
    public void storeGeneratedBytes(byte[] data, GeneratedMediaReference reference) { requireStrategy(reference).writeGenerated(data, reference); }
    /** 将本地临时媒体文件流式写入已登记位置，避免大视频整文件加载进内存。 */
    public void storeGeneratedFile(Path sourceFile, long byteSize, GeneratedMediaReference reference) {
        requireStrategy(reference).writeGenerated(sourceFile, byteSize, reference);
    }
    /** 读取已经授权的登记对象，供图片模型使用真实参考图内容。 */
    public byte[] readGeneratedBytes(GeneratedMediaReference reference, int byteLimit) {
        return requireStrategy(reference).readGenerated(reference, byteLimit);
    }
    /** 回收只操作引用指定的策略，不跟随当前默认存储切换。 */
    public void deleteGenerated(GeneratedMediaReference reference) { requireStrategy(reference).deleteGenerated(reference); }
    /** 解析登记的存储策略，未知策略交由退避处理。 */
    private StorageStrategy requireStrategy(GeneratedMediaReference reference) {
        StorageStrategy strategy = strategyMap.get(reference.storageType());
        if (Objects.isNull(strategy)) throw new IllegalStateException(StorageConstants.STORAGE_STRATEGY_UNAVAILABLE);
        return strategy;
    }

    /** 按环境变量选择媒体存储策略。 */
    private StorageStrategy resolveStrategy() {
        if (aliyunOssProperties.enabled()) {
            StorageStrategy aliyunOss = strategyMap.get(StorageConstants.ALIYUN_OSS_TYPE);
            if (aliyunOss == null) {
                throw new IllegalStateException(StorageConstants.STORAGE_STRATEGY_UNAVAILABLE);
            }
            return aliyunOss;
        }
        StorageStrategy local = strategyMap.get(StorageConstants.LOCAL_TYPE);
        if (local == null) {
            throw new IllegalStateException(StorageConstants.STORAGE_STRATEGY_UNAVAILABLE);
        }
        return local;
    }
}
