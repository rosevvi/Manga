package com.manga.service;

import com.manga.common.constant.ProjectConstants;
import com.manga.common.enums.ProjectMemberRole;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.exception.BusinessException;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.dto.ProjectCreateRequest;
import com.manga.dto.ProjectMemberResponse;
import com.manga.dto.ProjectResponse;
import com.manga.dto.ProjectUpdateRequest;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectMember;
import com.manga.repository.ProjectMemberRepository;
import com.manga.repository.ProjectRepository;
import com.manga.service.art.StyleHistory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/** 提供当前用户项目的查询和生命周期管理。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final ProjectWorkflowService workflowService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final ArtStylePresetService presets;
    private final StyleHistory styles;

    /** 查询当前用户可访问的项目列表。 */
    public List<ProjectResponse> findAll() {
        long userId = SecurityUtils.requireCurrentUserId();
        var names = presets.names();
        return projectRepository.findAllAccessibleBy(userId).stream()
                .map(project -> toResponse(project, names.get(project.getArtStyle()))).toList();
    }

    /** 查询当前用户可访问的项目详情。 */
    public ProjectResponse findById(long projectId) {
        long userId = SecurityUtils.requireCurrentUserId();
        MangaProject project = requireAccessibleProject(projectId, userId);
        if (Objects.isNull(project.getWorkflowStage())) {
            project.setWorkflowStage(workflowService.getOrCreate(projectId, SecurityUtils.requireCurrentUsername()).getCurrentStage());
        }
        return toResponse(project);
    }

    /** 查询当前用户可访问的项目成员。 */
    public List<ProjectMemberResponse> findMembers(long projectId) {
        long ownerUserId = SecurityUtils.requireCurrentUserId();
        requireOwnedProject(projectId, ownerUserId);
        return projectMemberRepository.findMembersByProject(projectId).stream().map(this::toMemberResponse).toList();
    }

    /** 返回项目可选画风预设。 */
    public List<ArtStylePresetResponse> findArtStylePresets(Long projectId) {
        String current = projectId == null ? null : requireAccessibleProject(projectId, SecurityUtils.requireCurrentUserId()).getArtStyle();
        return presets.choices(current);
    }

    /** 创建项目并建立所有者成员关系。 */
    @Transactional
    public ProjectResponse create(ProjectCreateRequest request) {
        long ownerUserId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        MangaProject project = MangaProject.builder()
                .ownerUserId(ownerUserId)
                .name(request.name().trim())
                .description(normalize(request.description()))
                .coverUrl(normalize(request.coverUrl()))
                .genre(normalize(request.genre()))
                .visualTheme(normalize(request.visualTheme()))
                .aspectRatio(resolveAspectRatio(request.aspectRatio()))
                .visibilityScope(request.visibilityScope() == null
                        ? ProjectVisibilityScope.PRIVATE
                        : request.visibilityScope())
                .status(request.status() == null ? ProjectStatus.DRAFT : request.status())
                .artStyle(resolveArtStyle(request.artStyle(), null))
                .artStyleDescription(normalize(request.artStyleDescription()))
                .artStyleImagePrompt(normalize(request.artStyleImagePrompt()))
                .artStyleImageUrl(normalize(request.artStyleImageUrl()))
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        projectRepository.create(project);
        styles.recordSettings(project);
        projectMemberRepository.create(ProjectMember.builder()
                .projectId(project.getId())
                .userId(ownerUserId)
                .role(ProjectMemberRole.OWNER)
                .createdBy(actor)
                .updatedBy(actor)
                .build());
        project.setWorkflowStage(workflowService.getOrCreate(project.getId(), actor).getCurrentStage());
        log.info("Project created projectId={} ownerUserId={}", project.getId(), ownerUserId);
        return toResponse(requireOwnedProject(project.getId(), ownerUserId));
    }

    /** 更新当前用户拥有的项目。 */
    @Transactional
    public ProjectResponse update(long projectId, ProjectUpdateRequest request) {
        long ownerUserId = SecurityUtils.requireCurrentUserId();
        updateForUser(projectId, ownerUserId, SecurityUtils.requireCurrentUsername(), request);
        return toResponse(requireOwnedProject(projectId, ownerUserId));
    }

    /** 应用已审批的项目设置，沿用页面写入和审计规则。 */
    @Transactional
    public void updateForUser(long projectId, long ownerUserId, String actor, ProjectUpdateRequest request) {
        revisionService.edit(projectId, ownerUserId, null, actor);
        var current = requireOwnedProject(projectId, ownerUserId);
        MangaProject project = MangaProject.builder()
                .id(projectId)
                .name(request.name().trim())
                .description(normalize(request.description()))
                .coverUrl(normalize(request.coverUrl()))
                .genre(normalize(request.genre()))
                .visualTheme(normalize(request.visualTheme()))
                .aspectRatio(resolveAspectRatio(request.aspectRatio()))
                .visibilityScope(request.visibilityScope() == null
                        ? ProjectVisibilityScope.PRIVATE
                        : request.visibilityScope())
                .status(request.status() == null ? ProjectStatus.DRAFT : request.status())
                .artStyle(resolveArtStyle(request.artStyle(), current.getArtStyle()))
                .artStyleDescription(normalize(request.artStyleDescription()))
                .artStyleImagePrompt(normalize(request.artStyleImagePrompt()))
                .artStyleImageUrl(normalize(request.artStyleImageUrl()))
                .updatedBy(actor)
                .build();
        projectRepository.update(project, ownerUserId);
        styles.recordSettings(project);
        log.info("Project updated projectId={} ownerUserId={} status={}",
                projectId, ownerUserId, project.getStatus());
    }

    /** 验证项目设置中的领域选项，供审批草稿使用。 */
    public void validateSettings(ProjectUpdateRequest request, String currentStyle) {
        resolveAspectRatio(request.aspectRatio());
        resolveArtStyle(request.artStyle(), currentStyle);
    }

    /** 删除当前用户拥有的项目。 */
    @Transactional
    public void delete(long projectId) {
        long ownerUserId = SecurityUtils.requireCurrentUserId();
        revisionService.lock(projectId, ownerUserId);
        requireOwnedProject(projectId, ownerUserId);
        projectRepository.delete(projectId);
        log.info("Project deleted projectId={} ownerUserId={}", projectId, ownerUserId);
    }

    /** 查询并校验当前用户拥有的项目。 */
    public MangaProject requireOwnedProject(long projectId, long ownerUserId) {
        return projectRepository.findOwnedById(projectId, ownerUserId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.PROJECT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    /** 查询并校验当前用户可访问的项目。 */
    public MangaProject requireAccessibleProject(long projectId, long userId) {
        return projectRepository.findAccessibleById(projectId, userId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.PROJECT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    /** 将项目转换为详情响应。 */
    private ProjectResponse toResponse(MangaProject project) {
        var preset = presets.find(project.getArtStyle());
        return toResponse(project, preset == null ? null : preset.getName());
    }

    private ProjectResponse toResponse(MangaProject project, String styleName) {
        return new ProjectResponse(
                project.getId(), project.getName(), project.getDescription(), project.getCoverUrl(), project.getGenre(), project.getVisualTheme(),
                project.getAspectRatio(), project.getVisibilityScope(), project.getStatus(),
                project.getWorkflowStage() == null ? ProjectWorkflowStage.SCRIPT : project.getWorkflowStage(),
                project.getArtStyle(), styleName, project.getArtStyleDescription(),
                project.getArtStyleImagePrompt(), project.getArtStyleImageUrl(),
                project.getCreatedAt(), project.getUpdatedAt(),
                mediaStorageService.previewUserImage(project.getCoverUrl(), project.getOwnerUserId()),
                mediaStorageService.previewUserImage(project.getArtStyleImageUrl(), project.getOwnerUserId()),
                project.getStyleAnchorVisualId());
    }

    /** 将项目成员转换为响应对象。 */
    private ProjectMemberResponse toMemberResponse(ProjectMember member) {
        return new ProjectMemberResponse(
                member.getId(), member.getProjectId(), member.getUserId(), member.getUsername(), member.getDisplayName(),
                member.getRole(), member.getCreatedAt(), member.getUpdatedAt());
    }

    /** 解析项目画面比例并提供默认值。 */
    private String resolveAspectRatio(String value) {
        String aspectRatio = normalize(value);
        if (aspectRatio == null) {
            return ProjectConstants.DEFAULT_ASPECT_RATIO;
        }
        if (!ProjectConstants.SUPPORTED_ASPECT_RATIOS.contains(aspectRatio)) {
            throw new BusinessException(
                    ProjectResponseCode.PROJECT_ASPECT_RATIO_INVALID,
                    ProjectConstants.PROJECT_ASPECT_RATIO_INVALID,
                    HttpStatus.BAD_REQUEST);
        }
        return aspectRatio;
    }

    /** 已使用停用媒介的项目允许保留原选择。 */
    private String resolveArtStyle(String value, String current) {
        String artStyle = normalize(value);
        if (artStyle == null || ProjectConstants.CUSTOM_ART_STYLE_KEY.equals(artStyle)) {
            return artStyle;
        }
        var preset = presets.find(artStyle);
        if (preset == null || (!preset.isEnabled() && !artStyle.equals(current))) {
            throw new BusinessException(
                    ProjectResponseCode.PROJECT_ART_STYLE_INVALID,
                    ProjectConstants.PROJECT_ART_STYLE_INVALID,
                    HttpStatus.BAD_REQUEST);
        }
        return preset.getStyleKey();
    }

    /** 去除字符串首尾空白并处理空值。 */
    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
