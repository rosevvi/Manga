package com.manga.agent.prompt;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证生图前对分模块提示词标签的精准识别剥离与历史提示词（含方括号权重语法）的完整保留。 */
class VisualPromptFormatterTests {

    @Test
    void shouldStripEnglishSectionTagsAndJoinIntoCohesiveProse() {
        String modular = """
                [Framing & View] Official character design reference sheet, full-body front view.
                [Art Style] Exquisite Chinese xianxia CG illustration style.
                [Face & Expression] Elegant oval face with calm neutral expression.
                [Background & Lighting] Pure solid seamless white background (#FFFFFF), flat studio lighting.
                """;

        assertThat(VisualPromptFormatter.toProviderPrompt(modular)).isEqualTo(
                "Official character design reference sheet, full-body front view. "
                        + "Exquisite Chinese xianxia CG illustration style. "
                        + "Elegant oval face with calm neutral expression. "
                        + "Pure solid seamless white background (#FFFFFF), flat studio lighting.");
    }

    @Test
    void shouldStripChineseSectionTagsAndSkipEmptySections() {
        String modularZh = """
                【视图与构图】全身正面视图，0度正交投影。
                【样貌与神态】：
                【服饰与配饰】月白色交领长袍，袖口绣银线云纹。
                """;
        assertThat(VisualPromptFormatter.toProviderPrompt(modularZh))
                .isEqualTo("全身正面视图，0度正交投影。 月白色交领长袍，袖口绣银线云纹。");

        assertThat(VisualPromptFormatter.toProviderPrompt("[Art Style] 工笔线稿"))
                .isEqualTo("工笔线稿");
        assertThat(VisualPromptFormatter.toProviderPrompt("   \n\t ")).isEmpty();
        assertThat(VisualPromptFormatter.toProviderPrompt("[Framing & View]   \n[Art Style]")).isEmpty();
    }

    @Test
    void shouldPreserveLegacyPromptsWithLeadingBracketSyntaxIntact() {
        assertThat(VisualPromptFormatter.toProviderPrompt("[masterpiece] blue silk coat"))
                .isEqualTo("[masterpiece] blue silk coat");

        String multiLineLegacy = "[masterpiece] blue silk coat\n[best quality] intricate silver embroidery";
        assertThat(VisualPromptFormatter.toProviderPrompt(multiLineLegacy))
                .isEqualTo(multiLineLegacy);

        // 小写单词 SD 降权语法不应被误认为模块标签
        assertThat(VisualPromptFormatter.toProviderPrompt("[details] soft pale silk robe"))
                .isEqualTo("[details] soft pale silk robe");

        String proseWithBrackets = "Official anime sheet (#FFFFFF), [60%] moon white silk robe.";
        assertThat(VisualPromptFormatter.toProviderPrompt(proseWithBrackets))
                .isEqualTo(proseWithBrackets);

        // 含前导散文且仅有单个标签时不视为分模块结构，保持原样
        String orphanFollowedByTag = "A wandering swordswoman.\n[Art Style] ink wash";
        assertThat(VisualPromptFormatter.toProviderPrompt(orphanFollowedByTag))
                .isEqualTo(orphanFollowedByTag);
    }

    @Test
    void shouldStripVideoModuleTagsAndCompileMentionTokensForAgnes() {
        String modularVideo = """
                [Visual Style & Tone] Modern 2D Chinese xianxia anime, dark suspense lighting.
                [Camera & Cinematography] Locked-off close-up transitioning smoothly from @FirstFrame to @LastFrame.
                [Scene & Environment] Boundless ink-black void with floating golden seal runes.
                [Subject & Appearance] Character from @Picture1 holding the ancient bronze mirror from @图2.
                [Action & Choreography] 0-3s runes erupt; 3-8s darkness shatters like glass.
                [Expression & Gaze] Cold narrowed eyes locked onto the camera.
                [Lighting & VFX] Blinding white beam piercing darkness, zero subtitles, zero watermarks.
                [Audio & SFX] Low resonant hum layered with @Audio1 and shattering glass from @音频 2.
                [Dialogue & Voice] Cold female voiceover in Mandarin Chinese: "将《太阴吐纳练气诀》交出。"
                """;

        String compiled = VisualPromptFormatter.toVideoProviderPrompt(modularVideo);
        assertThat(compiled)
                .doesNotContain("[Visual Style & Tone]", "[Dialogue & Voice]", "@Picture1", "@图2", "@Audio1", "@音频", "@FirstFrame", "@LastFrame")
                .contains(
                        "Modern 2D Chinese xianxia anime, dark suspense lighting.",
                        "from the starting frame to the ending frame.",
                        "Character from <Picture 1> holding the ancient bronze mirror from <Picture 2>.",
                        "layered with <Audio 1> and shattering glass from <Audio 2>.",
                        "\"将《太阴吐纳练气诀》交出。\"");

        // 邮箱地址中的 @ 不应被误替换
        assertThat(VisualPromptFormatter.toVideoProviderPrompt("contact user@picture1.com and @Picture1"))
                .isEqualTo("contact user@picture1.com and <Picture 1>");
    }

    @Test
    void shouldStripChineseVideoModuleTagsAndCompileChineseFrameMentions() {
        String modularVideoZh = """
                【画风与质感】新国风2D厚涂仙侠动画，冷冽夜色。
                【镜头与运镜】固定机位，由@首帧平滑过渡至@尾帧。
                【主体与外观】@图1古铜镜悬于河底，@图2清光流转其上。
                【环境音与音效】溪水流动与@音频1低沉嗡鸣交织。
                """;

        String compiled = VisualPromptFormatter.toVideoProviderPrompt(modularVideoZh);
        assertThat(compiled)
                .doesNotContain("【画风与质感】", "【镜头与运镜】", "@首帧", "@尾帧", "@图1", "@图2", "@音频1", "starting frame", "ending frame")
                .contains(
                        "新国风2D厚涂仙侠动画，冷冽夜色。",
                        "由首帧画面平滑过渡至尾帧画面。",
                        "<Picture 1>古铜镜悬于河底，<Picture 2>清光流转其上。",
                        "溪水流动与<Audio 1>低沉嗡鸣交织。");
    }
}
