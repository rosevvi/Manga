package com.manga.agent.generation;

import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 从当前用户自己的视频配置获取模型和连接配置。 */
@Service
@RequiredArgsConstructor
public class VideoGenerationConfigService {
    private static final Set<String> RATIOS = Set.of("16:9", "9:16", "1:1", "4:3", "3:4", "21:9");
    private final AiProviderConfigRepository repository;
    private final AiProviderConfigService configs;

    /** 默认配置由仓储排序优先返回，列表包含当前可用的 Agnes 视频配置。 */
    public List<ImageGenerationOption> options(long userId) {
        return repository.findAllOwnedBy(userId).stream()
                .filter(config -> config.getModelType() == AiModelType.VIDEO && config.getProviderType() == AiProviderType.AGNES)
                .filter(config -> Boolean.TRUE.equals(config.getEnabled()) && config.getApiKeyCiphertext() != null)
                .filter(config -> AgnesEndpoint.supports(config.getBaseUrl()) && hasText(config.getDefaultModel()))
                .map(config -> new ImageGenerationOption(GenerationProviderKey.AGNES, config.getId(),
                        config.getName(), config.getDefaultModel(), List.of()))
                .toList();
    }

    /** 冻结用户所选模型，批准时使用同一规则检查配置是否变化。 */
    public VideoGenerationChange canonicalize(VideoGenerationChange input, long userId) {
        if (!RATIOS.contains(Objects.toString(input.aspectRatio(), ""))) throw new BusinessException(GenerationError.INVALID);
        Long configId = input.configId() == null ? options(userId).stream().findFirst().map(ImageGenerationOption::configId)
                .orElseThrow(() -> new BusinessException(GenerationError.INVALID)) : input.configId();
        ResolvedAiProviderConfig config = resolve(configId, userId);
        return new VideoGenerationChange(input.shotId(), configId, input.prompt().trim(), input.seconds(), input.aspectRatio(),
                config.defaultModel(), GenerationConfigSnapshot.from(config));
    }

    /** 运行时校验类型、归属、启用状态、模型与网关地址格式。 */
    public ResolvedAiProviderConfig resolve(long configId, long userId) {
        return configs.resolveOwned(userId, configId, AiModelType.VIDEO)
                .filter(value -> value.providerType() == AiProviderType.AGNES && AgnesEndpoint.supports(value.baseUrl()))
                .filter(value -> hasText(value.defaultModel()) && hasText(value.apiKey()))
                .orElseThrow(() -> new BusinessException(GenerationError.AUTHENTICATION));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

}
