package com.manga.common.enums;

import com.manga.common.api.ResponseCode;

/** 定义项目与分镜模块的业务响应码。 */
public enum ProjectResponseCode implements ResponseCode {
    /** 项目不存在或无权访问。 */
    PROJECT_NOT_FOUND("PROJECT_NOT_FOUND", "项目不存在或无权访问"),
    /** 项目画面比例不受支持。 */
    PROJECT_ASPECT_RATIO_INVALID("PROJECT_ASPECT_RATIO_INVALID", "项目画面比例不受支持"),
    /** 项目画风预设不受支持。 */
    PROJECT_ART_STYLE_INVALID("PROJECT_ART_STYLE_INVALID", "项目画风预设不受支持"),
    /** 分镜镜头不存在或无权访问。 */
    STORYBOARD_SHOT_NOT_FOUND("STORYBOARD_SHOT_NOT_FOUND", "分镜不存在或无权访问"),
    /** 游客不能管理项目。 */
    GUEST_OPERATION_FORBIDDEN("GUEST_OPERATION_FORBIDDEN", "游客账号不能管理项目"),
    /** 分镜排序数据不一致。 */
    STORYBOARD_ORDER_INVALID("STORYBOARD_ORDER_INVALID", "分镜排序数据与当前项目不一致"),
    /** 剧本结构不符合当前版本契约。 */
    SCRIPT_INVALID("SCRIPT_INVALID", "剧本结构不符合要求"),
    /** 导演场次不存在或无权访问。 */
    STORYBOARD_SCENE_NOT_FOUND("STORYBOARD_SCENE_NOT_FOUND", "导演场次不存在或无权访问"),
    /** 分镜关键帧记录不存在或无权访问。 */
    STORYBOARD_FRAME_NOT_FOUND("STORYBOARD_FRAME_NOT_FOUND", "分镜关键帧不存在或无权访问"),
    /** 分镜候选视频记录不存在或无权访问。 */
    STORYBOARD_TAKE_NOT_FOUND("STORYBOARD_TAKE_NOT_FOUND", "分镜候选视频不存在或无权访问"),
    /** 媒体或驱动模式参数不符合当前约束。 */
    STORYBOARD_DIRECTING_INVALID("STORYBOARD_DIRECTING_INVALID", "分镜导演配置或媒体参数不合法"),
    /** 已触发重试次数、费用预算或同类缺陷熔断，禁止盲目继续重抽。 */
    STORYBOARD_QC_CIRCUIT_OPEN("STORYBOARD_QC_CIRCUIT_OPEN", "已触发质量与成本熔断保护，请按建议回退上游阶段修订"),
    /** 上一镜缺少可用末帧，无法执行跨镜末帧接续。 */
    STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE("STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE", "上一镜尚未采纳可接续的参考关键帧"),
    /** VLM 多模态质检模型不可用或调用失败。 */
    STORYBOARD_VLM_UNAVAILABLE("STORYBOARD_VLM_UNAVAILABLE", "未配置可用的多模态 VLM 模型或调用失败"),
    /** 场次对白记录不存在或无权访问。 */
    STORYBOARD_DIALOGUE_NOT_FOUND("STORYBOARD_DIALOGUE_NOT_FOUND", "场次对白不存在或无权访问"),
    /** 多轨时间线记录不存在或无权访问。 */
    STORYBOARD_TIMELINE_NOT_FOUND("STORYBOARD_TIMELINE_NOT_FOUND", "时间线不存在或无权访问"),
    /** TTS 语音合成模型未配置或调用失败。 */
    STORYBOARD_TTS_UNAVAILABLE("STORYBOARD_TTS_UNAVAILABLE", "未配置可用的语音合成服务或合成失败");

    /** 稳定业务编码。 */
    private final String code;
    /** 结果提示信息。 */
    private final String message;

    /** 初始化枚举项元数据。 */
    ProjectResponseCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    /** 返回响应编码。 */
    @Override
    public String code() {
        return code;
    }

    /** 返回响应描述。 */
    @Override
    public String message() {
        return message;
    }
}
