package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.dto.WorldBibleDraftPayload;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 独立验证 PromptDraftJsonExtractor 与 PromptDraftOutputParser 的 JSON 提取修复、句界截断与结构化解析逻辑。 */
class PromptDraftOutputParserTests {

    private ValidatorFactory validatorFactory;
    private ChangeSetCodec codec;

    /** 初始化校验器与 JSON 编解码器。 */
    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        codec = new ChangeSetCodec(new ObjectMapper(), validatorFactory.getValidator());
    }

    /** 关闭校验器工厂。 */
    @AfterEach
    void tearDown() {
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    /** 验证代码块围栏剥离、唯一平衡 JSON 对象提取、多对象拒绝与字符串内未转义控制字符修复。 */
    @Test
    void extractsSingleEmbeddedJsonAndEscapesControlChars() {
        String fenced = "```json\n{\"value\":\"hello\"}\n```";
        assertThat(PromptDraftJsonExtractor.stripCodeFence(fenced)).isEqualTo("{\"value\":\"hello\"}");

        String proseWrapped = "好的，结果如下：\n{\"value\":\"a {b} c\"}\n以上为最终结果。";
        assertThat(PromptDraftJsonExtractor.extractEmbeddedJsonObject(proseWrapped))
                .isEqualTo("{\"value\":\"a {b} c\"}");

        String multiObject = "{\"value\":\"one\"} {\"value\":\"two\"}";
        assertThat(PromptDraftJsonExtractor.extractEmbeddedJsonObject(multiObject)).isNull();

        String rawWithNewline = "{\"value\":\"line1\nline2\tindent\"}";
        assertThat(PromptDraftJsonExtractor.escapeUnescapedControlCharsInStrings(rawWithNewline))
                .isEqualTo("{\"value\":\"line1\\nline2\\tindent\"}");
    }

    /** 验证句末标点平滑截断保留完整语义句而非生硬断字。 */
    @Test
    void clampsOverlongTextAtNearestSentenceBoundary() {
        String text = "第一句描写古镇青石板路。第二句描写雨夜灯笼微光。第三句超出字段最大长度限制的补充描述";
        String clamped = PromptDraftOutputParser.clampToSentenceBoundary(text, 28);
        assertThat(clamped).isEqualTo("第一句描写古镇青石板路。第二句描写雨夜灯笼微光。");
        assertThat(clamped.length()).isLessThanOrEqualTo(28);
    }

    /** 验证世界美术圣经解析支持解包 {"value":...} 封装、过滤非法拓扑项并拒绝空白圣经。 */
    @Test
    void parsesWorldVisualBiblePayloadAndRejectsEmptyBible() {
        String snapshot = codec.write(PromptDraftSnapshot.generate(
                "fp-wb",
                PromptDraftContext.builder().field(PromptDraftRequest.Field.WORLD_VISUAL_BIBLE).build()));
        String wrappedOutput = """
                说明如下：
                ```json
                {
                  "value": {
                    "renderingMedium": "国漫厚涂水墨线稿",
                    "colorScript": "青灰冷调搭配暖黄灯火",
                    "sceneTopology": [
                      {"sceneName": "小河", "parentSceneName": "黎泾村", "spatialRelation": "穿村南侧流过"},
                      {"sceneName": "   ", "parentSceneName": "黎泾村"}
                    ]
                  }
                }
                ```
                """;
        PromptDraftOutput parsed = PromptDraftOutputParser.parse(snapshot, wrappedOutput, codec, "step-wb-1");
        WorldBibleDraftPayload payload = codec.read(parsed.value(), WorldBibleDraftPayload.class);
        assertThat(payload.renderingMedium()).isEqualTo("国漫厚涂水墨线稿");
        assertThat(payload.sceneTopology()).hasSize(1);
        assertThat(payload.sceneTopology().getFirst().sceneName()).isEqualTo("小河");

        assertThatThrownBy(() -> PromptDraftOutputParser.parse(snapshot, "{\"renderingMedium\":\"\"}", codec, "step-wb-2"))
                .isInstanceOf(AgentRuntimeException.class);
    }
}
