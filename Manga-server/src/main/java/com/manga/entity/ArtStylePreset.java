package com.manga.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 系统画面媒介。项目只保存稳定标识，调整显示名称不影响引用。 */
@Data
@TableName("manga_art_style_preset")
public class ArtStylePreset {
    @TableId(type = IdType.ASSIGN_UUID)
    private String styleKey;
    private String name;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String description;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String referenceImagePath;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long referenceOwnerId;
    private String imagePromptZh;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sheetStylePromptZh;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String negativePromptZh;
    private int sortOrder;
    private boolean enabled;
}
