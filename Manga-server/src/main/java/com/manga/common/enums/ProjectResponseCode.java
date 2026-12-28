package com.manga.common.enums;

import com.manga.common.api.ResponseCode;

/** 定义项目模块的业务响应码。 */
public enum ProjectResponseCode implements ResponseCode {
    /** 项目不存在或无权访问。 */
    PROJECT_NOT_FOUND("PROJECT_NOT_FOUND", "项目不存在或无权访问"),
    /** 项目画面比例不受支持。 */
    PROJECT_ASPECT_RATIO_INVALID("PROJECT_ASPECT_RATIO_INVALID", "项目画面比例不受支持"),
    /** 项目画风预设不受支持。 */
    PROJECT_ART_STYLE_INVALID("PROJECT_ART_STYLE_INVALID", "项目画风预设不受支持"),
    ART_STYLE_NOT_FOUND("ART_STYLE_NOT_FOUND", "画面媒介不存在"),
    ART_STYLE_DUPLICATE("ART_STYLE_DUPLICATE", "画面媒介名称已存在"),
    IMAGE_VIEW_NOT_FOUND("IMAGE_VIEW_NOT_FOUND", "图片视图模板不存在"),
    IMAGE_VIEW_DUPLICATE("IMAGE_VIEW_DUPLICATE", "当前图片类型已有同名视图模板"),
    ART_STYLE_IN_USE("ART_STYLE_IN_USE", "已有项目使用此媒介，可将其停用"),
    /** 游客不能管理项目。 */
    GUEST_OPERATION_FORBIDDEN("GUEST_OPERATION_FORBIDDEN", "游客账号不能管理项目"),
    /** 剧本结构不符合当前版本契约。 */
    SCRIPT_INVALID("SCRIPT_INVALID", "剧本结构不符合要求"),
    PROJECT_CONFLICT("PROJECT_CONFLICT", "项目状态已变化"),
    MODEL_UNAVAILABLE("MODEL_UNAVAILABLE", "模型不可用，请检查模型配置");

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
