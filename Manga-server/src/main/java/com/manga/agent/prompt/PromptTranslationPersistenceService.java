package com.manga.agent.prompt;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.entity.AssetVisual;
import com.manga.entity.StoryboardShot;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Objects;
import java.util.Optional;

/**
 * 负责业务表（{@code manga_asset_visual} 与 {@code manga_storyboard_shot}）中英文提示词译文的复用查询与安全回填，
 * 确保同一条提示词仅翻译一次即可永久复用。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PromptTranslationPersistenceService {

    /** 项目资产与视觉图片项仓储。 */
    private final ProjectAssetRepository assets;
    /** 分镜镜头仓储。 */
    private final StoryboardShotRepository shots;
    /** 快照反序列化编解码器。 */
    private final ChangeSetCodec codec;

    /**
     * 在英译中请求进入模型调用前，检查对应业务表记录是否已经持久化了与当前英文原稿严格匹配的中文译文。
     *
     * @param projectId 所属项目主键
     * @param request 互译请求
     * @return 若命中与当前英文原稿一致的持久化中文译文则返回之
     */
    @Transactional(readOnly = true)
    public Optional<String> findPersistedChinese(long projectId, PromptTranslateRequest request) {
        if (request == null
                || request.sourceLanguage() != PromptLanguage.EN
                || request.targetLanguage() != PromptLanguage.ZH
                || !StringUtils.hasText(request.sourceText())) {
            return Optional.empty();
        }
        String normalizedSource = request.sourceText().strip();
        Field field = request.field();
        if (field == Field.IMAGE_PROMPT || field == Field.IMAGE_NEGATIVE_PROMPT) {
            return findPersistedVisualChinese(projectId, request.visualId(), field, normalizedSource);
        }
        if (field == Field.VIDEO_PROMPT) {
            return findPersistedShotVideoChinese(projectId, request.shotId(), normalizedSource);
        }
        return Optional.empty();
    }

    /**
     * 在英译中任务完成并经执行围栏确认后，若业务表当前英文原稿仍未变动且中文译文为空，
     * 则自动将中文译文回填保存至对应表字段，避免覆盖人工保存的中文译文。
     *
     * @param projectId 所属项目主键
     * @param snapshotJson 持久化快照 JSON
     * @param translatedChinese 模型产出的中文译文
     */
    @Transactional(rollbackFor = Exception.class)
    public void backfillIfApplicable(Long projectId, String snapshotJson, String translatedChinese) {
        if (projectId == null || !StringUtils.hasText(snapshotJson) || !StringUtils.hasText(translatedChinese)) {
            return;
        }
        PromptDraftSnapshot snapshot;
        try {
            snapshot = codec.read(snapshotJson, PromptDraftSnapshot.class);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Skip translation backfill due to invalid snapshot JSON projectId={} reason={}",
                    projectId, exception.getMessage());
            return;
        }
        if (PromptDraftMode.resolve(snapshot.mode()) != PromptDraftMode.TRANSLATE) {
            return;
        }
        PromptTranslationContext translation = snapshot.translation();
        if (translation == null
                || translation.sourceLanguage() != PromptLanguage.EN
                || translation.targetLanguage() != PromptLanguage.ZH
                || !StringUtils.hasText(translation.sourceText())) {
            return;
        }
        String expectedEnglish = translation.sourceText().strip();
        String trimmedZh = translatedChinese.strip();
        Field field = translation.field();
        if ((field == Field.IMAGE_PROMPT || field == Field.IMAGE_NEGATIVE_PROMPT) && translation.visualId() != null) {
            backfillVisualChinese(projectId, translation.visualId(), field, expectedEnglish, trimmedZh);
        } else if (field == Field.VIDEO_PROMPT && translation.shotId() != null) {
            int updated = shots.backfillVideoPromptZh(projectId, translation.shotId(), expectedEnglish, trimmedZh);
            log.debug("Backfilled shot videoPromptZh projectId={} shotId={} updated={}",
                    projectId, translation.shotId(), updated);
        }
    }

    /** 读取已保存资产图片项中与英文原稿严格匹配的中文译文。 */
    private Optional<String> findPersistedVisualChinese(
            long projectId,
            Long visualId,
            Field field,
            String expectedEnglish) {
        if (visualId == null) {
            return Optional.empty();
        }
        Optional<AssetVisual> visualOpt = assets.findVisual(visualId);
        if (visualOpt.isEmpty()) {
            return Optional.empty();
        }
        AssetVisual visual = visualOpt.orElseThrow();
        if (assets.findAsset(projectId, visual.getProjectAssetId()).isEmpty()) {
            return Optional.empty();
        }
        String storedEnglish = field == Field.IMAGE_PROMPT ? visual.getPrompt() : visual.getNegativePrompt();
        String storedChinese = field == Field.IMAGE_PROMPT ? visual.getPromptZh() : visual.getNegativePromptZh();
        if (Objects.equals(stripOrNull(storedEnglish), expectedEnglish) && StringUtils.hasText(storedChinese)) {
            return Optional.of(storedChinese.strip());
        }
        return Optional.empty();
    }

    /** 读取已保存分镜镜头中与英文视频提示词严格匹配的中文译文。 */
    private Optional<String> findPersistedShotVideoChinese(long projectId, Long shotId, String expectedEnglish) {
        if (shotId == null) {
            return Optional.empty();
        }
        Optional<StoryboardShot> shotOpt = shots.findByProjectAndId(projectId, shotId);
        if (shotOpt.isEmpty()) {
            return Optional.empty();
        }
        StoryboardShot shot = shotOpt.orElseThrow();
        if (Objects.equals(stripOrNull(shot.getVideoPrompt()), expectedEnglish)
                && StringUtils.hasText(shot.getVideoPromptZh())) {
            return Optional.of(shot.getVideoPromptZh().strip());
        }
        return Optional.empty();
    }

    /** 校验资产归属当前项目后，按英文原稿乐观匹配条件回填资产图片中文译文列。 */
    private void backfillVisualChinese(
            long projectId,
            long visualId,
            Field field,
            String expectedEnglish,
            String translatedZh) {
        Optional<AssetVisual> visualOpt = assets.findVisual(visualId);
        if (visualOpt.isEmpty()) {
            return;
        }
        AssetVisual visual = visualOpt.orElseThrow();
        if (assets.findAsset(projectId, visual.getProjectAssetId()).isEmpty()) {
            return;
        }
        int updated = field == Field.IMAGE_PROMPT
                ? assets.backfillVisualPromptZh(visualId, expectedEnglish, translatedZh)
                : assets.backfillVisualNegativePromptZh(visualId, expectedEnglish, translatedZh);
        log.debug("Backfilled asset visual Chinese translation projectId={} visualId={} field={} updated={}",
                projectId, visualId, field, updated);
    }

    /** 安全去除字符串首尾空白。 */
    private static String stripOrNull(String value) {
        return value == null ? null : value.strip();
    }
}
