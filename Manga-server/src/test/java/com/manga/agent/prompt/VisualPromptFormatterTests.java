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
}
