package com.manga.agent.profile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.config.CreativeAgentProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.dto.AssetDesignResult;
import com.manga.dto.AssetRecognition;
import com.manga.dto.DirectorScript;
import com.manga.dto.ProductionScript;
import com.manga.dto.StoryAnalysis;
import com.manga.dto.StoryboardPlan;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证内置 Agent 的权限边界、创作要求和模型输出示例。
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
    void shouldRegisterProjectAgentsAndKeepStoryAgentsToolFree() {
        var source = new BuiltInAgentProfileSource(
                new CreativeAgentProperties(PROMPT_RESOURCE, 1, 12, 32768), new DefaultResourceLoader());
        assertThat(AgentProfileKey.values()).containsExactlyInAnyOrder(AgentProfileKey.MANGA_DIRECTOR,
                AgentProfileKey.STORY_ANALYST, AgentProfileKey.SCREENWRITER, AgentProfileKey.CHAPTER_ASSET_EXTRACTOR,
                AgentProfileKey.ASSET_VISUAL_DESIGNER, AgentProfileKey.STORYBOARD_PLANNER, AgentProfileKey.PERFORMANCE_DIRECTOR);
        for (var key : AgentProfileKey.values()) {
            if (!key.isStoryAgent()) continue;
            var profile = source.require(key);
            assertThat(profile.permissionPolicy()).isEqualTo(AgentPermissionPolicy.READ_ONLY);
            assertThat(profile.allowedCapabilities()).isEmpty();
            assertThat(profile.maxTurns()).isOne();
            assertThat(profile.systemPrompt()).contains("# 角色定位", "# 输入上下文").doesNotContain("{{");
        }
        assertThat(source.require(AgentProfileKey.STORY_ANALYST).systemPrompt())
                .contains("previousOverview", "previousEnding", "overview", "summary", "ending",
                        "严防剧透与越界", "增量归并", "六、解析范围说明");
        assertThat(source.require(AgentProfileKey.SCREENWRITER).systemPrompt())
                .contains("feedback", "existingScript", "scenes", "realityMode", "content", "INNER_MONOLOGUE",
                        "说话前—说话时—听者反应", "心理活动外化为可见表演", "严禁空洞套话与注水");
        assertThat(source.require(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR).systemPrompt())
                .contains("variantStates", "occurrences", "matchedExistingAssetId", "跨章节对齐与去重消歧", "INNER_SPACE");
        var designer = source.require(AgentProfileKey.ASSET_VISUAL_DESIGNER);
        assertThat(designer.version()).isGreaterThan(4L);
        assertThat(designer.systemPrompt())
                .contains("description", "anchors", "baseDescription", "2–3 个高辨识度跨镜锚点",
                        "`theme` 是题材风格", "`medium` 是画面媒介", "主动设计留白处", "器灵化形", "前世",
                        "【题材风格】题材原名｜", "【五官与神态】", "【服饰与配饰】", "【空间形态与意象结构】",
                        "【建筑与陈设】", "【地貌与植被】", "【结构与比例】", "【纹饰与工艺】", "【灵性与特殊表现】")
                .contains("仅根据题材名称", "同题材的任意角色、场景或道具", "【题材风格】古风｜取材于中国传统礼俗")
                .doesNotContain("只用于校准造型", "全物理具象化", "点明本形态体现题材");
        assertThat(source.require(AgentProfileKey.STORYBOARD_PLANNER).systemPrompt())
                .contains("beats", "blockIds", "joinPrevious", "正整数秒", "3.5–4.5 字/秒").doesNotContain("durationSeconds >=", "10–15", "唯一主场景", "不得合并不同场次");
        assertThat(source.require(AgentProfileKey.PERFORMANCE_DIRECTOR).systemPrompt())
                .contains("beatIds", "scenes", "跨场", "整组总秒数", "script", "endState", "continuesScene", "@图片N", "180° 空间轴线", "【变速】", "【音效】");
    }

    @Test
    void shouldReadPromptExamplesWithProductionContracts() throws JsonProcessingException {
        var source = new BuiltInAgentProfileSource(
                new CreativeAgentProperties(PROMPT_RESOURCE, 1, 12, 32768), new DefaultResourceLoader());
        var contracts = Map.of(
                AgentProfileKey.STORY_ANALYST, StoryAnalysis.class,
                AgentProfileKey.SCREENWRITER, ProductionScript.class,
                AgentProfileKey.CHAPTER_ASSET_EXTRACTOR, AssetRecognition.class,
                AgentProfileKey.ASSET_VISUAL_DESIGNER, AssetDesignResult.class,
                AgentProfileKey.STORYBOARD_PLANNER, StoryboardPlan.class,
                AgentProfileKey.PERFORMANCE_DIRECTOR, DirectorScript.class);
        var mapper = new ObjectMapper();
        var json = Pattern.compile("```json(.*?)```", Pattern.DOTALL);
        for (var entry : contracts.entrySet()) {
            var example = json.matcher(source.require(entry.getKey()).systemPrompt());
            assertThat(example.find()).as(entry.getKey().code()).isTrue();
            assertThat(mapper.readValue(example.group(1), entry.getValue())).isNotNull();
        }
    }
}
