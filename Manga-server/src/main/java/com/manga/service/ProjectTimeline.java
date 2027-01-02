package com.manga.service;

import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.BuiltInAgentProfileSource;
import com.manga.common.enums.ProjectTurnKind;
import com.manga.common.enums.StoryStatus;
import com.manga.dto.StoryStage;
import com.manga.entity.ChapterAssetWork;
import com.manga.entity.CreativeRun;
import com.manga.entity.ProjectModelThought;
import com.manga.entity.ProjectTurn;
import com.manga.entity.ProjectTurnStage;
import com.manga.mapper.ProjectTurnMapper;
import com.manga.mapper.ProjectTurnStageMapper;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

import static com.manga.agent.profile.AgentProfileKey.ASSET_VISUAL_DESIGNER;
import static com.manga.agent.profile.AgentProfileKey.CHAPTER_ASSET_EXTRACTOR;
import static com.manga.common.enums.StoryStatus.*;

/** 在业务提交事务里写下用户的真实操作。自动接手的岗位归入原轮次，不向对话模型重复发送提示词。 */
@Service
@RequiredArgsConstructor
public class ProjectTimeline {
    private final ProjectTurnMapper turns;
    private final ProjectTurnStageMapper stages;
    private final BuiltInAgentProfileSource profiles;
    private final ProjectRevisionService revisions;
    private final ProjectAssetRepository assets;

    public long submit(long projectId, long userId, ProjectTurnKind kind, String content) {
        return create(projectId, userId, kind, content, null, null);
    }

    public long imported(long projectId, long userId, long taskId, String content) {
        return create(projectId, userId, ProjectTurnKind.IMPORT, content, taskId, null);
    }

    public Long importTurnId(long taskId) {
        return turns.importTurnId(taskId);
    }

    public Long chatTurnId(String runId) {
        return turns.chatTurnId(runId);
    }

    private long create(long projectId, long userId, ProjectTurnKind kind, String content, Long taskId, String runId) {
        var turn = new ProjectTurn();
        turn.setProjectId(projectId);
        turn.setUserId(userId);
        turn.setKind(kind);
        turn.setContent(content);
        turn.setTaskId(taskId);
        turn.setRunId(runId);
        turns.insert(turn);
        return turn.getId();
    }

    public void stage(Long turnId, long chapterId, String title, AgentProfileKey key, StoryStage state, String summary) {
        if (turnId == null) return;
        var row = chapterStage(turnId, chapterId, title, key);
        row.setStatus(state.status().name());
        row.setModel(state.model());
        row.setSummary(summary);
        row.setErrorMessage(state.error());
        row.setStartedAt(state.startedAt());
        row.setFinishedAt(state.finishedAt());
        if (state.status() == PENDING) stages.insert(row);
        else stages.saveStory(row);
    }

    private ProjectTurnStage chapterStage(long turnId, long chapterId, String title, AgentProfileKey key) {
        var row = new ProjectTurnStage();
        row.setTurnId(turnId);
        row.setChapterId(chapterId);
        row.setChapterTitle(title);
        row.setStageKey(key.code());
        row.setAgent(profiles.require(key).displayName());
        return row;
    }

    public void review(long turnId, StoryStage state, String summary) {
        projectStage(turnId, "review", "画风对比", state, summary);
    }

    void projectStage(long turnId, String key, String agent, StoryStage state, String summary) {
        var row = new ProjectTurnStage();
        row.setTurnId(turnId);
        row.setStageKey(key);
        row.setAgent(agent);
        row.setModel(state.model());
        row.setStatus(state.status().name());
        row.setSummary(summary);
        row.setErrorMessage(state.error());
        row.setStartedAt(state.startedAt());
        row.setFinishedAt(state.finishedAt());
        if (state.status() == RUNNING) stages.insert(row);
        else stages.saveStory(row);
    }

    public Consumer<String> output(long turnId, int callNumber, String label) {
        return content -> turns.saveOutput(turnId, callNumber, label, content);
    }

    public Consumer<String> thoughts(Long turnId, Long chapterId, String stageKey, String label) {
        return thoughts(turnId, chapterId, null, stageKey, label);
    }

    public Consumer<String> thoughts(String runId, AgentProfileKey key, String label) {
        return thoughts(null, null, runId, key.code(), label);
    }

    /** 只在供应商实际提供分析时创建记录。同一请求的流式片段合并到同一条。 */
    private Consumer<String> thoughts(Long turnId, Long chapterId, String runId, String stageKey, String label) {
        var thought = new ProjectModelThought();
        thought.setLabel(label);
        return delta -> {
            thought.setText(delta);
            if (thought.getId() == null) {
                var stage = stages.thoughtStage(turnId, chapterId, runId, stageKey);
                if (stage == null) return;
                thought.setStageId(stage);
                stages.startThought(thought);
            } else {
                stages.appendThought(thought);
            }
        };
    }

    public void stop(Long turnId, long chapterId, String reason) {
        if (turnId != null) stages.stop(turnId, chapterId, reason);
    }

