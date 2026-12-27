package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.ScriptPart;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.ProjectScriptDialogue;
import com.manga.entity.ProjectScriptScene;
import com.manga.mapper.ProjectScriptDialogueMapper;
import com.manga.mapper.ProjectScriptSceneMapper;
import com.manga.mapper.StudioMapper;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.manga.common.exception.BusinessException.conflict;

@Service
@RequiredArgsConstructor
public class ScreenplayService {
    private final StudioMapper studio;
    private final ProjectModelClient client;
    private final AiProviderConfigService configs;
    private final TransactionTemplate transaction;
    private final ScreenplayReader reader;
    private final ProjectScriptSceneMapper scenes;
    private final ProjectScriptDialogueMapper dialogues;
    private final ProjectRevisionService revisions;
    private final ProjectAssetRepository assets;
    private final ProjectService projects;
    private final ChangeSetCodec codec;

    public List<ScriptPart> read(long projectId, long chapterId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        revisions.chapter(projectId, chapterId);
        return reader.parts(chapterId);
    }

    private String direction(JsonNode prefs) {
        var style = switch (prefs.path("mode").asText()) {
            case "FAITHFUL" -> "忠实原著。只允许补充视觉表达和微动作，不增加台词或情节。";
            case "FREE" -> "自由改编。可调整顺序、扩写支线，保留核心事实和角色关系。";
            default -> "影视化改编。可增加辅助对话、内心独白、合理过渡、动作、表情和环境互动，无需刻意增加台词。";
        };
        return style + prefs.path("instruction").asText("");
    }

    public List<ScriptPart> render(long projectId, long chapterId, long userId, String actor) {
        projects.requireOwnedProject(projectId, userId);
        var chapter = revisions.chapter(projectId, chapterId);
        var catalog = assets.findProject(projectId);
        var config = configs.resolveDefault(userId).orElseThrow(() -> conflict("请先配置默认文本模型"));
        var prefs = codec.tree(Objects.requireNonNullElse(studio.draft(projectId, "adaptation"), "{}"));
        String system = """
                将原文章节改编成动画剧本，按叙事时空和行动目的划场。保留人物身份、关系、关键因果和悬念。
                逐场提供原文短引 source、动作表情 action、补充说明 addition，标明新增的内容和作用。
                只有实际要说出的文字才放入 dialogues。dialogueType 可为 DIALOGUE、INNER_MONOLOGUE、VOICEOVER。
                保留角色与道具的形态区别，不把同一主体的不同形态改写成简单持物关系。
                用简洁中文概括渲染后的全章事件与转折，写入 synopsis。
                返回单个 JSON 对象 {"synopsis":"章节摘要",
                "scenes":[{"title":"标题","source":"原文片段","action":"动作表演与情绪转折","addition":"补充说明",
                "dialogues":[{"speaker":"说话人","text":"台词","dialogueType":"DIALOGUE"}]}]}。
                """;
        var names = catalog.stream().map(ProjectAsset::getDisplayName).toList();
        var messages = List.of(Map.of("role", "system", "content", system),
                Map.of("role", "user", "content", direction(prefs) + "\n可用资产 " + names
                        + "\n章节原文\n" + chapter.getRawContent()));
        var result = client.complete(config, messages, 0.3);
        transaction.executeWithoutResult(status -> persist(projectId, chapter, result, actor,
                "FAITHFUL".equals(prefs.path("mode").asText())));
        return reader.parts(chapterId);
    }

    private void persist(long projectId, ProjectScriptChapter chapter,
                         JsonNode result, String actor, boolean faithful) {
        if (!Objects.equals(chapter.getRawContent(), revisions.chapter(projectId, chapter.getId()).getRawContent())) {
            throw conflict("原文已变更，请重新改编");
        }
        var parts = result.path("scenes");
        if (!parts.isArray() || parts.isEmpty()) throw conflict("渲染剧本缺少有效场次，请重新执行");
        dialogues.deleteByChapterId(chapter.getId());
        scenes.deleteByChapterId(chapter.getId());
        int order = 0;
        for (var part : parts) {
            String action = part.path("action").asText("").strip();
            if (action.isBlank()) throw conflict("渲染剧本中缺少场景表演，请重新执行");
            var scene = ProjectScriptScene.builder()
                    .chapterId(chapter.getId()).createdBy(actor).build();
            scene.setSceneNumber(++order);
            scene.setSortOrder(order);
            scene.setSummary(part.path("title").asText("场次 " + order));
            scene.setContent(action);
            scene.setAdaptationJson(codec.write(Map.of("source", part.path("source").asText(""),
                    "addition", part.path("addition").asText(""),
                    "synopsis", order == 1 ? result.path("synopsis").asText("") : "")));
            scene.setUpdatedBy(actor);
            scenes.insert(scene);
            int index = 0;
            for (var item : part.path("dialogues")) {
                String text = item.path("text").asText("").strip();
                if (text.isEmpty()) continue;
                boolean original = chapter.getRawContent().contains(text);
                if (!original && faithful) continue;
                dialogues.insert(ProjectScriptDialogue.builder()
                        .sceneId(scene.getId()).speaker(item.path("speaker").asText("旁白"))
                        .text(text).origin(original ? "SOURCE" : "AI").sortOrder(++index)
                        .dialogueType(item.path("dialogueType").asText("DIALOGUE"))
                        .createdBy(actor).updatedBy(actor).build());
            }
        }
    }
}
