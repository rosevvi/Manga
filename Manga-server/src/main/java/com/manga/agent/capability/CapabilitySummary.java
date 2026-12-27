package com.manga.agent.capability;

import java.util.Objects;

/** 由领域工具显式生成的公开摘要，类型契约不允许夹带正文、参数和供应商响应。 */
public record CapabilitySummary(/** 输入资源摘要。 */ String inputSummary, /** 领域结果摘要。 */ String resultSummary,
        /** 可选的领域动作标题。 */ String actionLabel, /** 可选类型化目标引用。 */ CapabilityTarget target) {
    /** 未声明目标的能力仍只返回安全文字摘要。 */
    public CapabilitySummary(String inputSummary, String resultSummary) { this(inputSummary, resultSummary, null, null); }
    /** 目录标题的公开摘要字符上限。 */
    private static final int MAX_TITLE_CHARS = 120;

    /** 章节工具仅公开章节标识与标题。 */
    public static CapabilitySummary chapter(long id, String title) { return new CapabilitySummary("章节 #" + id, title(title),
            "读取章节「" + title(title) + "」", new CapabilityTarget(CapabilityTarget.Kind.CHAPTER, Long.toString(id))); }
    /** 剧本目录只公开标题与章节数。 */
    public static CapabilitySummary script(String title, int count) { return new CapabilitySummary("项目剧本", title(title) + " · " + count + " 章"); }
    /** 项目读取只公开标识、名称。 */
    public static CapabilitySummary project(long id, String name) {
        return new CapabilitySummary("项目 #" + id, title(name));
    }
    /** 限制标题长度，避免大字段进入公开执行记录。 */
    private static String title(String value) { return Objects.isNull(value) ? "未命名" : value.substring(0, Math.min(value.length(), MAX_TITLE_CHARS)); }
}
