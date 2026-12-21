package com.manga.agent.generation;

/**
 * 内部控制异常：在素材上传间隙或正式提交生成请求前检测到作业已取消时快速跳出提交流程，
 * 由供应商捕获并收敛为 {@link GenerationJobStatus#CANCELLED}，不向外部模型发起计费请求。
 */
final class GenerationSubmissionAbortedException extends RuntimeException {

    /** 创建作业提交前中止的内部信号异常。 */
    GenerationSubmissionAbortedException() {
        super("Generation submission aborted because cancellation was requested");
    }
}
