package com.manga.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.dto.StoryboardVideoArtifact;
import com.manga.entity.GenerationJob;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;
/** 图片作业自定义 SQL，仅在 XML 中定义。 */
public interface GenerationJobMapper extends BaseMapper<GenerationJob> {
    /** 读取作业元数据，不加载媒体与配置快照。 */
    GenerationJob find(@Param("jobId") String jobId);
    /** 按数据库 BIGINT 主键批量读取轻量作业状态与进度，不加载大媒体列。 */
    List<GenerationJob> findSummariesByIds(@Param("ids") List<Long> ids);
    /** 按项目和业务 jobId 读取作业完整元数据及主键。 */
    GenerationJob findByProjectAndJobId(@Param("projectId") long projectId, @Param("jobId") String jobId);
    /** 必须先锁 Run，再锁 Job；不从锁定事务传出图片数据。 */
    GenerationJob lock(@Param("jobId") String jobId);
    /** 在锁定事务之外按有效租约和代次读取待转存的图片。 */
    String findMaterializationBase64(@Param("jobId") String jobId, @Param("owner") String owner,
            @Param("epoch") long epoch, @Param("now") LocalDateTime now);
    /** 有界查找无有效 worker 的到期作业。 */
    List<String> findDue(@Param("now") LocalDateTime now, @Param("limit") int limit);
    /** 查找同供应商下因并发满额被延后、且尚未取消的待提交作业标识。 */
    List<String> findDeferredPendingIds(@Param("provider") GenerationProviderKey provider,
            @Param("now") LocalDateTime now, @Param("limit") int limit);
    /** 将因并发延后的待提交作业的下次执行时间提前到当前时刻，便于立即重新竞争槽位。 */
    int markPendingDueNow(@Param("jobIds") List<String> jobIds,
            @Param("now") LocalDateTime now, @Param("actor") String actor);
    /** 不读取大媒体和配置快照的列表。 */
    List<GenerationJob> findVisible(@Param("userId") long userId, @Param("projectId") long projectId,
            @Param("runId") String runId, @Param("conversationId") String conversationId,
            @Param("beforeId") Long beforeId, @Param("limit") int limit,
            @Param("shotId") Long shotId, @Param("mediaKind") String mediaKind,
            @Param("publishedOnly") boolean publishedOnly);
    /** 一次取回每个镜头最近成功发布的视频。 */
    List<StoryboardVideoArtifact> findLatestStoryboardVideos(@Param("userId") long userId,
            @Param("projectId") long projectId, @Param("chapterId") Long chapterId,
            @Param("status") GenerationJobStatus status, @Param("mediaType") String mediaType);
    /** 查询需要跟随 Run 撤销采用权的作业。 */
    List<String> findByRun(@Param("runId") String runId);
    /** 串行化供应商并发准入。 */
    String lockCapacity(@Param("provider") GenerationProviderKey provider);
    /** 统计真实在途及未知作业，空用户表示供应商总量。 */
    int countInFlight(@Param("provider") GenerationProviderKey provider, @Param("userId") Long userId);
    /** 带 epoch 更新状态；仅在接收供应商结果或进入终态时写入图片列。 */
    int updateState(@Param("job") GenerationJob job, @Param("expectedEpoch") long expectedEpoch,
            @Param("replaceResult") boolean replaceResult);
    /** 在审批事务内创建唯一提交意图。 */
    int createSubmission(@Param("jobId") String jobId, @Param("actor") String actor);
    /** 与 Job 同锁推进投递状态，不独立重投未知请求。 */
    int updateSubmission(@Param("jobId") String jobId, @Param("status") String status, @Param("actor") String actor);
}

