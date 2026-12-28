package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.AssetVisualKind;
import lombok.Data;

/** 可按图片类型选用的取景和构图建议，应用后保留为编辑器文本。 */
@Data
@TableName("manga_image_view_template")
public class ImageViewTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private AssetVisualKind visualKind;
    private String name;
    private String prompt;
    private int sortOrder;
    private boolean enabled;
}
