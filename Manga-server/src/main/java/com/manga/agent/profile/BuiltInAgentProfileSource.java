package com.manga.agent.profile;

import com.manga.agent.capability.CapabilityName;
import com.manga.agent.config.CreativeAgentProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRuntimeMessages;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 从受版本控制的资源构建平台内置 Agent Profile。
 */
@Component
public class BuiltInAgentProfileSource implements AgentProfileSource {

    private static final String PROMPT_DESIGNER_RESOURCE = "classpath:agent/profiles/prompt-designer-system.md";
    private static final String ASSET_CONCEPT_DESIGNER_RESOURCE = "classpath:agent/profiles/asset-concept-designer-system.md";
    private final Map<AgentProfileKey, AgentProfile> profiles;

    /** 加载系统提示词并建立不可变 Profile 索引。 */
    public BuiltInAgentProfileSource(CreativeAgentProperties properties, ResourceLoader resourceLoader) {
        EnumMap<AgentProfileKey, AgentProfile> indexed = new EnumMap<>(AgentProfileKey.class);
        AgentProfile director = new AgentProfile(
                AgentProfileKey.MANGA_DIRECTOR,
                properties.directorProfileVersion(),
                "项目管理助手",
                "读取项目内容、提出剧本和资产变更，等待用户审批后继续。",
                readPrompt(resourceLoader, properties.directorPromptResource()),
                CapabilityName.directorCapabilities(),
                AgentPermissionPolicy.PROPOSE_CHANGES,
                properties.directorMaxTurns()
        );
        register(indexed, director);
        register(indexed, new AgentProfile(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR, 1, "章节资产识别师",
                "识别导入章节中的角色、场景和道具，并将其加入项目和章节。",
                readPrompt(resourceLoader, "classpath:agent/profiles/chapter-asset-extractor.md"),
                CapabilityName.chapterAssetCapabilities(), AgentPermissionPolicy.AUTOMATION, properties.directorMaxTurns()));
        register(indexed, new AgentProfile(AgentProfileKey.PROMPT_DESIGNER, 1, "提示词设计师",
                "根据项目和当前表单的创作素材，生成单个字段的候选草稿。",
                readPrompt(resourceLoader, PROMPT_DESIGNER_RESOURCE), Set.of(),
                AgentPermissionPolicy.READ_ONLY, AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS));
        register(indexed, new AgentProfile(AgentProfileKey.ASSET_CONCEPT_DESIGNER, 1, "美术概念设计师",
                "基于小说原文、项目统一画风与同项目已有资产，为角色、场景和道具补全高辨识度、可绘制的视觉概念设定。",
                readPrompt(resourceLoader, ASSET_CONCEPT_DESIGNER_RESOURCE), Set.of(),
                AgentPermissionPolicy.READ_ONLY, AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS));
        profiles = Map.copyOf(indexed);
    }

    /** 返回指定内置 Profile，不存在时拒绝继续编译 Blueprint。 */
    @Override
    public AgentProfile require(AgentProfileKey key) {
        AgentProfile profile = profiles.get(key);
        if (Objects.isNull(profile)) {
            throw new IllegalArgumentException(
                    CreativeRuntimeMessages.AGENT_PROFILE_NOT_FOUND_TEMPLATE.formatted(key));
        }
        return profile;
    }

    /** 注册 Profile 并拒绝重复机器标识。 */
    private void register(Map<AgentProfileKey, AgentProfile> target, AgentProfile profile) {
        if (Objects.nonNull(target.put(profile.key(), profile))) {
            throw new IllegalStateException(
                    CreativeRuntimeMessages.AGENT_PROFILE_DUPLICATED_TEMPLATE.formatted(profile.key()));
        }
    }

    /** 读取受版本控制的系统提示词资源。 */
    private String readPrompt(ResourceLoader resourceLoader, String location) {
        Resource resource = resourceLoader.getResource(location);
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    CreativeRuntimeMessages.AGENT_PROFILE_NOT_FOUND_TEMPLATE.formatted(location), exception);
        }
    }
}
