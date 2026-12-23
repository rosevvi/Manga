package com.manga.agent.generation;

import com.manga.common.constant.MediaUploadConstants;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** 从当前用户自己的视频配置获取模型和连接配置。 */
@Service
@RequiredArgsConstructor
public class VideoGenerationConfigService {
    private static final Set<String> RATIOS = Set.of("16:9", "9:16", "1:1", "4:3", "3:4", "21:9");
    static final int MAX_REFERENCE_AUDIOS = 3;
    private static final int MAX_MEDIA_REF_LENGTH = 2048;

    private final AiProviderConfigRepository repository;
    private final AiProviderConfigService configs;
    private final MediaStorageService mediaStorage;

    /** 默认配置由仓储排序优先返回，列表包含当前可用的视频配置。 */
    public List<ImageGenerationOption> options(long userId) {
        return repository.findAllOwnedBy(userId).stream()
                .filter(config -> config.getModelType() == AiModelType.VIDEO)
                .filter(config -> Boolean.TRUE.equals(config.getEnabled()) && config.getApiKeyCiphertext() != null)
                .filter(config -> supports(config.getProviderType(), config.getBaseUrl(), config.getDefaultModel()))
                .map(config -> new ImageGenerationOption(route(config.getProviderType()), config.getId(),
                        config.getName(), config.getDefaultModel(), List.of(), false,
                        VideoOutputOptions.forModel(config.getProviderType(), config.getDefaultModel())
                                .withOverride(configs.parseCapabilityOverride(config.getCapabilityOverrideJson()))))
                .toList();
    }

    /** 冻结用户所选模型、生成模式与参考素材，批准时使用同一规则检查配置是否变化。 */
    public VideoGenerationChange canonicalize(VideoGenerationChange input, long userId) {
        if (!RATIOS.contains(Objects.toString(input.aspectRatio(), ""))) throw new BusinessException(GenerationError.INVALID);
        Long configId = input.configId() == null ? options(userId).stream().findFirst().map(ImageGenerationOption::configId)
                .orElseThrow(() -> new BusinessException(GenerationError.INVALID)) : input.configId();
        ResolvedAiProviderConfig config = resolve(configId, userId);
        var override = repository == null || configs == null ? null : repository.findOwnedById(configId, userId)
                .map(c -> configs.parseCapabilityOverride(c.getCapabilityOverrideJson()))
                .orElse(null);

        VideoOutputOptions options = VideoOutputOptions.forModel(config.providerType(), config.defaultModel())
                .withOverride(override);
        options.validate(input);

        String firstFrame = normalizeMediaRef(input.firstFrameImage(), false);
        String lastFrame = normalizeMediaRef(input.lastFrameImage(), false);
        List<String> images = normalizeMediaList(input.referenceImages(), false);
        List<String> audios = normalizeMediaList(input.referenceAudios(), true);

        VideoGenerationMode resolvedMode = resolveMode(input.mode(), firstFrame, lastFrame, images, audios);
        validateModeInputs(resolvedMode, options.maxReferenceImages(), firstFrame, lastFrame, images, audios);

        VideoGenerationMode storedMode = resolvedMode == VideoGenerationMode.TEXT && input.mode() == null
                ? null : resolvedMode;
        return new VideoGenerationChange(
                input.shotId(),
                configId,
                input.prompt().trim(),
                input.seconds(),
                input.aspectRatio(),
                config.defaultModel(),
                GenerationConfigSnapshot.from(config),
                storedMode,
                firstFrame,
                lastFrame,
                images,
                audios,
                input.output());
    }

    /** 运行时校验类型、归属、启用状态、模型与网关地址格式。 */
    public ResolvedAiProviderConfig resolve(long configId, long userId) {
        return configs.resolveOwned(userId, configId, AiModelType.VIDEO)
                .filter(value -> supports(value.providerType(), value.baseUrl(), value.defaultModel()))
                .filter(value -> hasText(value.defaultModel()) && hasText(value.apiKey()))
                .orElseThrow(() -> new BusinessException(GenerationError.AUTHENTICATION));
    }

    private static boolean supports(AiProviderType provider, String baseUrl, String model) {
        return switch (provider) {
            case AGNES -> AgnesEndpoint.supports(baseUrl) && hasText(model);
            case MINIMAX, VECTRON_MINIMAX -> MiniMaxEndpoint.supports(baseUrl) && hasText(model);
            case APIMART -> ApiMartEndpoint.supports(baseUrl) && hasText(model);
            default -> false;
        };
    }

