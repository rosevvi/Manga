CREATE TABLE manga_art_style_preset (
    style_key VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL UNIQUE,
    description TEXT,
    reference_image_path VARCHAR(1024),
    reference_owner_id BIGINT,
    image_prompt_zh TEXT NOT NULL,
    sheet_style_prompt_zh TEXT,
    negative_prompt_zh TEXT,
    sort_order INT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

INSERT INTO manga_art_style_preset
    (style_key, name, description, reference_image_path, image_prompt_zh, sheet_style_prompt_zh, negative_prompt_zh, sort_order)
VALUES
    ('anime_cn', '2D 手绘', '二维动画，造型由线条、色块和笔触表现。角色、场景与道具可分别指定表现手法。', '/assets/art-styles/anime_cn.jpg', '2D手绘动画，以形状、明暗层次和笔触表现体积与空间，保留远近虚实。', '2D手绘设定图，轮廓清晰，明暗简练，材质有层次，主体完整易辨。', '3D建模渲染、虚幻引擎PBR质感、写实摄影照片、真实皮肤毛孔、3D写实背景混搭2D人物', 10),
    ('anime_cn_3d', '3D 动画', '三维造型、材质反射和空间光影，按作品设定选择造型比例和材质。', '/assets/art-styles/cg.jpg', '3D动画，强调立体造型、材质差异、空间透视和自然的体积光影。', '3D设定图，造型比例稳定，结构与表面材质清晰，使用均匀棚拍布光。', '扁平2D赛璐璐线稿、手绘漫画黑边、实拍照片质感、2D纸片人物混入3D场景', 20),
    ('ink_wash', '2D 水墨', '运用墨色浓淡、干湿笔触、纸本肌理和留白表现空间，可搭配淡彩或重彩。', '/assets/art-styles/anime_cn.jpg', '2D水墨动画，以墨色干湿浓淡塑形，纸本留白，远景以晕染表现空间。', '水墨设定图，笔触有提按与干湿变化，保持主体结构和局部材质清晰。', '3D建模渲染、虚幻引擎、写实摄影照片、现代塑料高光质感', 30),
    ('anime_jp', '2D 赛璐璐', '清晰线稿、色块分区和通透的赛璐璐明暗。', '/assets/art-styles/anime_jp.jpg', '纯2D日式剧场版动画画风，清晰利落的动漫线稿、通透赛璐璐上色与细腻手绘2D背景，全画面人物与场景严格统一为纯2D日漫视觉质感。', '纯2D日式动画设定图画风，清晰整洁的动漫线稿，干净赛璐璐平涂与明晰阴影分区，动画制作设定稿清晰度。', '3D建模渲染、真人写实摄影、虚幻引擎PBR、写实背景混搭2D人物', 40),
    ('cartoon_3d', '3D 卡通', '高品质风格化 3D 卡通动画风格，角色造型圆润有表现力、柔和全局光照与明快配色，适合轻快、亲和力强的漫剧短片。', '/assets/art-styles/cartoon_3d.jpg', '高品质风格化3D卡通动画画风，富有表现力的3D造型与圆润形体，柔和全局光照与温润哑光材质，全画面人物与场景统一为轻快明朗的3D卡通电影质感。', '风格化3D卡通设定图画风，干净圆润的3D造型建模与哑光风格化材质，均匀棚拍3D打光。', '扁平2D动漫线稿、写实实拍照片、超写实皮肤毛孔', 50),
    ('cg', '3D 电影 CG', '次世代电影级 CG 动画质感，强调精细 3D 建模、写实级物理材质、戏剧性光影与粒子特效，适合奇幻、科幻和大场面叙事。', '/assets/art-styles/cg.jpg', '次世代电影级3D CG动画画风，高精度3D建模与物理级材质细节，戏剧性光线追踪布光与史诗级粒子体积特效，人物与场景严格统一为高端CG动画质感。', '次世代3D CG设定图画风，高精度3D模型渲染与物理材质细节，均匀棚拍展示打光。', '扁平2D赛璐璐上色、手绘动漫描边线稿、平面漫画草图风格', 60),
    ('realistic', '写实电影', '电影级写实实拍摄影风格，自然光影、真实皮肤织物材质、35mm 电影镜头景深与细腻胶片颗粒，适合现实、悬疑与古装剧质感。', '/assets/art-styles/realistic.jpg', '电影级写实实拍摄影画风，真实自然的人物肌肤与织物材质，35mm电影镜头景深与自然戏剧布光，细腻胶片颗粒，全画面严格统一为真实影视实拍质感。', '写实棚拍定妆设定图画风，真实人物肌肤与面料纹理细节，高清晰棚拍实拍质感。', '2D动漫赛璐璐、卡通描边线稿、3D卡通模型、手绘水彩漫画风格', 70),
    ('comic_us', '2D 漫画', '现代美式漫画风格，硬朗粗犷墨线轮廓、强烈明暗色块与网点肌理、张力透视构图，适合动作、超英与潮流短片。', '/assets/art-styles/comic_us.jpg', '现代美式漫画画风，硬朗粗犷的黑色墨线轮廓、强烈高对比阴影色块与细腻网点肌理，全画面人物与场景严格统一为潮流2D美漫视觉质感。', '现代美式漫画设定图画风，硬朗清晰黑色墨线轮廓、高对比色块与精炼排线，纯平面设定图清晰度。', '真人写实摄影、光滑3D建模渲染、柔和淡彩水墨', 80);
