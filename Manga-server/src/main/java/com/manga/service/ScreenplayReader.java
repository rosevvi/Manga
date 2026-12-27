package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.ScriptPart;
import com.manga.dto.ScriptSpeech;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.ProjectScriptDialogue;
import com.manga.mapper.ProjectScriptDialogueMapper;
import com.manga.mapper.ProjectScriptSceneMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScreenplayReader {
    private final ProjectScriptSceneMapper scenes;
    private final ProjectScriptDialogueMapper dialogues;
    private final ChangeSetCodec codec;

    List<ScriptPart> parts(long chapterId) {
        var parts = scenes.findByChapterId(chapterId);
        if (parts.isEmpty()) return List.of();
        var all = dialogues.findByChapterId(chapterId).stream().collect(Collectors.groupingBy(ProjectScriptDialogue::getSceneId));
        return parts.stream().map(scene -> {
            var info = codec.tree(Objects.requireNonNullElse(scene.getAdaptationJson(), "{}"));
            var lines = all.getOrDefault(scene.getId(), List.of()).stream().map(line ->
                    new ScriptSpeech(line.getId(), line.getSpeaker(), line.getText(), line.getDialogueType(), line.getOrigin())).toList();
            return new ScriptPart(scene.getId(), scene.getSummary(), info.path("source").asText(""), scene.getContent(),
                    info.path("addition").asText(""), lines,
                    scene.getAdaptationJson() != null, info.path("synopsis").asText(""));
        }).toList();
    }

    /** 仅构造创作上下文，保留可编辑的原文章节。 */
    public ProjectScriptChapter forCreation(ProjectScriptChapter chapter) {
        var parts = parts(chapter.getId());
        if (parts.isEmpty() || !parts.getFirst().rendered()) return chapter;
        var text = new StringBuilder();
        for (var part : parts) {
            text.append(part.title()).append('\n').append(part.action()).append('\n');
            for (var line : part.dialogues()) {
                text.append(Objects.requireNonNullElse(line.speaker(), "旁白")).append("：").append(line.text()).append('\n');
            }
        }
        String synopsis = parts.getFirst().synopsis();
        if (synopsis.isBlank()) synopsis = parts.stream().map(ScriptPart::action).collect(Collectors.joining("\n"));
        return chapter.toBuilder().synopsis(synopsis).rawContent(text.toString().strip()).build();
    }
}
