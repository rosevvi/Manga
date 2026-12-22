package com.manga.repository;

import com.manga.common.enums.QcReviewerType;
import com.manga.common.enums.QcTargetType;
import com.manga.entity.StoryboardQcReview;
import com.manga.mapper.StoryboardQcReviewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 分镜质量控制审核记录持久化仓储（单表索引查询，零多表联查）。
 */
@Repository
@RequiredArgsConstructor
public class StoryboardQcRepository {

    private final StoryboardQcReviewMapper reviewMapper;

    /** 保存一条人工或 VLM 质量控制审核记录。 */
    public StoryboardQcReview insert(StoryboardQcReview review) {
        reviewMapper.insert(review);
        return review;
    }

    /** 查询指定镜头（可选指定目标）下的全部审核记录。 */
    public List<StoryboardQcReview> findByShot(long projectId, long shotId, QcTargetType targetType, Long targetId) {
        return reviewMapper.findByShot(projectId, shotId, targetType, targetId);
    }

    /** 查询指定镜头最近若干条候选视频审核记录（供同类缺陷熔断检测）。 */
    public List<StoryboardQcReview> findRecentTakeReviews(long projectId, long shotId, int limit) {
        return reviewMapper.findRecentTakeReviewsByShot(projectId, shotId, Math.max(1, limit));
    }

    /** 查询项目（及可选场次）下全部审核记录，供 VLM 混淆矩阵校准。 */
    public List<StoryboardQcReview> findByProjectAndScene(long projectId, Long sceneId, QcReviewerType reviewerType) {
        return reviewMapper.findByProjectAndScene(projectId, sceneId, reviewerType);
    }
}
