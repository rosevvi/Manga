package com.manga.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.StoryFacts;
import com.manga.dto.StoryOverviewEdit;
import com.manga.dto.StoryOverviewView;
import com.manga.entity.StoryChapter;
import com.manga.entity.StoryOverview;
import com.manga.mapper.StoryChapterMapper;
import com.manga.mapper.StoryOverviewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.manga.common.enums.StoryStatus.COMPLETED;
import static com.manga.common.enums.StoryStatus.PENDING;
import static com.manga.common.enums.StoryStatus.RUNNING;
import static com.manga.common.exception.BusinessException.conflict;

@Service
@RequiredArgsConstructor
public class StoryOverviewService {
    private final StoryOverviewMapper overviews;
    private final StoryChapterMapper chapters;
    private final ProjectService projects;
    private final StoryWorkspace workspace;
    private final ChangeSetCodec codec;

    @Transactional(readOnly = true)
    public StoryOverviewView read(long projectId, long userId) {
        var project = projects.requireAccessibleProject(projectId, userId);
        var state = overviews.selectById(projectId);
        var progress = chapters.progress(projectId);
        int count = (int) progress.stream().takeWhile(w -> w.getAnalysisStatus() == COMPLETED).count();
        boolean processing = count < progress.size() && (progress.get(count).getAnalysisStatus() == RUNNING
                || progress.get(count).getAnalysisStatus() == PENDING);
        Set<String> fields = new LinkedHashSet<>();
        StoryFacts facts = null;
        String basis = "原文直析";
        if (count > 0) {
            var snapshot = workspace.analysis(workspace.require(progress.get(count - 1).getChapterId()));
            if (snapshot.researchedTitle() != null) basis = "原文为主 · 背景考据《" + snapshot.researchedTitle() + "》";
            var patch = overrides(state);
            patch.fieldNames().forEachRemaining(fields::add);
            facts = merged(snapshot.overview(), patch);
        }
        String range = switch (count) {
            case 0 -> "暂无已解析章节";
            case 1 -> basis + " · 第 1 章";
            default -> basis + " · 第 1–" + count + " 章";
        };
        return new StoryOverviewView(facts, range, count, progress.size(), state == null ? 0 : state.getRevision(),
                fields, processing, project.getOwnerUserId() == userId);
    }

    @Transactional
    public StoryOverviewView save(long projectId, long userId, StoryOverviewEdit edit) {
        projects.requireOwnedProject(projectId, userId);
        var state = overviews.selectById(projectId);
        if (state == null || state.getRevision() != edit.expectedRevision()) throw conflict("项目概述已更新，请刷新后重试");
        var latest = chapters.progress(projectId).stream().takeWhile(w -> w.getAnalysisStatus() == COMPLETED)
                .reduce((first, next) -> next).orElseThrow(() -> conflict("请等待项目解析完成"));
        var base = codec.tree(codec.write(workspace.analysis(workspace.require(latest.getChapterId())).overview()));
        var patch = overrides(state);
        codec.tree(codec.write(edit.overview())).fields().forEachRemaining(field -> {
            String text = field.getValue().asText("").strip();
            if (text.isEmpty() || text.equals(base.path(field.getKey()).asText())) patch.remove(field.getKey());
            else patch.put(field.getKey(), text);
        });
        state.setOverridesJson(codec.write(patch));
        state.setThroughChapterId(latest.getChapterId());
        if (overviews.edit(state) == 0) throw conflict("项目概述已更新，请刷新后重试");
        return read(projectId, userId);
    }

    StoryFacts through(StoryChapter story) {
        var analysis = workspace.analysis(story);
        if (analysis == null) return null;
        var prefix = new ArrayList<StoryChapter>();
        for (var row : chapters.progress(story.getProjectId())) {
            prefix.add(row);
            if (row.getChapterId().equals(story.getChapterId())) break;
        }
        return context(analysis.overview(), story.getProjectId(), prefix);
    }

    /** 修改可能包含后续章节的揭示，重写早期章节时不能向前泄露。 */
    StoryFacts context(StoryFacts facts, long projectId, List<StoryChapter> throughChapter) {
        var state = overviews.selectById(projectId);
        if (state == null || state.getThroughChapterId() == null || throughChapter.stream()
                .noneMatch(w -> w.getChapterId().equals(state.getThroughChapterId()))) return facts;
        return merged(facts, overrides(state));
    }

    private ObjectNode overrides(StoryOverview state) {
        return (ObjectNode) codec.tree(state == null || state.getOverridesJson() == null ? "{}" : state.getOverridesJson());
    }

    private StoryFacts merged(StoryFacts facts, ObjectNode patch) {
        ObjectNode result = (ObjectNode) codec.tree(codec.write(facts));
        result.setAll(patch);
        return codec.read(result.toString(), StoryFacts.class);
    }
}
