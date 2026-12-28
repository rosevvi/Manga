package com.manga.entity;

import lombok.Data;

/** 一次调用对应一条模型返回的分析。名称用来区分同一岗位下的多个形态或剧情段。 */
@Data
public class ProjectModelThought {
    private Long id;
    private Long stageId;
    private String label;
    private String text;
}
