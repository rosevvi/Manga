package com.manga.agent.profile;

import com.manga.agent.capability.CapabilityName;
import com.manga.agent.config.CreativeAgentProperties;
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

    @Test
    void shouldExposeProposalCapabilitiesWithoutDirectBusinessWrites() {
        CreativeAgentProperties properties = new CreativeAgentProperties(
                PROMPT_RESOURCE, 3, 9,
                32768);
        BuiltInAgentProfileSource source = new BuiltInAgentProfileSource(
                properties, new DefaultResourceLoader());

        AgentProfile profile = source.require(AgentProfileKey.MANGA_DIRECTOR);

        assertThat(profile.version()).isEqualTo(3);
        assertThat(profile.maxTurns()).isEqualTo(9);
        assertThat(profile.permissionPolicy()).isEqualTo(AgentPermissionPolicy.PROPOSE_CHANGES);
        assertThat(profile.allowedCapabilities())
                .containsExactlyInAnyOrderElementsOf(CapabilityName.directorCapabilities());
        assertThat(profile.systemPrompt()).contains("等待平台处理", "不能代用户批准");
    }

    @Test
    void shouldRegisterFourBuiltInsAndKeepStoryAgentsToolFree() {
        var source = new BuiltInAgentProfileSource(
                new CreativeAgentProperties(PROMPT_RESOURCE, 1, 12, 32768), new DefaultResourceLoader());
        assertThat(AgentProfileKey.values()).containsExactlyInAnyOrder(AgentProfileKey.MANGA_DIRECTOR,
                AgentProfileKey.STORY_ANALYST, AgentProfileKey.SCREENWRITER, AgentProfileKey.CHAPTER_ASSET_EXTRACTOR);
        for (var key : AgentProfileKey.values()) {
            if (!key.isStoryAgent()) continue;
            var profile = source.require(key);
            assertThat(profile.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
            assertThat(profile.allowedCapabilities()).isEmpty();
            assertThat(profile.maxTurns()).isOne();
        }
        assertThat(source.require(AgentProfileKey.STORY_ANALYST).systemPrompt())
                .contains("previousOverview", "previousEnding", "overview", "summary", "ending");
        assertThat(source.require(AgentProfileKey.SCREENWRITER).systemPrompt())
                .contains("FAITHFUL", "CINEMATIC", "FREE", "scenes", "realityMode", "content", "INNER_MONOLOGUE");
        var extractor = source.require(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR);
        assertThat(extractor.allowedCapabilities()).containsExactlyInAnyOrderElementsOf(CapabilityName.chapterAssetCapabilities());
        assertThat(extractor.permissionPolicy()).isEqualTo(AgentPermissionPolicy.AUTOMATION);
    }
}
