package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ScriptChapterAssetRef;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 章节与项目资产的可复用关联。 */
public interface ScriptChapterAssetRefMapper extends BaseMapper<ScriptChapterAssetRef> {
    List<ScriptChapterAssetRef> findByChapter(long chapterId);
    void keep(@Param("chapterId") long chapterId, @Param("assetId") long assetId);
    void clearEvidence(long id);
}
