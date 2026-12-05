package com.manga.controller;

import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.agent.prompt.PromptDraftService.Result;
import com.manga.agent.prompt.PromptTranslateRequest;
import com.manga.common.api.ApiResponse;
import com.manga.common.constant.OpenApiConstants;
import com.manga.common.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 在剧本或分镜表单中提交和查询单字段 AI 草稿。 */
@RestController
@Validated
@RequestMapping("/api/v1/projects/{projectId}/prompt-drafts")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "提示词草稿")
@SecurityRequirement(name = OpenApiConstants.BEARER_AUTH_SCHEME)
public class PromptDraftController {
    private final PromptDraftService drafts;

    /** 受理当前表单草稿以及项目内上下文。 */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "生成图片或分镜字段草稿")
    public ApiResponse<Result> start(@PathVariable @Positive long projectId, @Valid @RequestBody PromptDraftRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        var result = drafts.start(projectId, userId, request);
        log.info("Prompt draft accepted projectId={} userId={} field={} runId={}", projectId, userId, request.field(), result.runId());
        return ApiResponse.success(result);
    }

    /** 受理提示词中英互译任务，用于英文主提示词与中文阅读/编辑视图之间的保真切换。 */
    @PostMapping("/translate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "中英互译提示词")
    public ApiResponse<Result> translate(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody PromptTranslateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        var result = drafts.startTranslation(projectId, userId, request);
        log.info("Prompt translation accepted projectId={} userId={} field={} {}->{} runId={}",
                projectId, userId, request.field(), request.sourceLanguage(), request.targetLanguage(), result.runId());
        return ApiResponse.success(result);
    }

    /** 只返回当前用户可见的对应项目草稿。 */
    @GetMapping("/{runId}")
    @Operation(summary = "查询提示词草稿")
    public ApiResponse<Result> find(@PathVariable @Positive long projectId, @PathVariable String runId) {
        return ApiResponse.success(drafts.find(projectId, SecurityUtils.requireCurrentUserId(), runId));
    }
}
