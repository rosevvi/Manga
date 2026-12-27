package com.manga.dto;

import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageReference;

import java.util.List;

/** 从该版本的任务快照提取展示信息，排除连接配置和原始存储地址。 */
public record AssetImageSnapshot(GenerationProviderKey provider, String model, int width, int height,
                                 String prompt, List<ImageReference> references) {}
