package com.manga.agent.generation;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.entity.GenerationJob;
import com.manga.service.storage.GeneratedMediaFormat;
/** 外部媒体供应商 SPI；每次网络调用均在数据库事务外，恢复能力须明确声明。 */
public interface GenerationProvider {
    /** 稳定路由。 */ GenerationProviderKey key();
    /** 冻结提案的媒体类型，图片供应商使用默认值。 */
    default ChangeSetKind mediaKind() { return ChangeSetKind.IMAGE_GENERATION; }
    /** 是否可使用平台 jobId 安全重复提交。 */ boolean idempotentSubmission();
    /** 提交返回受理或同步完成结果；未知结果必须抛出 SUBMISSION_UNKNOWN。 */ GenerationSubmission submit(GenerationJob job);
    /** 查询供应商事实；无百分比时 progress 应为空。 */ GenerationSnapshot query(GenerationJob job);
    /** 返回取消后观察到的状态。未接入上游取消的供应商仍查询实际结果，由平台阻止发布。 */
    default GenerationSnapshot cancel(GenerationJob job) { return query(job); }
    /** 返回物理产物格式，现有同步供应商默认生成 PNG。 */
    default GeneratedMediaFormat format() { return GeneratedMediaFormat.PNG; }
    /** 是否支持按块流式落盘下载，避免大视频整文件驻留 JVM 堆内存。 */
    default boolean supportsStreamingDownload() { return false; }
    /** 远端文件型供应商按冻结引用转存（有界内存模式）。 */
    default byte[] download(GenerationJob job) { throw new GenerationException(GenerationError.PROTOCOL); }
    /** 远端大文件型供应商按冻结引用流式落盘到临时文件，由调用方在转存后清理。 */
    default DownloadedMediaFile downloadToFile(GenerationJob job) { throw new GenerationException(GenerationError.PROTOCOL); }
}
