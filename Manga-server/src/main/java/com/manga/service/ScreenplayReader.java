package com.manga.service;

import com.manga.entity.ProjectScriptChapter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import static com.manga.common.exception.BusinessException.conflict;

/** 下游只读取当前制作稿，版本随重写、用户编辑和切换制作来源变化。 */
@Service
@RequiredArgsConstructor
public class ScreenplayReader {
    private final StoryWorkspace workspace;

    public ProjectScriptChapter forCreation(ProjectScriptChapter chapter) {
        var work = workspace.require(chapter.getId());
        if (!workspace.ready(work)) throw conflict("请先完成剧本优化，或明确选择使用原文制作");
        var source = chapter.toBuilder().revision(work.getVersion());
        if ("ORIGINAL".equals(work.getProductionMode())) return source.build();
        var edition = workspace.edition(work);
        if (!workspace.current(work, edition)) throw conflict("原文已更新，请更新制作稿");
        var script = workspace.script(edition);
        var text = new StringBuilder();
        for (var scene : script.scenes()) {
            text.append(scene.title()).append(" · ").append(scene.location()).append(" · ")
                    .append(scene.time()).append(" · ").append(scene.realityMode()).append('\n');
            for (var line : scene.content()) {
                if (line.speaker() != null && !line.speaker().isBlank()) text.append(line.speaker()).append("：");
                if (line.emotion() != null && !line.emotion().isBlank()) text.append("（").append(line.emotion()).append("）");
                text.append(line.text()).append('\n');
            }
        }
        return source.synopsis(script.synopsis()).rawContent(text.toString().strip()).build();
    }
}
