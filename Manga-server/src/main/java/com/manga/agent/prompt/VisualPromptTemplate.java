package com.manga.agent.prompt;

import com.manga.common.enums.AssetVisualKind;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 按 {@link AssetVisualKind} 维护全部 9 类资产图片的工业级分模块中文提示词规范模板，
 * 显式区分纯白无影底设定单、纯空镜场景设定图与实景角色融合图，并统一采用单行模块标签格式以支持前端结构化分块编辑。
 */
@Getter
@RequiredArgsConstructor
public enum VisualPromptTemplate {

    /** 角色正面全身基准设定图（纯白无影底，作为后续多视角的身份真相源）。 */
    FRONT(
            AssetVisualKind.FRONT,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character Front Design Reference Sheet — Pure White Background Source of Truth]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【视图与构图】 用中文描述以下构图要求 "Official character design reference sheet, full-body front view, 0-degree orthographic eye-level projection, zero wide-angle distortion". Place the single character strictly centered, complete head-to-toe uncropped with ~8% clean margin above head and below feet.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Specify gender, visual age, body build, head-to-body ratio (e.g., slender 7.5-head proportions, narrow or broad shoulders), and upright silhouette — do NOT repeat clothing details here.
            【样貌与神态】 Translate every facial trait into camera-visible details (zero literary metaphors): exact face shape, skin tone, eyebrow shape, eye shape and iris color, nose/lips, marks/scars/stubble/wrinkles/facial veil, calm neutral expression looking straight ahead.
            【发型与发饰】 Specify exact hair color, texture, parting/bangs direction, layers and length, bun/braid structure, and hairpin/crown/jade ornaments and materials.
            【服饰与配饰】 Describe garments strictly inside-out: inner collar/lining, middle tunic/robe tailoring, sleeve width, overlap direction, embroidered/woven motifs, weathering/wear, waist belt/sash and hanging accessories, lower garment/trousers/skirts, and footwear/sole trim.
            【配色与材质】 State dominant (60%), secondary (30%), and accent (10%) colors with clear fabric, metal, leather, or jade surface textures.
            【姿势与动作】 Standard neutral standing A-pose, arms slightly away from the torso with relaxed open fingers so sleeves and waist silhouette remain completely unobstructed, feet planted naturally at shoulder width.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast floor shadows, zero gradients, zero floating particles or aura VFX, zero text labels, zero watermarks, zero borders.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude complex background, gray or gradient backdrop, cast shadows, dramatic dark lighting, perspective distortion, cropped head or feet, dynamic action pose, multiple characters, text annotations, labels, color swatches, borders, watermarks, extra limbs, malformed hands or fingers. Never contradict any explicitly requested scar, accessory, or costume feature.
            """,
            List.of(
                    "样貌与神态",
                    "发型与发饰",
                    "服饰与配饰"
            )
    ),

    /** 角色正侧面全身设定图（纯白无影底，强绑定正面基准图身份与服装结构）。 */
    SIDE(
            AssetVisualKind.SIDE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 90-Degree Side Profile Reference Sheet — Pure White Background]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【视图与构图】 用中文描述以下构图要求 "Official character design reference sheet, full-body 90-degree side profile view, strict orthographic projection, zero perspective distortion". Explicitly enforce strict identity, height, silhouette, and outfit consistency with the reference/anchor visual; full head-to-toe uncropped centered figure facing right (or left) with clean top/bottom margins.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Preserve identical gender, visual age, build, head-to-body ratio, neck/shoulder posture, and upright side silhouette from the anchor visual.
            【侧面轮廓与神态】 Precisely describe the side facial silhouette: forehead slope, nose bridge height, lip/chin line, jawline, ear and ear jewelry, facial veil/marks seen in profile, calm neutral gaze straight forward.
            【发型与发饰】 Describe side-profile bangs, back-of-head hair flow and length, hair bun/ribbon/hairpin side geometry and materials matching the anchor visual.
            【服饰与配饰】 Detail side collar height, sleeve drape and width from the side, torso garment layering, front-vs-back hem difference, waist belt thickness, side-hanging jade/pouch/sheath geometry, trouser/skirt drape, and boot side profile and heel shape.
            【配色与材质】 Preserve the exact 60/30/10 dominant, secondary, and accent color hierarchy and tactile fabric/metal textures from references/anchors.
            【姿势与动作】 Straight neutral standing side-profile pose, arms hanging naturally slightly staggered or along sides without hiding the waist silhouette, upright balanced stance.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero environment elements, zero text labels, zero borders, zero watermarks.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude three-quarter view, front view, inconsistent face or outfit, changed hair or colors, complex background, gray or gradient backdrop, heavy shadows, cropped head or feet, multiple figures, dynamic running pose, text labels, watermarks, borders, extra limbs, malformed hands.
            """,
            List.of(
                    "侧面轮廓与神态",
                    "发型与发饰",
                    "服饰与配饰"
            )
    ),

    /** 角色正背面全身设定图（纯白无影底，强绑定正面基准图后背结构与发饰）。 */
    BACK(
            AssetVisualKind.BACK,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 180-Degree Back View Reference Sheet — Pure White Background]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【视图与构图】 用中文描述以下构图要求 "Official character design reference sheet, full-body 180-degree back view, strict orthographic projection, zero perspective distortion". Explicitly enforce strict consistency with the reference/anchor visual; character faces completely away from camera, full head-to-toe uncropped centered with clean margins.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Preserve identical height, slender/broad shoulder ratio, waist silhouette, and head-to-body proportions matching the front view.
            【后脑发型与发饰】 Describe back-of-head hair parting/flow, hair length and layering, braid/bun/ribbon/crown/hairpin rear structure and fasteners.
            【后背服饰与配饰】 Detail rear collar and shoulder seams, upper-back embroidery/motifs/cloak folds, rear belt knot and hanging accessories seen from behind, lower robe/hem/trousers fall, and rear boot heels.
            【配色与材质】 Keep dominant (60%), secondary (30%), and accent (10%) colors, fabric textures, and weathering strictly identical to references/anchors.
            【姿势与动作】 Standard upright neutral A-pose from behind, arms slightly away from torso so back seams and waist ties remain clearly visible, matching head-to-foot height of front view.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero background props, zero text labels, zero borders, zero watermarks.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude looking back over shoulder, front or side face visible, inconsistent costume or colors, complex background, gray or gradient backdrop, cast shadows, cropped head or feet, multiple figures, text annotations, borders, watermarks, anatomical errors.
            """,
            List.of(
                    "后脑发型与发饰",
                    "后背服饰与配饰"
            )
    ),

    /** 角色横版正/侧/背三视图设定表（纯白无影底，严格等高对齐）。 */
    TURNAROUND(
            AssetVisualKind.TURNAROUND,
            true,
            "16:9 or 3:2 widescreen horizontal turnaround sheet",
            """
            [TARGET ARTIFACT: 3-View Character Turnaround Model Sheet — Pure White Background]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【三视图布局】 用中文描述以下构图要求 "Official production-grade character turnaround model sheet, orthographic reference sheet on a wide horizontal canvas". Display three separate full-body views of the EXACT SAME character arranged evenly side-by-side from left to right: leftmost 0-degree front view, center 90-degree side profile view, rightmost 180-degree back view, with strict head-height alignment, identical foot baseline, generous even spacing, zero overlap, and uncropped framing.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Specify identical gender, visual age, body build, head-to-body ratio, and upright silhouette locked across all three views.
            【样貌与神态】 Specify consistent face shape, skin tone, eyes/iris color, brows, nose, lips, marks/veil, and calm neutral expression visible consistently across front and side profile views.
            【发型与发饰】 Detail hair color, parting, bangs, back hair length/layers, bun/braid and hairpin/ornament geometry consistent across front, side, and back angles.
            【服饰与配饰】 Detail complete inside-out layered garments, collar, sleeves, embroidery, weathering, waist sash/knot/pendants, lower skirt/trousers, and boots strictly consistent from front, side, and rear angles.
            【配色与材质】 Lock the exact 60/30/10 color hierarchy and tactile material rendering uniformly across all three views.
            【三视图站姿】 All three views stand in a relaxed neutral standing A-pose, arms slightly away from torso so clothing structure is fully legible, upright posture with zero dramatic action twist.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero floor shadows, zero gradients, zero dividing frames/boxes, zero text labels (no "Front/Side/Back" text), zero color swatch bars, zero watermarks.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude inconsistent character design across views, mismatched heights or misaligned baselines, overlapping figures, fewer or more than three views, missing back or side view, complex background, gray or gradient backdrop, dramatic shadows, panel dividers, borders, English or Chinese text labels, color palettes, watermarks, cropped heads or feet, extra limbs, malformed hands.
            """,
            List.of(
                    "样貌与神态",
                    "发型与发饰",
                    "服饰与配饰"
            )
    ),

    /** 角色多宫格表情设定集（纯白无影底，锁定同一角色身份）。 */
    EXPRESSIONS(
            AssetVisualKind.EXPRESSIONS,
            true,
            "16:9 or 3:2 widescreen expression grid",
            """
            [TARGET ARTIFACT: Character Facial Expression Sheet — Pure White Background]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【六宫格布局】 用中文描述以下构图要求 "Official character facial expression reference sheet on a clean horizontal pure white canvas". Arrange 6 distinct head-and-shoulders portraits in an even, uncluttered 2-row by 3-column grid with consistent scale, head size, and clean white spacing between portraits (no heavy panel boxes).
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【样貌与身份】 Lock the exact same character across all 6 portraits matching anchor/reference visual: identical facial bone structure, skin tone, eye shape, iris color, brows, nose, lips, and any scars/marks/veil.
            【发型与发饰】 Lock exact hairstyle, hair color, bangs direction, framing strands, bun/braid, and hair accessories identically across all 6 busts.
            【领口与配饰】 Keep visible neckwear, inner/outer collar layering, shoulder drapery, earrings, and palette strictly consistent across all 6 portraits.
            【六宫格微表情】 Specify 6 clear, expressive, character-appropriate facial micro-expressions across the 6 busts (e.g., calm neutral, fierce anger, startled surprise, restrained grief/melancholy, subtle knowing smirk, resolute determination) with concrete brow tension, eye aperture, eyelid crease, and mouth shape for each.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero speech bubbles, zero comic SFX, zero text emotion labels, zero borders, zero watermarks.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude inconsistent identity or hairstyle across panels, changed eye color or outfit collar, full-body figures, overlapping heads, complex backgrounds, dark dramatic shadows, heavy panel borders, text labels, emotion captions, speech bubbles, watermarks, distorted facial anatomy.
            """,
            List.of(
                    "发型与发饰",
                    "领口与配饰"
            )
    ),

    /** 角色状态变体图（战损/换装/施法/变身等，纯白无影底，锁定基础身份）。 */
    STATE(
            AssetVisualKind.STATE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character State Variant Design Sheet — Pure White Background]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【视图与构图】 用中文描述以下构图要求 "Official character design state-variant reference sheet, full-body view, clear studio projection". Full head-to-toe centered uncropped figure with clean top/bottom margins, locking unmistakable identity continuity with the reference/anchor visual.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Lock identical gender, visual age, body build, head-to-body proportions, and core silhouette from the anchor visual.
            【样貌与神态】 Lock exact facial features and identity while adapting expression/gaze/facial details (e.g., dust, sweat, awakened iris glow, tense brows) to fit the target state.
            【发型与发饰】 Preserve base hair color, length, and headwear while reflecting state changes (e.g., loosened strands, wind-tousled hair, slightly askew hairpin).
            【服饰与配饰】 Maintain recognizable base garments or requested alternate attire, detailing exact state modifications (e.g., torn sleeves, singed hem, mud/ash stains, bandaged forearm, ceremonial robes).
            【配色与材质】 Preserve base color palette while adding concrete surface textures, wear patterns, and localized state accent colors.
            【状态变化与姿态】 Precisely describe the core state transformation/effects (e.g., battle-damaged condition, restrained spiritual energy around hands/weapon) and a natural controlled standing or ready pose that clearly displays every change without obscuring face or torso.
            【背景与打光】 Pure solid seamless white background (#FFFFFF), clean even studio lighting (allowing only restrained localized glow on the character if the state requires energy effects, without tinting or darkening the white backdrop), zero scenery, zero text labels, zero watermarks, zero borders.
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude changed face or unrecognizable character identity, complex scene background, dark or gradient backdrop, excessive obscuring smoke or particle clutter, cropped head or feet, multiple characters, text labels, borders, watermarks, extra limbs, malformed hands.
            """,
            List.of(
                    "样貌与神态",
                    "发型与发饰",
                    "服饰与配饰"
            )
    ),

    /** 角色实景定妆场景图（完整环境与影视光影融合）。 */
    CONTEXT(
            AssetVisualKind.CONTEXT,
            false,
            "16:9 widescreen cinematic frame",
            """
            [TARGET ARTIFACT: Character In-Context Environmental Concept Frame — Full Cinematic Scene]
            按以下顺序用简体中文起草提示词，每个模块单独一行，以对应的【中文模块名】开头。保留其余模块，仅在明确的非人形要求下省略不适用的可选模块。
            【镜头构图】 用中文描述以下构图要求 "Full-frame narrative environmental character keyframe, medium-full or wide environmental character shot". Specify camera angle, lens perspective, rule-of-thirds composition, and foreground/midground/background depth.
            【分类表现】 结合角色指导描述五官辨识点、发丝层次与衣褶的表现重点，服从项目统一画风。
            【身份与身材】 Lock the character's exact visual age, build, height proportions, and silhouette from the asset profile and anchor visual.
            【样貌与神态】 Lock exact facial features, skin tone, eye shape/iris color, marks/veil, and specify a natural narrative expression and gaze direction fitting the scene.
            【发型与发饰】 Lock exact hairstyle, hair color, length, bun/ornaments, showing natural environmental physics (e.g., gentle breeze or damp strands).
            【服饰与配饰】 Lock exact layered costume, fabrics, embroidery, accessories, and 60/30/10 palette from the anchor visual, reacting naturally to movement and weather.
            【实景动作与交互】 Describe natural in-scene posture, body weight shift, restrained narrative action, and physical interaction with story props or terrain (NO stiff turnaround A-pose).
            【环境与陈设】 Describe concrete story-accurate architecture, terrain, weather, vegetation, and surrounding props with tactile surface realism.
            【氛围与影视布光】 Specify time of day, key-light direction, rim highlights on hair/shoulders, environmental bounce light, volumetric mist/haze, color harmony, and clean single-frame purity (zero speech bubbles, zero subtitles, zero UI overlays, zero split panels, zero watermarks).
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude plain white studio backdrop, stiff turnaround A-pose, inconsistent character face or costume, flat unlit compositing, split panels, comic borders, speech bubbles, text, subtitles, watermarks, anatomical distortion, malformed hands.
            """,
            List.of(
                    "样貌与神态",
                    "发型与发饰",
                    "服饰与配饰"
            )
    ),

    /** 场景设定图（严格纯空镜、严禁人物、三层空间纵深与光影）。 */
    SCENE_DESIGN(
            AssetVisualKind.SCENE_DESIGN,
            false,
            "16:9 widescreen establishing location design",
            """
            起草场景设定图，严格空镜无人。按以下顺序用简体中文输出，每个模块单独一行，以对应的【中文模块名】开头。
            【构图与视角】 依据场景资料和用户要求确定视觉中心、画幅、机位高度、朝向与尺度。交代可见的空间关系。
            【分类表现】 结合场景指导描述远近虚实、留白与细节取舍，建筑与植被沿用项目统一画风。
            【空间纵深】 用主景和周边环境的遮挡、尺度、明暗和远近虚实表现空间。关联地点仅在视线可及时出现。
            【环境与陈设】 选择原文与场景资料支持的关键景物。自然场景突出地貌、植被或水体，不凭空添加建筑、道路或家具。有人造物时再描述形制和陈设。
            【材质与年代感】 根据可见表面和光照表现质感，只描述符合地点和时代的细节。
            【天气与光影色调】 根据剧情说明时间、天气、主光方向、空气透视与主色调，参考世界美术圣经。
            【空镜纯净约束】 无人物、路人或人影，无多余文字、分格边框和水印。
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude any people, characters, human figures, pedestrians, crowds, human silhouettes, animals distracting from the focal subject, readable garbled text or signage, split panels, comic frames, speech bubbles, lens flare overexposure, UI overlays, watermarks.
            """,
            List.of()
    ),

    /** 道具工业级多角度概念设定表（纯白无影底，含正/侧/背及微距细节拆解，严禁出现人手）。 */
    PROP_DESIGN(
            AssetVisualKind.PROP_DESIGN,
            true,
            "16:9 or 1:1 studio prop concept sheet",
            """
            起草道具设定图。按以下顺序用简体中文输出，每个模块单独一行，以对应的【中文模块名】开头。
            【多角度布局】 按本次要求安排视图。未指定时以完整正面为主，右侧展示侧面厚度、背面与关键细节，保持各视角结构和比例一致。
            【分类表现】 结合道具指导描述反光、纹理和磨损的表现重点，服从项目统一画风。
            【造型与结构】 依据原文交代轮廓、相对尺寸、边缘厚度和部件连接方式。
            【纹饰与细节】 只放大有依据的辨识特征，保持纹饰和缺损位置一致，不为平素器物添加符文。
            【材质与做旧】 说明真实材质、表面粗糙度和使用痕迹，做旧程度符合年代和保养状态。
            【背景与打光】 纯白无缝背景（#FFFFFF），均匀柔和的侧上方布光，突出结构细节，禁止人手持物、人物、场景陈设、文字标注、边框和水印。
            """,
            """
            用简体中文列出以下负向约束，以逗号分隔短语。
            Exclude human hands, fingers holding object, characters, table or environment scenery, complex background, gray or gradient backdrop, heavy floor shadows, inconsistent prop shape across views, cheap glossy plastic texture, text labels, dimension arrows, callout numbers, borders, watermarks.
            """,
            List.of()
    );

    /** 按 {@link AssetVisualKind} 建立的不可变 O(1) 模板索引。 */
    private static final Map<AssetVisualKind, VisualPromptTemplate> INDEX_BY_KIND = buildIndex();

    /** 对应的资产图片视觉类型。 */
    private final AssetVisualKind visualKind;

    /** 是否要求纯白无影底（#FFFFFF）与棚拍平光规范。 */
    private final boolean pureWhiteBackground;

    /** 建议画幅比例提示。 */
    private final String recommendedAspectHint;

    /** 正向中文生图提示词起草规则。 */
    private final String positivePromptRule;

    /** 负向中文约束提示词起草规则。 */
    private final String negativePromptRule;

    /** 非人形/真身形态覆盖时允许省略的人体专属模块白名单，其余模块必须保持固定顺序输出。 */
    private final List<String> optionalNonHumanSections;

    /** 返回供提示词指令引用的非人形可省略模块双语列表，空列表返回空串。 */
    public String formatOptionalNonHumanSections() {
        return optionalNonHumanSections.stream()
                .map(tag -> "【" + tag + "】")
                .collect(Collectors.joining(", "));
    }

    /**
     * 按资产图片类型获取对应的专项中文提示词模板。
     *
     * @param kind 资产图片视觉类型
     * @return 对应的专项提示词模板
     */
    public static VisualPromptTemplate forKind(AssetVisualKind kind) {
        Objects.requireNonNull(kind, "AssetVisualKind 不能为空");
        VisualPromptTemplate template = INDEX_BY_KIND.get(kind);
        if (Objects.isNull(template)) {
            throw new IllegalStateException("未注册对应的资产图片提示词模板: " + kind);
        }
        return template;
    }

    /** 构建并校验全部 {@link AssetVisualKind} 均已完整覆盖的模板映射。 */
    private static Map<AssetVisualKind, VisualPromptTemplate> buildIndex() {
        EnumMap<AssetVisualKind, VisualPromptTemplate> map = new EnumMap<>(AssetVisualKind.class);
        for (VisualPromptTemplate template : values()) {
            map.put(template.visualKind, template);
        }
        for (AssetVisualKind kind : AssetVisualKind.values()) {
            if (!map.containsKey(kind)) {
                throw new IllegalStateException("缺少 AssetVisualKind 提示词模板定义: " + kind);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
