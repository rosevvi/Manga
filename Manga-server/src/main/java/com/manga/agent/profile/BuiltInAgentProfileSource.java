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
import com.manga.agent.collaboration.CollaborationProperties;
import com.manga.agent.collaboration.CollaborationMessages;
import com.manga.agent.collaboration.StepResultKind;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 从受版本控制的资源构建平台内置 Agent Profile。
 */
@Component
public class BuiltInAgentProfileSource implements AgentProfileSource {

    private static final String PROMPT_DESIGNER_RESOURCE = "classpath:agent/profiles/prompt-designer-system.md";
    private static final String STAGING_DIRECTOR_RESOURCE = "classpath:agent/profiles/staging-director-system.md";
    private static final String ASSET_CONCEPT_DESIGNER_RESOURCE = "classpath:agent/profiles/asset-concept-designer-system.md";
    private static final String STORYBOARD_DIRECTOR_RESOURCE = "classpath:agent/profiles/storyboard-director-system.md";
    private final Map<AgentProfileKey, AgentProfile> profiles;

    /** 加载系统提示词并建立不可变 Profile 索引。 */
    public BuiltInAgentProfileSource(CreativeAgentProperties properties, ResourceLoader resourceLoader, CollaborationProperties collaboration) {
        EnumMap<AgentProfileKey, AgentProfile> indexed = new EnumMap<>(AgentProfileKey.class);
        AgentProfile director = new AgentProfile(
                AgentProfileKey.MANGA_DIRECTOR,
                properties.directorProfileVersion(),
                "项目管理助手",
                "读取项目内容、提出章节和分镜变更，等待用户审批后继续。",
                readPrompt(resourceLoader, properties.directorPromptResource()),
                CapabilityName.directorCapabilities(),
                AgentPermissionPolicy.PROPOSE_CHANGES,
                properties.directorMaxTurns()
        );
        register(indexed, director);
        AgentProfile scriptParser = new AgentProfile(
                AgentProfileKey.SCRIPT_PARSER,
                properties.scriptParserProfileVersion(),
                "剧本解析师",
                "读取项目剧本和章节正文，输出结构化的剧本分析报告。",
                readPrompt(resourceLoader, properties.scriptParserPromptResource()),
                CapabilityName.scriptParserCapabilities(),
                AgentPermissionPolicy.READ_ONLY,
                properties.scriptParserMaxTurns()
        );
        register(indexed, scriptParser);
        register(indexed, new AgentProfile(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR, 1, "章节资产识别师",
                "识别导入章节中的角色、场景和道具，并将其加入项目和章节。",
                readPrompt(resourceLoader, "classpath:agent/profiles/chapter-asset-extractor.md"),
                CapabilityName.chapterAssetCapabilities(), AgentPermissionPolicy.AUTOMATION, properties.scriptParserMaxTurns()));
        register(indexed, new AgentProfile(AgentProfileKey.PROMPT_DESIGNER, 1, "提示词设计师",
                "根据项目和当前表单的创作素材，生成单个字段的候选草稿。",
                readPrompt(resourceLoader, PROMPT_DESIGNER_RESOURCE), Set.of(),
                AgentPermissionPolicy.READ_ONLY, AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS));
        register(indexed, new AgentProfile(AgentProfileKey.STAGING_DIRECTOR, 1, "视觉演出导演",
                "将偏文字化的分镜与小说原文做影视化二次创作，补全出场主体、空间设计、表演微动作、层次景致、秒级节拍与参考图建议。",
                readPrompt(resourceLoader, STAGING_DIRECTOR_RESOURCE), Set.of(),
                AgentPermissionPolicy.READ_ONLY, AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS));
        register(indexed, new AgentProfile(AgentProfileKey.ASSET_CONCEPT_DESIGNER, 1, "美术概念设计师",
                "基于小说原文、项目统一画风与同项目已有资产，为角色、场景和道具补全高辨识度、可绘制的视觉概念设定。",
                readPrompt(resourceLoader, ASSET_CONCEPT_DESIGNER_RESOURCE), Set.of(),
                AgentPermissionPolicy.READ_ONLY, AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS));
        registerWorker(indexed, AgentProfileKey.SCRIPT_WRITER, "剧本编剧", StepResultKind.SCRIPT_DRAFT, collaboration);
        register(indexed, new AgentProfile(AgentProfileKey.STORYBOARD_DIRECTOR, collaboration.workerProfileVersion(),
                "分镜导演", "结合小说原文、章节资产与视听节奏设计可拍摄的分镜草案。",
                readPrompt(resourceLoader, STORYBOARD_DIRECTOR_RESOURCE),
                CapabilityName.phaseTwoReadOnlyCapabilities(), AgentPermissionPolicy.READ_ONLY,
                collaboration.workerMaxTurns()));
        registerWorker(indexed, AgentProfileKey.CONTINUITY_REVIEWER, "连续性评审师", StepResultKind.REVIEW, collaboration);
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

    /** Worker 只读取项目并产出结果，实际工具清单在委派时按父权限继续收窄。 */
    private void registerWorker(Map<AgentProfileKey, AgentProfile> target, AgentProfileKey key,
            String name, StepResultKind kind, CollaborationProperties properties) {
        register(target, new AgentProfile(key, properties.workerProfileVersion(), name, name,
                CollaborationMessages.WORKER_TEMPLATE.formatted(name, kind),
                CapabilityName.phaseTwoReadOnlyCapabilities(), AgentPermissionPolicy.READ_ONLY,
                properties.workerMaxTurns()));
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