    /** 审批入队与可选配置使用相同路由。 */
    static GenerationProviderKey route(AiProviderType provider) {
        return switch (provider) {
            case AGNES -> GenerationProviderKey.AGNES;
            case MINIMAX -> GenerationProviderKey.MINIMAX;
            case VECTRON_MINIMAX -> GenerationProviderKey.VECTRON_MINIMAX;
            case APIMART -> GenerationProviderKey.APIMART;
            default -> throw new BusinessException(GenerationError.INVALID);
        };
    }

    private VideoGenerationMode resolveMode(VideoGenerationMode requested, String firstFrame, String lastFrame,
            List<String> images, List<String> audios) {
        if (requested != null) {
            return requested;
        }
        if (firstFrame != null || lastFrame != null) {
            return VideoGenerationMode.KEYFRAME;
        }
        if (images != null || audios != null) {
            return VideoGenerationMode.REFERENCE;
        }
        return VideoGenerationMode.TEXT;
    }

    private void validateModeInputs(VideoGenerationMode mode, int maxImages, String firstFrame, String lastFrame,
            List<String> images, List<String> audios) {
        boolean hasKeyframes = firstFrame != null || lastFrame != null;
        boolean hasReferences = (images != null && !images.isEmpty()) || (audios != null && !audios.isEmpty());
        switch (mode) {
            case TEXT -> {
                if (hasKeyframes || hasReferences) {
                    throw new BusinessException(GenerationError.INVALID);
                }
            }
            case KEYFRAME -> {
                if (!hasKeyframes || hasReferences) {
                    throw new BusinessException(GenerationError.INVALID);
                }
            }
            case REFERENCE -> {
                if (!hasReferences || hasKeyframes) {
                    throw new BusinessException(GenerationError.INVALID);
                }
                if (images != null && images.size() > maxImages) {
                    throw new BusinessException(GenerationError.INVALID);
                }
                if (audios != null && audios.size() > MAX_REFERENCE_AUDIOS) {
                    throw new BusinessException(GenerationError.INVALID);
                }
            }
        }
    }

    private List<String> normalizeMediaList(List<String> items, boolean audio) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        List<String> normalized = items.stream()
                .map(item -> normalizeMediaRef(item, audio))
                .filter(Objects::nonNull)
                .toList();
        return normalized.isEmpty() ? null : List.copyOf(normalized);
    }

    private String normalizeMediaRef(String raw, boolean audio) {
        if (!hasText(raw)) {
            return null;
        }
        String normalized = mediaStorage != null
                ? mediaStorage.normalizeStoredMediaReference(raw)
                : raw.trim();
        if (!hasText(normalized) || normalized.length() > MAX_MEDIA_REF_LENGTH) {
            throw new BusinessException(GenerationError.INVALID);
        }
        boolean localPath = mediaStorage != null
                ? mediaStorage.isLocalUploadPath(normalized)
                : normalized.startsWith("/uploads/");
        if (localPath) {
            validateLocalRef(normalized, audio);
            return normalized;
        }
        validateExternalHttpRef(normalized);
        return normalized;
    }

    private static void validateLocalRef(String path, boolean audio) {
        if (path.contains("..") || path.contains("\\") || path.indexOf('?') >= 0
                || path.indexOf('#') >= 0 || path.indexOf('\0') >= 0) {
            throw new BusinessException(GenerationError.INVALID);
        }
        String lower = path.toLowerCase(Locale.ROOT);
        Set<String> allowed = audio
                ? MediaUploadConstants.SUPPORTED_AUDIO_EXTENSIONS
                : MediaUploadConstants.SUPPORTED_IMAGE_EXTENSIONS;
        if (allowed.stream().noneMatch(lower::endsWith)) {
            throw new BusinessException(GenerationError.INVALID);
        }
    }

    private static void validateExternalHttpRef(String value) {
        try {
            URI uri = URI.create(value);
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            if (!supportedScheme || uri.getHost() == null || uri.getHost().isBlank()
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw new BusinessException(GenerationError.INVALID);
            }
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(GenerationError.INVALID);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

}
