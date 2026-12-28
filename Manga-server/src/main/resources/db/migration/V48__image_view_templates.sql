-- 视图只提供构图和空间表达，画面媒介与资产造型由项目和资产各自维护。
CREATE TABLE manga_image_view_template (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    visual_kind VARCHAR(24) NOT NULL,
    name VARCHAR(60) NOT NULL,
    prompt VARCHAR(2000) NOT NULL,
    sort_order INT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_image_view_name UNIQUE (visual_kind, name)
);

INSERT INTO manga_image_view_template (visual_kind, name, prompt, sort_order) VALUES
('FRONT', '正面全身', '正面平视，完整展示主体从顶部到落地位置的轮廓。保持自然放松的姿态，双侧结构、衣物层次与标志性配饰清晰可见。背景简洁，轮廓四周适当留白。', 10),
('FRONT', '正面半身', '正面平视，取景至腰部附近。视线自然向前，着重呈现眉眼、面部轮廓、发饰和领口的层次。背景简洁，让人物轮廓与背景清楚分离。', 20),
('SIDE', '侧面全身', '平视正侧面，主体朝画面右侧，自然站立，完整呈现侧面轮廓、前后层次与垂坠结构。轮廓周围保留干净空间。', 30),
('BACK', '背面全身', '从正后方平视，主体背对观察者。完整展示背面的发型、服饰结构、背负物及下摆轮廓，保持两侧配件的位置与原设定一致。', 40),
('TURNAROUND', '正侧背三视图', '同一主体以相同姿态和比例从左到右呈现正面、侧面、背面。三个视角等高并排，顶部与底部对齐，各自完整且互不遮挡，背景一致，不添加文字或分隔线。', 50),
('EXPRESSIONS', '表情对照', '同一人物的头肩近景，平静、惊讶、警惕、释然四种表情按两行两列等大排列。五官比例、发饰、视角和光向保持相同，用眉眼和嘴角的变化区分情绪，不添加文字。', 60),
('STATE', '形态全貌', '单独展示所选形态，主体完整入画，保持该形态实际具有的结构与外轮廓。让关键部位、状态变化和标志性细节清楚可辨。背景简洁。', 70),
('CONTEXT', '人物与环境', '以环境中实际出现的主体为视觉中心，采用中远景。近处保留少量环境遮挡，中景交代主体姿态和与周围物体的尺度，远景呈现空间延伸，视线方向留出余地。', 80),
('SCENE_DESIGN', '场景全貌', '从开阔处远眺，前景用近处地表或边缘物体框住视野，中景突出场所的主要地貌和结构，远景沿地势逐渐展开。以明暗层次和尺度变化体现纵深。展示环境本身，保持空景。', 90),
('SCENE_DESIGN', '平视进入', '从场景入口或边缘向内部平视，近景展示入口两侧的实体轮廓，地面和空间边界引导视线进入中景，远处呈现视野尽头的遮挡和开口。保留清晰的通行空间，保持空景。', 100),
('SCENE_DESIGN', '高位俯瞰', '从高处斜向俯瞰，完整交代场所边界、主要结构的朝向、相对距离、高低落差和可通行路径。近处与远处采用一致透视，关键地标清晰可辨。保持空景，不添加地图标记。', 110),
('SCENE_DESIGN', '局部环境', '贴近场景最有辨识度的地形或构造取景。前景呈现表面材质和使用痕迹，中景交代相邻物体如何接合，画面边缘保留可辨认的周围环境，保持空景。', 120),
('SCENE_DESIGN', '反向视角', '从场所深处回望入口或来路，近处展示视觉主体的侧后方结构，中景交代路径与地势，远处保留入口轮廓。沿用同一处空间的布局和光向，保持空景。', 130),
('PROP_DESIGN', '器物全貌', '单件器物居中，沿正面偏侧约四十五度的方向略微俯视。完整展示外轮廓、厚度和关键结构，背景干净并保留自然接触阴影。画面只呈现器物本身。', 140),
('PROP_DESIGN', '结构细节', '取器物最有辨识度的连接处、纹饰或材质变化区域作近景。保留相邻结构作为比例参照，让边缘厚度、表面工艺和磨损痕迹清晰可辨。', 150),
('PROP_DESIGN', '器物多视图', '同一器物以相同比例并排展示正面、侧面和背面。各个视角相互分离，结构、纹路、接缝和磨损位置彼此对应。保持中性背景，不添加标注和尺寸线。', 160);

ALTER TABLE manga_asset_visual ADD COLUMN view_template_id BIGINT;
ALTER TABLE manga_asset_visual ADD COLUMN variant_id BIGINT;
ALTER TABLE manga_asset_visual ADD CONSTRAINT fk_visual_view_template
    FOREIGN KEY (view_template_id) REFERENCES manga_image_view_template(id) ON DELETE SET NULL;
ALTER TABLE manga_asset_visual ADD CONSTRAINT fk_visual_asset_variant
    FOREIGN KEY (variant_id) REFERENCES manga_asset_variant(id) ON DELETE SET NULL;
