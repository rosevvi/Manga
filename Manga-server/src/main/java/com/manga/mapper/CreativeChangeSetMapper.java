package com.manga.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.CreativeChangeSet;
import org.apache.ibatis.annotations.Param;

import java.util.List;
/** 查询不可变提案；并发修改统一受所属 Run 行锁保护。 */
public interface CreativeChangeSetMapper extends BaseMapper<CreativeChangeSet> {
    /** 更新状态、审批结果和已批准任务关联，保留冻结的提案内容。 */
    int updateState(@Param("value") CreativeChangeSet value);
    /** 查询一个步骤的唯一提案。 */
    CreativeChangeSet findByStep(@Param("stepId") String stepId);
    /** 查询 Run 下全部提案用于历史预览。 */
    List<CreativeChangeSet> findByRun(@Param("runId") String runId);
    /** 按认证用户与运行或会话范围分页查询，不返回执行中的草稿。 */
    List<CreativeChangeSet> findVisible(@Param("userId") long userId, @Param("runId") String runId,
            @Param("conversationId") String conversationId, @Param("beforeId") Long beforeId, @Param("limit") int limit);
    /** 查询已得出任务结果且仍等待恢复的提案，空 taskRunId 用于补偿扫描。 */
    List<String> findReadyProjectTaskApprovals(@Param("taskRunId") String taskRunId, @Param("limit") int limit);
    /** 查询当前用户在指定项目中待审批的提案所属 Run 标识列表。 */
    List<String> findPendingRunIds(@Param("userId") long userId, @Param("projectId") long projectId);
}
