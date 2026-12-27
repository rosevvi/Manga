package com.manga.agent.generation;
import com.manga.common.exception.BusinessException;
import com.manga.entity.GenerationJob;
import org.springframework.stereotype.Component;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
/** 按供应商注册生图执行器。 */
@Component
public class GenerationProviderRegistry {
    private final Map<GenerationProviderKey, GenerationProvider> providers;

    /** 同一供应商只绑定一个执行器。 */
    public GenerationProviderRegistry(List<GenerationProvider> candidates) {
        Map<GenerationProviderKey, GenerationProvider> map = new HashMap<>();
        for (GenerationProvider provider : candidates) {
            if (Objects.nonNull(map.putIfAbsent(provider.key(), provider))) {
                throw new IllegalStateException(GenerationError.INVALID.message());
            }
        }
        providers = Map.copyOf(map);
    }

    /** 获取选定的供应商执行器。 */
    public GenerationProvider require(GenerationJob job) {
        GenerationProvider result = providers.get(job.getProvider());
        if (Objects.isNull(result)) throw new BusinessException(GenerationError.INVALID);
        return result;
    }

}
