package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.agent.api.CreativeConversationHistory;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.dto.CreativeRunChildSummary;
import com.manga.dto.ProjectOverviewRunCounts;
import com.manga.entity.CreativeRun;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 提供 Creative Run 的所有权、幂等和加锁查询。
 */
public interface CreativeRunMapper extends BaseMapper<CreativeRun> {
    /** 只移动执行截止时间，不覆盖已被同事务事件推进的序号或投影水位。 */
    int updateDeadline(@Param("runId") String runId, @Param("deadline") LocalDateTime deadline, @Param("actor") String actor);
    /** 一次查询会话最近运行的消息与事实水位，避免逐运行回查。 */
    List<CreativeConversationHistory.ProjectionWatermark> projectionWatermarks(@Param("conversationId") String conversationId,
            @Param("limit") int limit);
    /** 用户项目内的章节和分镜手动任务分页。 */
    List<CreativeRun> findManual(@Param("userId") long userId, @Param("projectId") Long projectId,
            @Param("beforeId") Long beforeId, @Param("limit") int limit);
    /** 查询最新未结束的手动生成任务，不受历史游标限制。 */
    CreativeRun findActiveManual(@Param("userId") long userId, @Param("projectId") Long projectId);
    /** 查询用户是否有正在执行、排队或等待生成供应商的任务。 */
    boolean hasRunningTask(@Param("userId") long userId);
    /** 按业务目标读取最新手动任务，可限定终态。 */
    CreativeRun findLatestManualForTarget(@Param("userId") long userId, @Param("projectId") long projectId,
            @Param("targetId") long targetId, @Param("operationType") CreativeOperationType operationType,
            @Param("status") CreativeRunStatus status);
    /** 查询当前用户在指定项目中需要关注的任务（进行中、等待审批/作业及近期失败）。 */
    List<CreativeRun> findProjectAttentionRuns(@Param("userId") long userId, @Param("projectId") long projectId,
            @Param("failedSince") LocalDateTime failedSince, @Param("limit") int limit);
    /** 统计项目内用户的全部在途运行数。 */
    ProjectOverviewRunCounts countProjectLiveRuns(@Param("userId") long userId, @Param("projectId") long projectId);
    /** 查询尚有事件未投影的 Run，支持限定会话。 */
    List<String> findUnprojected(@Param("conversationId") String conversationId, @Param("limit") int limit);
    /** 查询会话的当前活动 Run。 */
    CreativeRun findActiveConversation(@Param("conversationId") String conversationId);
    /** 查询会话内全部运行标识，供事务内重建使用。 */
    List<String> findConversationRunIds(@Param("conversationId") String conversationId);
    /** 只更新投影游标，避免覆盖并发运行状态。 */
    int updateProjectionCursor(@Param("runId") String runId, @Param("sequence") long sequence, @Param("actor") String actor);

    /** 按稳定 Run 标识查询运行快照。 */
    CreativeRun findByRunId(@Param("runId") String runId);

    /** 查询用户拥有的指定 Run。 */
    CreativeRun findOwned(@Param("runId") String runId, @Param("userId") long userId);

    /** 按用户和请求标识查询已受理 Run。 */
    CreativeRun findByRequestId(@Param("userId") long userId, @Param("requestId") String requestId);

    /** 加行锁查询用户拥有的 Run，供状态迁移使用。 */
    CreativeRun lockOwned(@Param("runId") String runId, @Param("userId") long userId);

    /** 加行锁查询 Run，供事件序号分配使用。 */
    CreativeRun lockByRunId(@Param("runId") String runId);

    /** 查询挂在指定父任务下的全部子任务（按受理顺序升序）。 */
    List<CreativeRun> findChildren(@Param("parentRunId") String parentRunId, @Param("userId") long userId);

    /** 批量汇总多个父任务的下挂子任务数量与运行中数量。 */
    List<CreativeRunChildSummary> countChildrenByParentIds(
            @Param("parentRunIds") List<String> parentRunIds,
            @Param("userId") long userId);
}
