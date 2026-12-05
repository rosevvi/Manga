package com.manga.agent.prompt;

import com.manga.common.enums.AssetVisualKind;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * 按 {@link AssetVisualKind} 维护全部 9 类资产图片的工业级纯英文提示词规范模板，
 * 显式区分纯白无影底设定单、纯空镜场景设定图与实景角色融合图。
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
            Write a production-ready PURE ENGLISH image generation prompt following this exact 7-part structure as cohesive, natural descriptive prose (NO markdown headings, NO bullet symbols, NO Chinese text):
            1. Sheet Mode & Orthographic Framing: Begin with "Official anime/illustration character design reference sheet, full-body front view, 0-degree orthographic eye-level projection, zero wide-angle distortion". Place the single character strictly centered, complete head-to-toe uncropped with ~8% clean margin above head and below feet.
            2. Art Style Adaptation (Background Stripped): Apply the project's art style linework, brushwork, shading, and material rendering ONLY; explicitly strip any environment/scenery, depth-of-field blur, film vignette, or heavy dramatic shadows from the style description.
            3. Identity & Proportions: Specify gender, visual age, body build, head-to-body ratio (e.g., slender 7.5-head proportions, broad shoulders), and posture silhouette.
            4. Head, Face & Hairstyle Details: Translate every trait into camera-visible visual details (zero literary metaphors): exact face shape, skin tone, eyebrow shape, eye shape and iris color, nose/lips, marks/scars/stubble/wrinkles, calm neutral expression looking straight ahead; exact hairstyle layers, bangs direction, length, hair color, bun/braid/hairpin/crown construction and materials.
            5. Layered Costume & 60/30/10 Palette: Describe garments strictly inside-out — inner collar/lining, middle tunic/robe tailoring, sleeve width, overlap direction, embroidered/woven motifs, weathering/wear, waist belt/sash and hanging accessories, lower garment/trousers/skirts, and footwear/sole materials; state dominant (60%), secondary (30%), and accent (10%) colors with clear fabric textures (linen, brocade, worn leather, matte bronze, jade).
            6. Neutral Pose Specification: Standard neutral standing A-pose, arms slightly away from the torso with relaxed open fingers so sleeves and waist silhouette remain completely unobstructed, feet planted naturally at shoulder width.
            7. Background & Lighting Lock: Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast floor shadows, zero gradients, zero floating particles or aura VFX, zero text labels, zero watermarks, zero borders.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated phrases, no prose) for a pure-white-background front character sheet:
            Exclude complex background, gray or gradient backdrop, cast shadows, dramatic dark lighting, perspective distortion, cropped head or feet, dynamic action pose, multiple characters, text annotations, labels, color swatches, borders, watermarks, extra limbs, malformed hands or fingers. Never contradict any explicitly requested scar, accessory, or costume feature.
            """
    ),

    /** 角色正侧面全身设定图（纯白无影底，强绑定正面基准图身份与服装结构）。 */
    SIDE(
            AssetVisualKind.SIDE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 90-Degree Side Profile Reference Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Reference Lock & Orthographic Framing: Begin with "Official character design reference sheet, full-body 90-degree side profile view, strict orthographic projection, zero perspective distortion". Explicitly state strict identity, facial bone structure, hairstyle, height, layered outfit, and color palette consistency with the reference/anchor character sheet. Full head-to-toe uncropped centered figure facing right (or left) with clean top/bottom margins.
            2. Art Style Lock: Match the exact lineweight, brushwork, shading, and texture language of the project art style and anchor visual while stripping scenery, DOF blur, and moody lighting.
            3. Side Profile Anatomy & Hair Silhouette: Precisely describe the side facial silhouette (forehead slope, nose bridge height, lip/chin line, jawline, ear and ear jewelry), back-of-head hair flow, hair bun/ribbon/hairpin side geometry, neck/shoulder posture.
            4. Side Costume Drape & Thickness: Detail collar height, sleeve drape from the side, torso garment layering, front-vs-back hem length difference, waist belt thickness, side-hanging jade/pouch/sheath geometry, trouser/skirt drape, and boot side profile and heel shape; preserve the exact 60/30/10 palette and textures from references/anchors.
            5. Neutral Side Pose: Straight neutral standing side-profile pose, arms hanging naturally slightly staggered or along sides without hiding the waist silhouette, upright balanced stance.
            6. Background & Lighting Lock: Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero environment elements, zero text labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a side-profile white-background sheet:
            Exclude three-quarter view, front view, inconsistent face or outfit, changed hair or colors, complex background, gray or gradient backdrop, heavy shadows, cropped head or feet, multiple figures, dynamic running pose, text labels, watermarks, borders, extra limbs, malformed hands.
            """
    ),

    /** 角色正背面全身设定图（纯白无影底，强绑定正面基准图后背结构与发饰）。 */
    BACK(
            AssetVisualKind.BACK,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 180-Degree Back View Reference Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Reference Lock & Orthographic Framing: Begin with "Official character design reference sheet, full-body 180-degree back view, strict orthographic projection, zero perspective distortion". Explicitly enforce strict consistency with the reference/anchor visual in body height, proportions, hairstyle, garment tailoring, fabrics, and color palette. Character faces completely away from camera, full head-to-toe uncropped centered with clean margins.
            2. Art Style Lock: Match exact linework, shading, and material rendering of the project art style and anchor visual with scenery and atmospheric shadows stripped.
            3. Rear Hair & Headpiece Structure: Describe back-of-head hair parting/flow, hair length, braid/bun/ribbon/crown/hairpin rear structure and fasteners.
            4. Rear Garment & Accessory Construction: Detail rear collar and shoulder seams, upper-back embroidery/motifs/cloak folds, rear belt knot and hanging accessories seen from behind, lower robe/hem/trousers fall, and rear boot heels; keep colors and weathering strictly identical to references/anchors.
            5. Neutral Back Pose: Standard upright neutral A-pose from behind, arms slightly away from torso so back seams and waist ties remain clearly visible, matching head-to-foot height of front view.
            6. Background & Lighting Lock: Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero background props, zero text labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a back-view white-background sheet:
            Exclude looking back over shoulder, front or side face visible, inconsistent costume or colors, complex background, gray or gradient backdrop, cast shadows, cropped head or feet, multiple figures, text annotations, borders, watermarks, anatomical errors.
            """
    ),

    /** 角色横版正/侧/背三视图设定表（纯白无影底，严格等高对齐）。 */
    TURNAROUND(
            AssetVisualKind.TURNAROUND,
            true,
            "16:9 or 3:2 widescreen horizontal turnaround sheet",
            """
            [TARGET ARTIFACT: 3-View Character Turnaround Model Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Widescreen 3-View Orthographic Layout: Begin with "Official production-grade character turnaround model sheet, orthographic reference sheet on a wide horizontal canvas". Display three separate full-body views of the EXACT SAME character arranged evenly side-by-side from left to right: leftmost 0-degree front view, center 90-degree side profile view, rightmost 180-degree back view. Strictly enforce uniform head-height alignment and identical foot baseline across all three figures, generous even spacing, zero overlap, complete head-to-toe uncropped framing.
            2. Strict Cross-View Consistency Lock: Explicitly enforce identical facial structure, hair geometry, hair accessories, layered garments, motifs, weathering, body proportions, and exact color values across all three angles.
            3. Art Style (Background Stripped): Apply the project's art style linework, shading, and material rendering ONLY; strip environment backgrounds, shallow depth of field, and heavy dramatic shadows.
            4. Complete Character Specification: Translate all character traits into camera-visible details (gender, visual age, build, head-to-body ratio, facial features, neutral expression, front/side/back hairstyle & ornaments, full inside-out layered costume, fabric/metal/leather textures, and 60/30/10 color hierarchy).
            5. Uniform Pose: All three views stand in a relaxed neutral standing A-pose, arms slightly away from torso so clothing structure is fully legible, upright posture with zero dramatic action twist.
            6. Background & Cleanliness Lock: Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero floor shadows, zero gradients, zero dividing frames/boxes, zero text labels (no "Front/Side/Back" text), zero color swatch bars, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a 3-view turnaround sheet:
            Exclude inconsistent character design across views, mismatched heights or misaligned baselines, overlapping figures, fewer or more than three views, missing back or side view, complex background, gray or gradient backdrop, dramatic shadows, panel dividers, borders, English or Chinese text labels, color palettes, watermarks, cropped heads or feet, extra limbs, malformed hands.
            """
    ),

    /** 角色多宫格表情设定集（纯白无影底，锁定同一角色身份）。 */
    EXPRESSIONS(
            AssetVisualKind.EXPRESSIONS,
            true,
            "16:9 or 3:2 widescreen expression grid",
            """
            [TARGET ARTIFACT: Character Facial Expression Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Clean Multi-Panel Layout: Begin with "Official anime/illustration character facial expression reference sheet on a clean horizontal pure white canvas". Arrange 6 distinct head-and-shoulders portraits in an even, uncluttered 2-row by 3-column grid with consistent scale, head size, and clean white spacing between portraits (no heavy panel boxes).
            2. Strict Identity Lock: Explicitly lock the exact same character across all 6 portraits (matching anchor/reference visual if present): identical facial bone structure, eye shape, iris color, hairstyle, bangs, hair accessories, skin tone, and visible collar/neck garment details.
            3. Six Distinct Readable Emotions: Specify clear, expressive, character-appropriate facial micro-expressions across the 6 busts (e.g., calm neutral, fierce anger with furrowed brows, startled surprise, restrained grief/melancholy, subtle knowing smirk, resolute determination) — describe exact brow tension, eye aperture, eyelid crease, and mouth shape for each.
            4. Art Style (Background Stripped): Match the project art style's linework, eye rendering, and shading cleanly without background scenes or dark lighting distortion.
            5. Background & Cleanliness Lock: Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero speech bubbles, zero comic SFX, zero text emotion labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an expression sheet:
            Exclude inconsistent identity or hairstyle across panels, changed eye color or outfit collar, full-body figures, overlapping heads, complex backgrounds, dark dramatic shadows, heavy panel borders, text labels, emotion captions, speech bubbles, watermarks, distorted facial anatomy.
            """
    ),

    /** 角色状态变体图（战损/换装/施法/变身等，纯白无影底，锁定基础身份）。 */
    STATE(
            AssetVisualKind.STATE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character State Variant Design Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Sheet Mode & Identity Lock: Begin with "Official character design state-variant reference sheet, full-body view, clear studio projection". Explicitly lock the exact same character identity, facial features, body proportions, and core silhouette from the reference/anchor visual so the character remains unmistakably recognizable.
            2. Art Style (Background Stripped): Preserve the project art style's linework, shading, and texture rendering while stripping scene environments and depth-of-field blur.
            3. Specific State Transformation Details: Precisely visualize the target state requested by the asset context or user instruction (e.g., battle-damaged torn sleeves, dried mud/ash stains, bandaged forearm, disheveled hair strands, ceremonial/alternate attire, restrained spiritual aura or awakened eyes) with concrete physical textures, wear patterns, and color accents.
            4. Controlled Pose & Uncropped Framing: Full head-to-toe centered figure with clean top/bottom margins; natural restrained stance or slight controlled ready pose that clearly displays every state change without obscuring torso or face.
            5. Background & Lighting Lock: Pure solid seamless white background (#FFFFFF), clean even studio lighting (allowing only restrained localized glow on the character if the state explicitly requires magical/energy effects, without darkening or tinting the white backdrop), zero scenery, zero text labels, zero watermarks, zero borders.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a state-variant sheet:
            Exclude changed face or unrecognizable character identity, complex scene background, dark or gradient backdrop, excessive obscuring smoke or particle clutter, cropped head or feet, multiple characters, text labels, borders, watermarks, extra limbs, malformed hands.
            """
    ),

    /** 角色实景定妆场景图（完整环境与影视光影融合）。 */
    CONTEXT(
            AssetVisualKind.CONTEXT,
            false,
            "16:9 widescreen cinematic frame",
            """
            [TARGET ARTIFACT: Character In-Context Environmental Concept Frame — Full Cinematic Scene]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Cinematic Framing & Story Shot: Begin with "Cinematic anime/film concept keyframe, medium-full or wide environmental character shot" placing the character naturally inside a story-accurate environment from the chapter/project world. Specify camera angle, lens perspective, rule-of-thirds composition, and foreground/midground/background layering.
            2. Strict Character Consistency: Lock the character's exact facial features, hairstyle, layered costume, materials, and color palette from the asset profile and reference/anchor visuals; specify natural in-scene posture, gaze direction, and restrained narrative action.
            3. Environmental Storytelling & Props: Describe concrete architectural structures, terrain, weather, vegetation, and story props around the character with tactile surface realism.
            4. Full Art Style & Atmospheric Lighting: Apply the COMPLETE project art style (including brushwork, color grading, atmospheric perspective, depth of field, and volumetric/rim lighting); specify time of day, key-light direction, rim highlights on hair/shoulders, environmental bounce light, and cohesive color harmony.
            5. Clean Frame Purity: Single cohesive cinematic frame, zero speech bubbles, zero subtitles, zero UI overlays, zero split panels, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an in-context character scene:
            Exclude plain white studio backdrop, stiff turnaround A-pose, inconsistent character face or costume, flat unlit compositing, split panels, comic borders, speech bubbles, text, subtitles, watermarks, anatomical distortion, malformed hands.
            """
    ),

    /** 场景设定图（严格纯空镜、严禁人物、三层空间纵深与光影）。 */
    SCENE_DESIGN(
            AssetVisualKind.SCENE_DESIGN,
            false,
            "16:9 widescreen architectural establishing concept art",
            """
            [TARGET ARTIFACT: Empty Environment / Location Concept Design Art — Strictly Zero People]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Establishing Concept Mode & Strict No-People Rule: Begin with "Production-grade environment concept art, wide establishing architectural/landscape design, strictly empty scene with zero people, no characters, and no human silhouettes". Specify camera height, eye-level or slightly elevated wide framing, and spatial scale.
            2. Project Art Style & Render Language: Apply the full project art style (linework/brushwork, painterly texture, color mood, filmic depth, and worldbuilding era/genre tone).
            3. Three-Layer Spatial Depth: Explicitly compose and describe:
               - Foreground framing elements (e.g., weathered stone steps, wet flagstones, gnarled pine branch, carved archway edge);
               - Midground hero architectural/spatial focal area (exact building style, structural layout, roofs, walls, courtyard, interior furnishings, key landmarks);
               - Background horizon and geographic extension (distant misty mountain ridges, river bends, city rooftops, layered sky/clouds).
            4. Surface Materials & Storytelling Wear: Specify tactile materials and age/weathering (damp moss, chipped plaster, oxidized bronze, dark aged timber grain, cracked slate, dust motes).
            5. Time of Day, Weather & Lighting Architecture: Specify exact time of day, weather condition, primary light source direction, shadow fall, atmospheric haze/aerial perspective, and dominant + accent color palette (e.g., muted slate-blue shadows with warm lantern amber accents).
            6. Purity Lock: Strictly empty uninhabited location, zero pedestrians, zero crowds, zero garbled signboard text, zero frame borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an empty environment concept sheet:
            Exclude any people, characters, human figures, pedestrians, crowds, human silhouettes, animals distracting from architecture, readable garbled text or signage, split panels, comic frames, speech bubbles, lens flare overexposure, UI overlays, watermarks.
            """
    ),

    /** 道具工业级多角度概念设定表（纯白无影底，含正/侧/背及微距细节拆解，严禁出现人手）。 */
    PROP_DESIGN(
            AssetVisualKind.PROP_DESIGN,
            true,
            "16:9 or 1:1 studio prop concept sheet",
            """
            [TARGET ARTIFACT: Multi-Angle Prop Concept Design Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt as cohesive prose (NO markdown headings, NO Chinese text):
            1. Prop Sheet Mode & Multi-Angle Layout: Begin with "Official production prop concept design sheet, multi-angle studio turnaround on a pure solid white canvas". Arrange crisp, unobstructed views of the EXACT SAME prop with unified scale and proportions: primary full front view on the left, side-profile thickness view and full back view arranged neatly to the right, plus one crisp macro close-up detail callout showcasing key surface engravings, cracks, joints, or mechanical/runic craftsmanship.
            2. Art Style (Background Stripped): Apply the project art style's linework precision and high-detail material rendering ONLY; strip environment scenery and background clutter.
            3. Object Form, Scale & Construction: Precisely describe overall geometric silhouette, apparent physical scale (e.g., palm-sized circular mirror, two-handed blade), edge thickness, symmetry or deliberate asymmetrical wear/damage, component joints, handle/pommel/clasp/inlay structure, and exact crack or pattern topology kept identical across all views.
            4. Physically Believable Materials & Aging: Specify exact surface substances and patina (e.g., tarnished greenish-gray oxidized bronze, fine hairline craze cracks, chipped bevels, matte aged lacquer, worn leather wrapping, dull forged steel, subtle recessed relief motifs) with tactile physical weight and zero cheap plastic gloss.
            5. Background & Lighting Lock: Pure solid seamless white background (#FFFFFF), clean even top-side studio product lighting that reveals relief depth and metallic roughness without casting heavy floor shadows; strictly NO human hands holding the prop, NO characters, NO environment table/scenery, NO text callouts/arrows/labels, NO borders, NO watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a prop concept sheet:
            Exclude human hands, fingers holding object, characters, table or environment scenery, complex background, gray or gradient backdrop, heavy floor shadows, inconsistent prop shape across views, cheap glossy plastic texture, text labels, dimension arrows, callout numbers, borders, watermarks.
            """
    );

    /** 按 {@link AssetVisualKind} 建立的不可变 O(1) 模板索引。 */
    private static final Map<AssetVisualKind, VisualPromptTemplate> INDEX_BY_KIND = buildIndex();

    /** 对应的资产图片视觉类型。 */
    private final AssetVisualKind visualKind;

    /** 是否要求纯白无影底（#FFFFFF）与棚拍平光规范。 */
    private final boolean pureWhiteBackground;

    /** 建议画幅比例提示。 */
    private final String recommendedAspectHint;

    /** 正向英文生图提示词起草规则。 */
    private final String positivePromptRule;

    /** 负向英文约束提示词起草规则。 */
    private final String negativePromptRule;

    /**
     * 按资产图片类型获取对应的专项英文提示词模板。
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