    public void note(Long turnId, long chapterId, String title, String agent, String summary) {
        var row = new ProjectTurnStage();
        row.setTurnId(turnId);
        row.setChapterId(chapterId);
        row.setChapterTitle(title);
        row.setStageKey("edit");
        row.setAgent(agent);
        row.setStatus(COMPLETED.name());
        row.setSummary(summary);
        row.setFinishedAt(LocalDateTime.now());
        stages.insert(row);
    }

    public void admitted(CreativeRun run, String instruction, Long parentTurnId) {
        if (run.getProjectId() == null) return;
        switch (run.getOperationType()) {
            case ASSISTANT_CHAT -> create(run.getProjectId(), run.getUserId(), ProjectTurnKind.ASSISTANT_CHAT,
                    instruction, null, run.getRunId());
            case EXTRACT_CHAPTER_ASSETS -> {
                var chapter = revisions.chapter(run.getProjectId(), run.getTargetId());
                long turnId = parentTurnId != null ? parentTurnId : create(run.getProjectId(), run.getUserId(),
                        ProjectTurnKind.EXTRACT_CHAPTER_ASSETS, "《" + chapter.getTitle() + "》" + instruction, null, run.getRunId());
                for (var key : List.of(CHAPTER_ASSET_EXTRACTOR, ASSET_VISUAL_DESIGNER)) {
                    var row = chapterStage(turnId, chapter.getId(), chapter.getTitle(), key);
                    row.setStatus(PENDING.name());
                    row.setRunId(run.getRunId());
                    stages.insert(row);
                }
            }
            case GENERATE_ASSET_IMAGE -> image(run, parentTurnId);
        }
    }

    private void image(CreativeRun run, Long parentTurnId) {
        var visual = assets.findVisual(run.getTargetId()).orElseThrow();
        var asset = assets.findAsset(run.getProjectId(), visual.getProjectAssetId()).orElseThrow();
        String subject = asset.getDisplayName();
        if (visual.getDisplayName() != null && !visual.getDisplayName().isBlank()) subject += " · " + visual.getDisplayName();
        long turnId = parentTurnId != null ? parentTurnId : create(run.getProjectId(), run.getUserId(),
                ProjectTurnKind.GENERATE_ASSET_IMAGE, "生成图片「" + subject + "」\n" + visual.getPrompt(), null, run.getRunId());
        var row = new ProjectTurnStage();
        row.setTurnId(turnId);
        row.setStageKey("image");
        row.setRunId(run.getRunId());
        row.setAgent("图片生成");
        row.setStatus(PENDING.name());
        row.setModel(visual.getModelName());
        row.setSummary(subject + " · " + visual.getImageWidth() + " × " + visual.getImageHeight());
        stages.insert(row);
    }

    public void resumeDesign(ChapterAssetWork work) {
        update(work.getRunId(), CHAPTER_ASSET_EXTRACTOR, COMPLETED, work.getRecognitionModel(), null, null,
                "沿用上次识别的 " + work.getAssetCount() + " 项资产");
    }

    /** 形态可分别完成或中断，每次只刷新正在交接的岗位。 */
    public void assets(ChapterAssetWork work) {
        if (work.getDesignStartedAt() == null && work.getFinishedAt() == null) {
            var recognition = work.getIdentifiedAt() == null ? RUNNING : COMPLETED;
            update(work.getRunId(), CHAPTER_ASSET_EXTRACTOR, recognition, work.getRecognitionModel(),
                    work.getStartedAt(), work.getIdentifiedAt(),
                    recognition == COMPLETED ? "已识别 " + work.getAssetCount() + " 项资产" : "比对制作稿和项目已有资产");
        }
        if (work.getIdentifiedAt() == null) return;
        var state = work.getFinishedAt() != null ? (work.getDesignTotal() == 0 ? SKIPPED : COMPLETED)
                : work.getDesignStartedAt() == null ? PENDING : RUNNING;
        String summary = switch (state) {
            case COMPLETED -> "已完成 " + work.getDesignDone() + " 份形态设定";
            case SKIPPED -> "没有需要补充的形态设定";
            case RUNNING -> "已完成 " + work.getDesignDone() + "/" + work.getDesignTotal() + " · " + work.getTargetLabel();
            default -> "等待补充视觉设定";
        };
        update(work.getRunId(), ASSET_VISUAL_DESIGNER, state, work.getDesignModel(),
                work.getDesignStartedAt(), work.getFinishedAt(), summary);
    }

    private void update(String runId, AgentProfileKey key, StoryStatus status, String model,
                        LocalDateTime start, LocalDateTime end, String summary) {
        var item = new ProjectTurnStage();
        item.setRunId(runId);
        item.setStageKey(key.code());
        item.setStatus(status.name());
        item.setModel(model);
        item.setStartedAt(start);
        item.setFinishedAt(end);
        item.setSummary(summary);
        stages.updateRunStage(item);
    }
}
