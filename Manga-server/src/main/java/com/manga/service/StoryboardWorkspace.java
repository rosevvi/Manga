package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.*;
import com.manga.entity.ScriptEdition;
import com.manga.entity.StoryChapter;
import com.manga.entity.StoryboardWork;
import com.manga.mapper.StoryboardMapper;
import com.manga.service.storyboard.PerformanceDirector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.manga.common.exception.BusinessException.conflict;

/** 读取上次发布的分镜时仍使用它自己的台词和内容编号，避免把新稿串入旧镜头。 */
@Component
@RequiredArgsConstructor
public class StoryboardWorkspace {
    private static final Pattern SENTENCE = Pattern.compile("[^\\r\\n]+?(?:[。！？!?]+[”’」』]*|(?=\\R|\\z))");
    private final StoryWorkspace stories;
    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final StoryOverviewService overview;
    private final StoryboardMapper boards;
    private final PerformanceDirector director;
    private final ChangeSetCodec codec;

    BoardView read(long projectId, long chapterId, long userId) {
        var project = projects.requireAccessibleProject(projectId, userId);
        var story = story(projectId, chapterId);
        var work = load(story);
        var edition = stories.edition(story);
        var plan = plan(work);
        boolean stale = plan != null && !Objects.equals(work.getStoryVersion(), story.getVersion());
        ProductionScript script = null;
        if (plan != null) script = source(work).script();
        else if (stories.ready(story)) script = currentScript(story, edition);
        var images = plan == null ? List.<BoardImage>of() : director.images(projectId, chapterId, userId, plan);
        return new BoardView(work.getVersion(), stories.ready(story), project.getOwnerUserId() == userId,
                stale, story.getProductionMode(), edition == null ? 0 : edition.getEditionNumber(),
                script, plan, images, scripts(work), stage(work.getPlanningLog()), stage(work.getDirectingLog()),
                work.getCurrentBeatId(), work.getCompleted(), work.getTotal());
    }

    StoryChapter writable(long projectId, long chapterId, long userId) {
        projects.requireOwnedProject(projectId, userId);
        var story = story(projectId, chapterId);
        if (!stories.ready(story)) throw conflict("请先完成剧本优化或在剧本页选择按原文制作");
        return story;
    }

    private StoryChapter story(long projectId, long chapterId) {
        var story = stories.require(chapterId);
        if (story.getProjectId() != projectId) throw conflict("章节不属于当前项目");
        return story;
    }

    private StoryboardWork load(StoryChapter story) {
        var work = boards.selectById(story.getChapterId());
        if (work == null) {
            work = new StoryboardWork();
            work.setChapterId(story.getChapterId());
            work.setOwnerId(story.getOwnerId());
            work.setProjectId(story.getProjectId());
        }
        return work;
    }

    StoryboardWork editable(StoryChapter story, long version, boolean planning) {
        var work = load(story);
        if (!planning && work.getPlanJson() == null) throw conflict("请先生成本章分镜");
        if (work.getJobJson() != null) throw conflict("请等待当前分镜任务结束");
        if (work.getVersion() != version) throw conflict("分镜已更新，请刷新后重试");
        if (!planning && !story.getVersion().equals(work.getStoryVersion())) throw conflict("制作稿已变更，请重新规划分镜");
        return work;
    }

    void save(StoryboardWork work) {
        if (work.getVersion() == 0) {
            work.setVersion(1);
            boards.insert(work);
        } else {
            if (boards.advance(work) != 1) throw conflict("分镜已更新，请刷新后重试");
            work.setVersion(work.getVersion() + 1);
        }
    }

    BoardSource snapshot(StoryChapter story) {
        long projectId = story.getProjectId();
        var project = projects.requireOwnedProject(projectId, story.getOwnerId());
        var chapter = revisions.chapter(projectId, story.getChapterId());
        boolean original = "ORIGINAL".equals(story.getProductionMode());
        var script = original ? original(chapter.getTitle(), chapter.getRawContent()) : stories.script(stories.edition(story));
        return new BoardSource(projectId, story.getChapterId(), story.getOwnerId(), project.getName(),
                chapter.getTitle(), overview.through(story), script, original);
    }

    private ProductionScript currentScript(StoryChapter story, ScriptEdition edition) {
        if ("OPTIMIZED".equals(story.getProductionMode())) return stories.script(edition);
        var chapter = revisions.chapter(story.getProjectId(), story.getChapterId());
        return original(chapter.getTitle(), chapter.getRawContent());
    }

    private ProductionScript original(String title, String raw) {
        var blocks = new ArrayList<ScriptBlock>();
        var matcher = SENTENCE.matcher(raw);
        while (matcher.find()) {
            if (matcher.group().isBlank()) continue;
            String id = matcher.start() + "-" + matcher.end();
            blocks.add(new ScriptBlock(id, "ACTION", matcher.group(), null, null, "SOURCE"));
        }
        var scene = new ScriptScene("original", title, "", "", "PHYSICAL", "", "", blocks);
        return new ProductionScript(title, List.of(scene));
    }

    StoryStage stage(String log) {
        return log == null ? null : codec.read(log, StoryStage.class);
    }

    BoardSource source(StoryboardWork work) {
        return codec.read(work.getSourceJson(), BoardSource.class);
    }

    StoryboardPlan plan(StoryboardWork work) {
        return work.getPlanJson() == null ? null : codec.read(work.getPlanJson(), StoryboardPlan.class);
    }

    void scripts(StoryboardWork work, BoardSequence sequence) {
        var scripts = sequence.published();
        work.setScriptsJson(codec.write(scripts));
        work.setScriptCount(scripts.stream().mapToInt(script -> script.beatIds().size()).sum());
    }

    List<DirectorScript> scripts(StoryboardWork work) {
        return work.getScriptsJson() == null ? List.of() : List.of(codec.read(work.getScriptsJson(), DirectorScript[].class));
    }
}
