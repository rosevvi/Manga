package com.manga.agent.generation;

/** 视频生成的输入控制模式，与 Agnes Video 2.5 协议一一对应。 */
public enum VideoGenerationMode {
    /** 纯文生视频，不携带任何首尾帧或参考素材。 */
    TEXT("text"),
    /** 首尾帧控制模式，至少提供首帧或尾帧图，与普通参考素材互斥。 */
    KEYFRAME("keyframe"),
    /** 多模态参考模式，提供普通参考图和/或参考音频，与首尾帧互斥。 */
    REFERENCE("reference");

    private final String apiValue;

    VideoGenerationMode(String apiValue) {
        this.apiValue = apiValue;
    }

    /** 返回提交给 Agnes /v1/videos 接口的 mode 字段值。 */
    public String apiValue() {
        return apiValue;
    }
}
