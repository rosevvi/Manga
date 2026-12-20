package com.manga.config;

import com.manga.common.constant.ProjectConstants;
import com.manga.dto.ArtStylePresetResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 注册项目可选画风预设及其双语专属提示词、设定图渲染变体与防漂移排斥词，
 * 确保同一项目下的角色、场景、道具设定图、分镜图与视频严格沿用统一画风介质。
 */
public final class ArtStylePresets {

    /** 按声明顺序保存的内置画风预设。 */
    private static final Map<String, ArtStylePresetResponse> PRESETS = new LinkedHashMap<>();

    static {
        register(new ArtStylePresetResponse(
                "anime_cn",
                "国漫2D厚涂",
                "纯 2D 新国风厚涂动画风格，工笔墨线搭配柔和赛璐璐二分阴影与水墨晕染笔触，人物与场景严格同介质，适合东方仙侠、武侠与玄幻漫剧。",
                "Modern Chinese animation style, pure 2D hand-painted xianxia anime, crisp fine ink linework, refined painterly cel-shading with soft two-tone gradients, unified 2D hand-painted background brushwork and traditional oriental color palette.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "anime_cn.jpg",
                "纯2D新国风厚涂仙侠动画画风，清晰细腻的工笔墨线轮廓，柔和赛璐璐二分阴影与水墨手绘笔触，全画面人物、道具与环境严格统一为纯2D手绘动漫质感与东方典雅色调。",
                "Modern Chinese animation style, pure 2D hand-painted anime character/prop sheet, crisp uniform ink linework, clean painterly cel-shading with subtle hand-painted fabric and jade textures, flat graphic sheet clarity.",
                "纯2D新国风厚涂动画设定图画风，清晰均匀的工笔墨线轮廓，柔和赛璐璐平涂与细腻手绘材质笔触，纯平面设定图清晰度。",
                "3D CGI render, Unreal Engine, PBR photorealism, live-action photography, realistic skin pores, 2D character composited onto photorealistic 3D background",
                "3D建模渲染、虚幻引擎PBR质感、写实摄影照片、真实皮肤毛孔、3D写实背景混搭2D人物"));
        register(new ArtStylePresetResponse(
                "anime_cn_3d",
                "国漫3D玄幻",
                "次世代国风 3D 仙侠玄幻动画风格，全 3D 精细建模、东方玉石丝绸 PBR 材质与电影级体积光影，人物与场景统一 3D 质感。",
                "High-end 3D Chinese xianxia donghua animation style, refined stylized 3D character and environment modeling, translucent jade and silk PBR materials, volumetric cinematic lighting, cohesive full-3D oriental fantasy rendering.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "cg.jpg",
                "次世代国风3D玄幻动画画风，全画面统一精细3D模型渲染，通透玉石与织锦丝绸PBR材质，电影级体积光影与东方仙侠氛围，人物与场景严格保持统一3D动画质感。",
                "High-end 3D Chinese xianxia donghua style, refined stylized 3D turnaround model render, smooth porcelain-like stylized 3D skin and delicate silk/jade PBR materials, clean studio 3D rendering.",
                "次世代国风3D玄幻动画设定图画风，精致风格化3D模型渲染，柔润质感皮肤与丝绸玉石PBR材质，均匀棚拍3D清晰度。",
                "flat 2D cel-shaded anime linework, hand-drawn comic ink outlines, raw live-action camera photo, mixed 2D flat character in 3D scene",
                "扁平2D赛璐璐线稿、手绘漫画黑边、实拍照片质感、2D纸片人物混入3D场景"));
        register(new ArtStylePresetResponse(
                "ink_wash",
                "水墨工笔",
                "东方水墨写意与工笔淡彩动画风格，宣纸肌理、留白意境与干湿墨色晕染，全画面统一传统国画动画质感。",
                "Traditional Chinese ink wash and gongbi animation style, delicate calligraphic brush outlines, xuan-paper grain, mineral pigment washes, poetic negative space, cohesive full-frame traditional painting aesthetic.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "anime_cn.jpg",
                "传统东方水墨工笔动画画风，细腻毛笔勾线与宣纸肌理，矿物淡彩湿画晕染与留白意境，全画面人物与山水环境严格统一为传统国画手绘质感。",
                "Traditional Chinese gongbi and ink wash design sheet, delicate calligraphic ink outlines, subtle mineral pigment shading, refined xuan-paper brushwork clarity.",
                "传统工笔水墨设定图画风，细腻毛笔墨线勾勒，淡雅矿物色渲染，干净纸本工笔清晰度。",
                "3D CGI render, Unreal Engine, photorealistic photography, neon cyberpunk gloss, modern plastic 3D shading",
                "3D建模渲染、虚幻引擎、写实摄影照片、现代塑料高光质感"));
        register(new ArtStylePresetResponse(
                "anime_jp",
                "日漫2D",
                "纯 2D 日式剧场版动画风格，清晰干净的动漫线稿、通透赛璐璐上色与唯美手绘 2D 背景，适合青春、冒险与幻想题材。",
                "High quality pure 2D Japanese theatrical anime style, crisp clean anime line art, luminous cel shading, rich hand-painted 2D anime backgrounds, cohesive atmospheric anime lighting.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "anime_jp.jpg",
                "纯2D日式剧场版动画画风，清晰利落的动漫线稿、通透赛璐璐上色与细腻手绘2D背景，全画面人物与场景严格统一为纯2D日漫视觉质感。",
                "High quality pure 2D Japanese anime character/prop reference sheet, crisp clean line art, neat flat cel shading with clean shadow shapes, studio anime production sheet clarity.",
                "纯2D日式动画设定图画风，清晰整洁的动漫线稿，干净赛璐璐平涂与明晰阴影分区，动画制作设定稿清晰度。",
                "3D CGI render, photorealistic live-action photography, Unreal Engine PBR, western thick comic crosshatching, 3D realistic background with 2D character",
                "3D建模渲染、真人写实摄影、虚幻引擎PBR、写实背景混搭2D人物"));
        register(new ArtStylePresetResponse(
                "cartoon_3d",
                "卡通3D",
                "高品质风格化 3D 卡通动画风格，角色造型圆润有表现力、柔和全局光照与明快配色，适合轻快、亲和力强的漫剧短片。",
                "High quality stylized 3D cartoon animation style, expressive sculpted 3D characters and sets, soft global illumination, tactile matte stylized materials, vibrant warm color harmony.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "cartoon_3d.jpg",
                "高品质风格化3D卡通动画画风，富有表现力的3D造型与圆润形体，柔和全局光照与温润哑光材质，全画面人物与场景统一为轻快明朗的3D卡通电影质感。",
                "High quality stylized 3D cartoon character/prop model sheet, smooth sculpted 3D forms, clean matte stylized materials, even studio 3D turntable lighting.",
                "风格化3D卡通设定图画风，干净圆润的3D造型建模与哑光风格化材质，均匀棚拍3D打光。",
                "flat 2D anime line art, gritty live-action photography, hyper-realistic skin pores, dark uncanny realism",
                "扁平2D动漫线稿、写实实拍照片、超写实皮肤毛孔"));
        register(new ArtStylePresetResponse(
                "cg",
                "次世代CG",
                "次世代电影级 CG 动画质感，强调精细 3D 建模、写实级物理材质、戏剧性光影与粒子特效，适合奇幻、科幻和大场面叙事。",
                "Next-generation cinematic 3D CG animation style, ultra-detailed 3D models and environments, physically based materials, dramatic ray-traced lighting, epic volumetric visual effects.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "cg.jpg",
                "次世代电影级3D CG动画画风，高精度3D建模与物理级材质细节，戏剧性光线追踪布光与史诗级粒子体积特效，人物与场景严格统一为高端CG动画质感。",
                "Next-generation 3D CG production asset sheet, high-detail stylized 3D model render, physically based surface textures, clean studio turntable lighting.",
                "次世代3D CG设定图画风，高精度3D模型渲染与物理材质细节，均匀棚拍展示打光。",
                "flat 2D cel shading, hand-drawn anime outlines, sketchy ink comic style, flat 2D illustration",
                "扁平2D赛璐璐上色、手绘动漫描边线稿、平面漫画草图风格"));
        register(new ArtStylePresetResponse(
                "realistic",
                "写实电影",
                "电影级写实实拍摄影风格，自然光影、真实皮肤织物材质、35mm 电影镜头景深与细腻胶片颗粒，适合现实、悬疑与古装剧质感。",
                "Cinematic live-action realistic film photography, natural 35mm cinema lens optics, authentic skin and fabric textures, motivated film lighting, subtle film grain, cohesive real-world realism.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "realistic.jpg",
                "电影级写实实拍摄影画风，真实自然的人物肌肤与织物材质，35mm电影镜头景深与自然戏剧布光，细腻胶片颗粒，全画面严格统一为真实影视实拍质感。",
                "Photorealistic studio costume/prop photography sheet, natural authentic skin and fabric micro-textures, crisp high-resolution studio strobe lighting.",
                "写实棚拍定妆设定图画风，真实人物肌肤与面料纹理细节，高清晰棚拍实拍质感。",
                "2D anime cel shading, cartoon outlines, stylized 3D toy render, watercolor painting, comic halftone",
                "2D动漫赛璐璐、卡通描边线稿、3D卡通模型、手绘水彩漫画风格"));
        register(new ArtStylePresetResponse(
                "comic_us",
                "美漫",
                "现代美式漫画风格，硬朗粗犷墨线轮廓、强烈明暗色块与网点肌理、张力透视构图，适合动作、超英与潮流短片。",
                "Modern American graphic novel comic style, bold black ink outlines, dramatic high-contrast ink shadows, vibrant pop color blocking, subtle halftone print texture, unified stylized 2D comic rendering.",
                ProjectConstants.ART_STYLE_IMAGE_PATH_PREFIX + "comic_us.jpg",
                "现代美式漫画画风，硬朗粗犷的黑色墨线轮廓、强烈高对比阴影色块与细腻网点肌理，全画面人物与场景严格统一为潮流2D美漫视觉质感。",
                "Modern American comic book design sheet, bold crisp black ink outlines, clean graphic color blocking, subtle ink hatching, flat studio comic sheet clarity.",
                "现代美式漫画设定图画风，硬朗清晰黑色墨线轮廓、高对比色块与精炼排线，纯平面设定图清晰度。",
                "photorealistic live-action photography, smooth 3D CGI render, soft watercolor wash, Japanese moe anime style",
                "真人写实摄影、光滑3D建模渲染、柔和淡彩水墨"));
    }

    /** 按唯一标识查询画风预设。 */
    public static ArtStylePresetResponse getByKey(String key) {
        return PRESETS.get(key);
    }

    /** 返回全部画风预设。 */
    public static List<ArtStylePresetResponse> getAll() {
        return new ArrayList<>(PRESETS.values());
    }

    /** 注册画风预设并保持声明顺序。 */
    private static void register(ArtStylePresetResponse preset) {
        PRESETS.put(preset.key(), preset);
    }

    /** 禁止实例化画风预设工具类。 */
    private ArtStylePresets() {
    }
}
