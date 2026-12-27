package com.manga.agent.generation;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;

/** 定义 APIMart 异步图片、素材上传及任务轮询协议常量，避免散落硬编码与魔法数字。 */
public final class ApiMartConstants {

    /** 异步图片生成提交接口路径。 */
    public static final String IMAGE_CREATE_PATH = "/v1/images/generations";
    /** 统一异步任务状态查询接口路径模板。 */
    public static final String TASK_QUERY_PATH = "/v1/tasks/{taskId}";
    /** 参考图片上传接口路径。 */
    public static final String UPLOAD_IMAGE_PATH = "/v1/uploads/images";

    /** 任务查询语言参数键。 */
    public static final String QUERY_LANGUAGE_PARAM = "language";
    /** 任务查询默认中文错误文案语言值。 */
    public static final String QUERY_LANGUAGE_ZH = "zh";
    /** 上传文件保留天数查询参数键。 */
    public static final String RETENTION_DAYS_PARAM = "retention_days";
    /** 上传文件默认保留天数（3 天免费档）。 */
    public static final int DEFAULT_UPLOAD_RETENTION_DAYS = 3;
    /** multipart 上传文件表单字段名。 */
    public static final String UPLOAD_FILE_PART = "file";

    /** 图片任务默认单次生成张数。 */
    public static final int DEFAULT_IMAGE_COUNT = 1;
    /** 图片模型默认分辨率档位（大写，适配 Gemini/Seedream/MiniMax 等主流模型）。 */
    public static final String DEFAULT_IMAGE_RESOLUTION = "2K";
    /** GPT-Image 系列默认分辨率档位（小写格式）。 */
    public static final String GPT_IMAGE_RESOLUTION = "2k";
    /** APIMart 图片单次最多关联参考图张数。 */
    public static final int MAX_IMAGE_REFERENCES = 16;

    /** APIMart 图片上传单文件上限（30 MB）。 */
    public static final int MAX_UPLOAD_IMAGE_BYTES = 30 * 1024 * 1024;
    /** APIMart 轻量 JSON API 响应体大小上限（256 KB）。 */
    public static final int API_RESPONSE_LIMIT_BYTES = 256 * 1024;
    /** APIMart 结果下载地址最大允许字符数。 */
    public static final int MAX_RESULT_URL_LENGTH = 4096;
    /** APIMart 轻量提交与轮询请求超时。 */
    public static final Duration API_TIMEOUT = Duration.ofSeconds(30);
    /** APIMart 素材上传请求超时。 */
    public static final Duration UPLOAD_TIMEOUT = Duration.ofSeconds(60);

    /** APIMart 合法任务标识正则（1~128 位字母数字与安全符号）。 */
    public static final Pattern TASK_ID_PATTERN = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    /** APIMart 下载后可直接归一化为 PNG 的图片解码格式集合。 */
    public static final Set<String> SUPPORTED_DOWNLOAD_IMAGE_FORMATS = Set.of("png", "jpeg", "jpg");

    /** APIMart 任务排队状态。 */
    public static final String STATUS_PENDING = "pending";
    /** APIMart 任务已提交状态。 */
    public static final String STATUS_SUBMITTED = "submitted";
    /** APIMart 兼容排队别名。 */
    public static final String STATUS_QUEUED = "queued";
    /** APIMart 任务处理中状态。 */
    public static final String STATUS_PROCESSING = "processing";
    /** APIMart 兼容运行中别名。 */
    public static final String STATUS_RUNNING = "running";
    /** APIMart 任务完成状态。 */
    public static final String STATUS_COMPLETED = "completed";
    /** APIMart 兼容成功别名。 */
    public static final String STATUS_SUCCEEDED = "succeeded";
    /** APIMart 任务失败状态。 */
    public static final String STATUS_FAILED = "failed";
    /** APIMart 任务取消状态。 */
    public static final String STATUS_CANCELLED = "cancelled";
    /** APIMart 兼容取消拼写别名。 */
    public static final String STATUS_CANCELED = "canceled";

    private ApiMartConstants() {
    }
}
