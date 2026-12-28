package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 同一主体的常态与特殊形态共享项目资产编号，各自持有一份视觉设定。 */
@Data
@TableName("manga_asset_variant")
public class AssetVariant {
    public static final String BASE = "常态";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long assetId;
    private String stateName;
    private String clue;
    private String relationText;
    private String actions;
    private String description;
    private String anchorsJson;
    private boolean edited;
    private long revision = 1;
}
