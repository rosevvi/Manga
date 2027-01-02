package com.manga.service;

import com.manga.common.constant.MediaUploadConstants;
import com.manga.common.constant.StorageConstants;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.service.storage.StorageStrategy;
import com.manga.service.storage.AliyunOssStorageStrategy;
import com.manga.service.storage.LocalStorageStrategy;
import com.manga.entity.CreativeArtifact;
import com.manga.service.storage.GeneratedMediaReference;
import java.net.URI;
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
        String directory = MediaUploadConstants.ART_STYLE_REFERENCES.equals(subDir) ? subDir + "/" + userId : subDir;
        return strategy.storeBytes(data, directory, extension);
    }

    /** 为调用方已授权的用户图片生成短期链接，外链与本地路径直接返回。 */
    public String previewUserImage(String url, long uploadOwnerId) {
        return aliyunOss.previewUserImage(url, uploadOwnerId);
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
    private boolean isLocalUploadPath(String reference) {
        if (reference == null || reference.isBlank()) {
            return false;
        }
        return reference.startsWith(localStorage.publicPathPrefix() + "/");
    }

    /** 需要二进制上传的供应商只能读取站内素材。 */
    public byte[] readImageInput(String reference, long userId, int maxBytes) {
        return isLocalUploadPath(reference)
                ? localStorage.readStoredMedia(reference, MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS, maxBytes)
                : aliyunOss.readImageInput(reference, userId, maxBytes);
    }

    public boolean isStyleReference(String reference, long userId) {
        String directory = MediaUploadConstants.ART_STYLE_REFERENCES;
        if (!isLocalUploadPath(reference)) return aliyunOss.isUserImage(reference, userId, directory);
        String prefix = localStorage.publicPathPrefix() + "/" + directory + "/" + userId + "/";
        return reference.startsWith(prefix) && reference.substring(prefix.length()).matches("[\\w-]+\\.(?:png|jpe?g|webp|gif)");
    }

    /** 解析时只读取本人上传的画风图片，不向模型转发外部链接。 */
    public String readStyleReference(String reference, long userId, int maxBytes) {
        if (!isStyleReference(reference, userId)) throw new IllegalArgumentException(StorageConstants.GENERATED_REFERENCE_INVALID);
        return imageDataUri(reference, readImageInput(reference, userId, maxBytes));
    }

    private static String imageDataUri(String reference, byte[] bytes) {
        return "data:" + resolveMimeType(reference) + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /** 本地图片转换为 Data URI，自有 OSS 对象使用短期可读地址。 */
    public String resolveExternalImageForProvider(String reference, long userId, int maxBytes) {
        if (isLocalUploadPath(reference)) {
            return imageDataUri(reference, readImageInput(reference, userId, maxBytes));
        }
        String signed = aliyunOss.previewGeneratedMedia(reference);
        return Objects.equals(signed, reference) ? aliyunOss.previewUserImage(reference, userId) : signed;
    }

    private static String resolveMimeType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/png";
    }

    /** 为调用方从受保护产物记录取得的地址生成短期预览链接。 */
    public String previewAsset(CreativeArtifact artifact) {
        return artifact.getUrl().contains("/studio-assets/") && artifact.getUserId() != null
                ? previewUserImage(artifact.getUrl(), artifact.getUserId()) : previewGeneratedMedia(artifact.getUrl());
    }

    public String previewGeneratedMedia(String url) {
        return aliyunOss.previewGeneratedMedia(url);
    }

    /** 业务层验证产物所有者后，为本地媒体或 OSS 返回可下载链接。 */
    public String downloadGeneratedMedia(String url) {
        return aliyunOss.downloadGeneratedMedia(url);
    }

    /** 先生成位置并登记，再允许执行物理写入。 */
    public GeneratedMediaReference prepareGenerated(String jobId, long epoch) { return resolveStrategy().generatedReference(jobId, epoch); }
    /** 写入已登记位置，禁止客户端上传任意删除或写入地址。 */
    public void storeGeneratedBytes(byte[] data, GeneratedMediaReference reference) { requireStrategy(reference).writeGenerated(data, reference); }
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
