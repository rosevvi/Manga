package com.manga.mapper;

import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface StudioMapper {
    String draft(long projectId, String key);
    void saveDraft(long projectId, String key, String document);
    void saveUpload(long visualId, CreativeArtifact artifact);
    List<CreativeArtifact> candidates(long projectId, long visualId);
    List<GenerationJob> visualJobs(long projectId, long visualId);
}
