package com.manga.agent.profile;

import com.manga.agent.capability.CapabilityName;
import com.manga.agent.config.CreativeAgentProperties;
import com.manga.agent.collaboration.CollaborationProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证内置 Director Profile 的安全边界和版本化契约。
 */
class BuiltInAgentProfileSourceTests {

    /** Director Profile 加载的受版本控制提示词资源。 */
    private static final String PROMPT_RESOURCE = "classpath:agent/profiles/manga-director-system.md";
    /** 剧本解析 Profile 加载的受版本控制提示词资源。 */
    private static final String SCRIPT_PARSER_PROMPT_RESOURCE = "classpath:agent/profiles/script-parser-system.md";

    @Test
    void shouldExposeProposalCapabilitiesWithoutDirectBusinessWrites() {
        CreativeAgentProperties properties = new CreativeAgentProperties(
                PROMPT_RESOURCE, 3, 9,
                SCRIPT_PARSER_PROMPT_RESOURCE, 2, 13,
                32768);
        BuiltInAgentProfileSource source = new BuiltInAgentProfileSource(
                properties, new DefaultResourceLoader(), new CollaborationProperties(32, 3, 3, 2, 24, 256, 8, 24000, 1, 8));

        AgentProfile profile = source.require(AgentProfileKey.MANGA_DIRECTOR);

        assertThat(profile.version()).isEqualTo(3);
        assertThat(profile.maxTurns()).isEqualTo(9);
        assertThat(profile.permissionPolicy()).isEqualTo(AgentPermissionPolicy.PROPOSE_CHANGES);
        assertThat(profile.allowedCapabilities())
                .containsExactlyInAnyOrderElementsOf(CapabilityName.directorCapabilities());
        assertThat(profile.systemPrompt()).contains("等待用户批准", "不得代替用户批准");
    }

    @Test
    void shouldExposeMinimalScriptParserCapabilities() {
        CreativeAgentProperties properties = new CreativeAgentProperties(
                PROMPT_RESOURCE, 3, 9,
                SCRIPT_PARSER_PROMPT_RESOURCE, 2, 13,
                32768);
        BuiltInAgentProfileSource source = new BuiltInAgentProfileSource(
                properties, new DefaultResourceLoader(), new CollaborationProperties(32, 3, 3, 2, 24, 256, 8, 24000, 1, 8));

        AgentProfile profile = source.require(AgentProfileKey.SCRIPT_PARSER);

        assertThat(profile.version()).isEqualTo(2);
        assertThat(profile.maxTurns()).isEqualTo(13);
        assertThat(profile.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
        assertThat(profile.allowedCapabilities())
                .containsExactlyInAnyOrderElementsOf(CapabilityName.scriptParserCapabilities());
        assertThat(profile.systemPrompt()).contains("剧本解析师", "只能读取数据");
    }

    @Test
    void shouldRegisterStagingDirectorAndUpgradedStoryboardDirector() {
        CreativeAgentProperties properties = new CreativeAgentProperties(
                PROMPT_RESOURCE, 3, 9,
                SCRIPT_PARSER_PROMPT_RESOURCE, 2, 13,
                32768);
        BuiltInAgentProfileSource source = new BuiltInAgentProfileSource(
                properties, new DefaultResourceLoader(), new CollaborationProperties(32, 3, 3, 2, 24, 256, 8, 24000, 1, 8));

        AgentProfile staging = source.require(AgentProfileKey.STAGING_DIRECTOR);
        assertThat(staging.displayName()).isEqualTo("视觉演出导演");
        assertThat(staging.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
        assertThat(staging.allowedCapabilities()).isEmpty();
        assertThat(staging.maxTurns()).isEqualTo(AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS);
        assertThat(staging.systemPrompt()).contains("视觉演出导演", "实景当下", "静音叙事", "构图必露元素");

        AgentProfile storyboard = source.require(AgentProfileKey.STORYBOARD_DIRECTOR);
        assertThat(storyboard.displayName()).isEqualTo("分镜导演");
        assertThat(storyboard.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
        assertThat(storyboard.systemPrompt()).contains("submit_creative_step_result", "STORYBOARD_DRAFT", "notes");

        AgentProfile conceptDesigner = source.require(AgentProfileKey.ASSET_CONCEPT_DESIGNER);
        assertThat(conceptDesigner.displayName()).isEqualTo("美术概念设计师");
        assertThat(conceptDesigner.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
        assertThat(conceptDesigner.allowedCapabilities()).isEmpty();
        assertThat(conceptDesigner.maxTurns()).isEqualTo(AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS);
        assertThat(conceptDesigner.systemPrompt()).contains("美术概念设计师", "siblingAssets", "CHARACTER", "SCENE", "PROP");
    }
}
