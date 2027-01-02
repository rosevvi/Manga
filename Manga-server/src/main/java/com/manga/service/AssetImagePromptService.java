package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectTurnKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetImagePromptRequest;
import com.manga.dto.AssetImagePromptResult;
import com.manga.dto.StoryStage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static com.manga.agent.profile.AgentProfileKey.ASSET_VISUAL_DESIGNER;
import static com.manga.common.enums.StoryStatus.*;
import static com.manga.common.exception.BusinessException.conflict;
import static com.manga.dto.ProjectAssetContracts.IMAGE_PROMPT_MAX_LENGTH;
import static org.springframework.util.StringUtils.hasText;

/** 单图试作使用视觉设定师的文本模型，独立于批量设定的输出格式和写入流程。 */
@Service
@RequiredArgsConstructor
public class AssetImagePromptService {
    private final ProjectService projects;
    private final ProjectAssetService assets;
    private final AssetDesignContext designContext;
    private final AssetVariants variants;
    private final StoryAgentClient agents;
    private final ProjectTimeline timeline;
    private final ChangeSetCodec codec;
    private String systemPrompt;

    @Value("classpath:prompts/asset-image-prompt.md")
    void loadPrompt(Resource resource) throws IOException {
        systemPrompt = resource.getContentAsString(StandardCharsets.UTF_8);
    }

    public AssetImagePromptResult generate(long projectId, long assetId, long userId, AssetImagePromptRequest draft) {
        var project = projects.requireOwnedProject(projectId, userId);
        var asset = assets.requireAsset(projectId, assetId);
        if (asset.getAssetKind() != draft.visualKind().getAssetKind()) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        }
        var input = designContext.input(project);
        input.put("assetKind", asset.getAssetKind());
        input.put("sceneRealityType", asset.getSceneRealityType());
        input.put("fields", assets.fields(asset));
        input.put("visualKind", draft.visualKind());
        input.put("view", draft.visualKind().getDisplayName());
        input.put("imageName", draft.displayName());
        input.put("instruction", draft.instruction());
        input.put("references", AssetReferenceRole.promptUses(draft.referenceRoles()));

        var request = agents.prepare(ASSET_VISUAL_DESIGNER, userId);
        String key = ASSET_VISUAL_DESIGNER.code();
        String agent = request.profile.displayName();
        String subject = asset.getDisplayName() + " · " + draft.visualKind().getDisplayName();
        long turn = timeline.submit(projectId, userId, ProjectTurnKind.IMAGE_PROMPT, "生成「" + subject + "」的图片提示词"
                + (hasText(draft.instruction()) ? "\n" + draft.instruction().strip() : ""));
        var started = LocalDateTime.now();
        timeline.projectStage(turn, key, agent, new StoryStage(RUNNING, request.model(), started, null, null), "正在撰写单图提示词");
        request.thoughts = timeline.thoughts(turn, null, key, subject);
        AssetImagePromptResult result;
        try {
            var reply = agents.complete(request, codec.write(input), false, systemPrompt);
            var text = reply.path("prompt");
            if (!text.isTextual() || text.asText().isBlank()) throw conflict("模型未返回图片提示词，请重试");
            String prompt = text.asText().strip();
            if (prompt.length() > IMAGE_PROMPT_MAX_LENGTH) throw conflict("生成的提示词过长，请精简要求后重试");
            // 生成后才在本地匹配名称，不把形态档案作为创作输入。
            String target = reply.path("stateName").asText("").strip();
            Long variantId = target.isEmpty() ? null : variants.group(List.of(asset)).getOrDefault(assetId, List.of())
                    .stream().filter(state -> state.getStateName().equals(target))
                    .map(state -> state.getId()).findFirst().orElse(null);
            result = new AssetImagePromptResult(prompt, variantId);
        } catch (RuntimeException failure) {
            String message = failure instanceof BusinessException ? failure.getMessage() : "生成图片提示词失败";
            timeline.projectStage(turn, key, agent, new StoryStage(FAILED, request.model(), started, LocalDateTime.now(), message), null);
            throw failure;
        }
        timeline.projectStage(turn, key, agent, new StoryStage(COMPLETED, request.model(), started, LocalDateTime.now(), null),
                "已生成「" + subject + "」的图片提示词，共 " + result.prompt().length() + " 字");
        return result;
    }
}
