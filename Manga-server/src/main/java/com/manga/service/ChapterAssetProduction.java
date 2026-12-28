package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.execution.ClaimedCreativeStep;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.execution.CreativeStepLifecycleService;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.common.exception.BusinessException;
import com.manga.dto.*;
import com.manga.entity.AssetVariant;
import com.manga.entity.ChapterAssetWork;
import com.manga.entity.StoryChapter;
import com.manga.mapper.ChapterAssetWorkMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;

import static com.manga.common.exception.BusinessException.conflict;

/** 先登记整章身份与出场依据，再逐个保存形态。模型调用在事务外完成。 */
@Service
@RequiredArgsConstructor
public class ChapterAssetProduction {
    private final ChapterAssetWorkMapper progress;
    private final ProjectTimeline timeline;
    private final StoryOverviewService overviews;
    private final StoryWorkspace workspace;
    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final ProjectArtStyleResolver styles;
    private final AssetDesignService assets;
    private final StoryAgentClient agents;
    private final ChangeSetCodec codec;
    private final CreativeStepLifecycleService lifecycle;
    private final TransactionTemplate transactions;

    public String execute(ClaimedCreativeStep step, long chapterId) {
        var work = progress.selectById(chapterId);
        if (work == null || !step.runId().equals(work.getRunId())) throw conflict("章节任务已更新");
        try {
            var story = workspace.require(chapterId);
            if (!workspace.ready(story) || work.getStoryVersion() != story.getVersion()) {
                throw conflict("制作稿已更新，请重新识别资产");
            }
            var script = "OPTIMIZED".equals(story.getProductionMode()) ? workspace.script(workspace.edition(story)) : null;
            if (work.getIdentifiedAt() == null) identify(step, work, story, script);
            if (work.getFinishedAt() == null && lifecycle.canContinue(step)) design(step, work, story, script);
            return "本章已识别 %d 项资产，已补充 %d 份视觉设定。".formatted(work.getAssetCount(), work.getDesignDone());
        } catch (BusinessException error) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, error.getMessage(), error);
        } catch (ChangeSetCorruptedException error) {
            throw new AgentRuntimeException(CreativeErrorCode.STEP_RESULT_REQUIRED, "模型结果不符合资产结构，请重试", error);
        }
    }

    private void identify(ClaimedCreativeStep step, ChapterAssetWork work, StoryChapter story, ProductionScript script) {
        long projectId = step.projectId();
        long chapterId = work.getChapterId();
        var request = agents.prepare(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR, step.userId());
        work.setRecognitionModel(request.model());
        work.setStartedAt(LocalDateTime.now());
        checkpoint(work);
        var chapter = revisions.chapter(projectId, chapterId);
        var input = new LinkedHashMap<String, Object>();
        input.put("projectName", projects.requireOwnedProject(projectId, step.userId()).getName());
        input.put("chapterTitle", chapter.getTitle());
        input.put("overview", overviews.through(story));
        input.put("script", script == null ? chapter.getRawContent() : script);
        input.put("catalog", assets.catalog(projectId, step.userId()));
        request.thoughts = timeline.thoughts(step.runId(), AgentProfileKey.CHAPTER_ASSET_EXTRACTOR, null);
        var response = agents.complete(request, codec.write(input));
        var result = codec.read(response.toString(), AssetRecognition.class);
        if (!lifecycle.canContinue(step)) return;
        transactions.executeWithoutResult(tx -> {
            work.setAssetCount(assets.identify(projectId, chapterId, step.userId(), work.getStoryVersion(), result));
            work.setIdentifiedAt(LocalDateTime.now());
            checkpoint(work);
        });
    }

    private void design(ClaimedCreativeStep step, ChapterAssetWork work, StoryChapter story, ProductionScript script) {
        var pending = assets.pending(step.projectId(), work.getChapterId(), step.userId());
        work.setDesignTotal(work.getDesignDone() + pending.size());
        if (!pending.isEmpty()) {
            var request = agents.prepare(AgentProfileKey.ASSET_VISUAL_DESIGNER, step.userId());
            var project = projects.requireOwnedProject(step.projectId(), step.userId());
            var medium = styles.resolve(project);
            var input = new LinkedHashMap<String, Object>();
            input.put("projectName", project.getName());
            input.put("overview", overviews.through(story));
            input.put("medium", medium == null ? null : medium.corePromptZh());
            input.put("theme", project.getVisualTheme());
            input.put("world", project.getWorldVisualBibleJson());
            work.setDesignModel(request.model());
            work.setDesignStartedAt(LocalDateTime.now());
            // 常态完成后重新读取一次，其他形态才能继承刚保存的设定。
            for (boolean base : List.of(true, false)) {
                if (!base) pending = assets.pending(step.projectId(), work.getChapterId(), step.userId());
                for (var item : pending) {
                    if (base != AssetVariant.BASE.equals(item.stateName())) continue;
                    if (!lifecycle.canContinue(step)) return;
                    work.setTargetLabel(item.displayName() + " · " + item.stateName());
                    checkpoint(work);
                    input.put("asset", item);
                    if (script != null) input.put("scenes", scenes(script, item));
                    request.thoughts = timeline.thoughts(step.runId(), AgentProfileKey.ASSET_VISUAL_DESIGNER, work.getTargetLabel());
                    var reply = agents.complete(request, codec.write(input));
                    var result = codec.read(reply.toString(), AssetDesignResult.class);
                    if (!lifecycle.canContinue(step)) return;
                    transactions.executeWithoutResult(tx -> {
                        assets.publish(step.projectId(), work.getChapterId(), step.userId(), work.getStoryVersion(), item, result);
                        work.setDesignDone(work.getDesignDone() + 1);
                        checkpoint(work);
                    });
                }
            }
        }
        work.setTargetLabel(null);
        work.setFinishedAt(LocalDateTime.now());
        checkpoint(work);
    }

    private void checkpoint(ChapterAssetWork work) {
        if (progress.checkpoint(work) == 1) timeline.assets(work);
    }

    private List<ScriptScene> scenes(ProductionScript script, AssetDesignInput item) {
        var ids = item.occurrences().stream().map(AssetOccurrence::sceneId).toList();
        return script.scenes().stream().filter(scene -> ids.contains(scene.id())).toList();
    }
}
