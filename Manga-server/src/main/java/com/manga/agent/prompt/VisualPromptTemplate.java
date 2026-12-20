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
 * 按 {@link AssetVisualKind} 维护全部 9 类资产图片的工业级分模块纯英文提示词规范模板，
 * 显式区分纯白无影底设定单、纯空镜场景设定图与实景角色融合图，并统一采用单行模块标签格式以支持前端结构化分块编辑与局部回译。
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
            Write a production-ready PURE ENGLISH image generation prompt using all 9 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【视图与构图】) Begin with "Official character design reference sheet, full-body front view, 0-degree orthographic eye-level projection, zero wide-angle distortion". Place the single character strictly centered, complete head-to-toe uncropped with ~8% clean margin above head and below feet.
            [Art Style] (zh: 【画风与渲染】) Strictly lock to the project's locked art style and World Visual Bible rendering medium (linework, brushwork/shading, and material rendering) ONLY — never invent an alternate rendering style; explicitly strip any environment/scenery, depth-of-field blur, film vignette, or heavy dramatic shadows from the style description.
            [Body & Proportions] (zh: 【身份与身材】) Specify gender, visual age, body build, head-to-body ratio (e.g., slender 7.5-head proportions, narrow or broad shoulders), and upright silhouette — do NOT repeat clothing details here.
            [Face & Expression] (zh: 【样貌与神态】) Translate every facial trait into camera-visible details (zero literary metaphors): exact face shape, skin tone, eyebrow shape, eye shape and iris color, nose/lips, marks/scars/stubble/wrinkles/facial veil, calm neutral expression looking straight ahead.
            [Hair & Headwear] (zh: 【发型与发饰】) Specify exact hair color, texture, parting/bangs direction, layers and length, bun/braid structure, and hairpin/crown/jade ornaments and materials.
            [Costume & Accessories] (zh: 【服饰与配饰】) Describe garments strictly inside-out: inner collar/lining, middle tunic/robe tailoring, sleeve width, overlap direction, embroidered/woven motifs, weathering/wear, waist belt/sash and hanging accessories, lower garment/trousers/skirts, and footwear/sole trim.
            [Palette & Materials] (zh: 【配色与材质】) State dominant (60%), secondary (30%), and accent (10%) colors with clear fabric, metal, leather, or jade surface textures.
            [Pose & Action] (zh: 【姿势与动作】) Standard neutral standing A-pose, arms slightly away from the torso with relaxed open fingers so sleeves and waist silhouette remain completely unobstructed, feet planted naturally at shoulder width.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast floor shadows, zero gradients, zero floating particles or aura VFX, zero text labels, zero watermarks, zero borders.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated phrases, no prose) for a pure-white-background front character sheet:
            Exclude complex background, gray or gradient backdrop, cast shadows, dramatic dark lighting, perspective distortion, cropped head or feet, dynamic action pose, multiple characters, text annotations, labels, color swatches, borders, watermarks, extra limbs, malformed hands or fingers. Never contradict any explicitly requested scar, accessory, or costume feature.
            """,
            List.of(
                    new SectionTag("Face & Expression", "样貌与神态"),
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Costume & Accessories", "服饰与配饰")
            )
    ),

    /** 角色正侧面全身设定图（纯白无影底，强绑定正面基准图身份与服装结构）。 */
    SIDE(
            AssetVisualKind.SIDE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 90-Degree Side Profile Reference Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using all 9 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【视图与构图】) Begin with "Official character design reference sheet, full-body 90-degree side profile view, strict orthographic projection, zero perspective distortion". Explicitly enforce strict identity, height, silhouette, and outfit consistency with the reference/anchor visual; full head-to-toe uncropped centered figure facing right (or left) with clean top/bottom margins.
            [Art Style] (zh: 【画风与渲染】) Match the exact lineweight, brushwork, shading, and texture language of the project art style and anchor visual while stripping scenery, DOF blur, and moody lighting.
            [Body & Proportions] (zh: 【身份与身材】) Preserve identical gender, visual age, build, head-to-body ratio, neck/shoulder posture, and upright side silhouette from the anchor visual.
            [Face & Profile] (zh: 【侧面轮廓与神态】) Precisely describe the side facial silhouette: forehead slope, nose bridge height, lip/chin line, jawline, ear and ear jewelry, facial veil/marks seen in profile, calm neutral gaze straight forward.
            [Hair & Headwear] (zh: 【发型与发饰】) Describe side-profile bangs, back-of-head hair flow and length, hair bun/ribbon/hairpin side geometry and materials matching the anchor visual.
            [Costume & Accessories] (zh: 【服饰与配饰】) Detail side collar height, sleeve drape and width from the side, torso garment layering, front-vs-back hem difference, waist belt thickness, side-hanging jade/pouch/sheath geometry, trouser/skirt drape, and boot side profile and heel shape.
            [Palette & Materials] (zh: 【配色与材质】) Preserve the exact 60/30/10 dominant, secondary, and accent color hierarchy and tactile fabric/metal textures from references/anchors.
            [Pose & Action] (zh: 【姿势与动作】) Straight neutral standing side-profile pose, arms hanging naturally slightly staggered or along sides without hiding the waist silhouette, upright balanced stance.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero environment elements, zero text labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a side-profile white-background sheet:
            Exclude three-quarter view, front view, inconsistent face or outfit, changed hair or colors, complex background, gray or gradient backdrop, heavy shadows, cropped head or feet, multiple figures, dynamic running pose, text labels, watermarks, borders, extra limbs, malformed hands.
            """,
            List.of(
                    new SectionTag("Face & Profile", "侧面轮廓与神态"),
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Costume & Accessories", "服饰与配饰")
            )
    ),

    /** 角色正背面全身设定图（纯白无影底，强绑定正面基准图后背结构与发饰）。 */
    BACK(
            AssetVisualKind.BACK,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character 180-Degree Back View Reference Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using all 8 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【视图与构图】) Begin with "Official character design reference sheet, full-body 180-degree back view, strict orthographic projection, zero perspective distortion". Explicitly enforce strict consistency with the reference/anchor visual; character faces completely away from camera, full head-to-toe uncropped centered with clean margins.
            [Art Style] (zh: 【画风与渲染】) Match exact linework, shading, and material rendering of the project art style and anchor visual with scenery and atmospheric shadows stripped.
            [Body & Proportions] (zh: 【身份与身材】) Preserve identical height, slender/broad shoulder ratio, waist silhouette, and head-to-body proportions matching the front view.
            [Hair & Headwear] (zh: 【后脑发型与发饰】) Describe back-of-head hair parting/flow, hair length and layering, braid/bun/ribbon/crown/hairpin rear structure and fasteners.
            [Costume & Accessories] (zh: 【后背服饰与配饰】) Detail rear collar and shoulder seams, upper-back embroidery/motifs/cloak folds, rear belt knot and hanging accessories seen from behind, lower robe/hem/trousers fall, and rear boot heels.
            [Palette & Materials] (zh: 【配色与材质】) Keep dominant (60%), secondary (30%), and accent (10%) colors, fabric textures, and weathering strictly identical to references/anchors.
            [Pose & Action] (zh: 【姿势与动作】) Standard upright neutral A-pose from behind, arms slightly away from torso so back seams and waist ties remain clearly visible, matching head-to-foot height of front view.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero cast shadows, zero background props, zero text labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a back-view white-background sheet:
            Exclude looking back over shoulder, front or side face visible, inconsistent costume or colors, complex background, gray or gradient backdrop, cast shadows, cropped head or feet, multiple figures, text annotations, borders, watermarks, anatomical errors.
            """,
            List.of(
                    new SectionTag("Hair & Headwear", "后脑发型与发饰"),
                    new SectionTag("Costume & Accessories", "后背服饰与配饰")
            )
    ),

    /** 角色横版正/侧/背三视图设定表（纯白无影底，严格等高对齐）。 */
    TURNAROUND(
            AssetVisualKind.TURNAROUND,
            true,
            "16:9 or 3:2 widescreen horizontal turnaround sheet",
            """
            [TARGET ARTIFACT: 3-View Character Turnaround Model Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using all 9 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【三视图布局】) Begin with "Official production-grade character turnaround model sheet, orthographic reference sheet on a wide horizontal canvas". Display three separate full-body views of the EXACT SAME character arranged evenly side-by-side from left to right: leftmost 0-degree front view, center 90-degree side profile view, rightmost 180-degree back view, with strict head-height alignment, identical foot baseline, generous even spacing, zero overlap, and uncropped framing.
            [Art Style] (zh: 【画风与渲染】) Apply the project's art style linework, shading, and material rendering ONLY; strip environment backgrounds, shallow depth of field, and heavy dramatic shadows.
            [Body & Proportions] (zh: 【身份与身材】) Specify identical gender, visual age, body build, head-to-body ratio, and upright silhouette locked across all three views.
            [Face & Expression] (zh: 【样貌与神态】) Specify consistent face shape, skin tone, eyes/iris color, brows, nose, lips, marks/veil, and calm neutral expression visible consistently across front and side profile views.
            [Hair & Headwear] (zh: 【发型与发饰】) Detail hair color, parting, bangs, back hair length/layers, bun/braid and hairpin/ornament geometry consistent across front, side, and back angles.
            [Costume & Accessories] (zh: 【服饰与配饰】) Detail complete inside-out layered garments, collar, sleeves, embroidery, weathering, waist sash/knot/pendants, lower skirt/trousers, and boots strictly consistent from front, side, and rear angles.
            [Palette & Materials] (zh: 【配色与材质】) Lock the exact 60/30/10 color hierarchy and tactile material rendering uniformly across all three views.
            [Pose & Action] (zh: 【三视图站姿】) All three views stand in a relaxed neutral standing A-pose, arms slightly away from torso so clothing structure is fully legible, upright posture with zero dramatic action twist.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero floor shadows, zero gradients, zero dividing frames/boxes, zero text labels (no "Front/Side/Back" text), zero color swatch bars, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a 3-view turnaround sheet:
            Exclude inconsistent character design across views, mismatched heights or misaligned baselines, overlapping figures, fewer or more than three views, missing back or side view, complex background, gray or gradient backdrop, dramatic shadows, panel dividers, borders, English or Chinese text labels, color palettes, watermarks, cropped heads or feet, extra limbs, malformed hands.
            """,
            List.of(
                    new SectionTag("Face & Expression", "样貌与神态"),
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Costume & Accessories", "服饰与配饰")
            )
    ),

    /** 角色多宫格表情设定集（纯白无影底，锁定同一角色身份）。 */
    EXPRESSIONS(
            AssetVisualKind.EXPRESSIONS,
            true,
            "16:9 or 3:2 widescreen expression grid",
            """
            [TARGET ARTIFACT: Character Facial Expression Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using all 7 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【六宫格布局】) Begin with "Official character facial expression reference sheet on a clean horizontal pure white canvas". Arrange 6 distinct head-and-shoulders portraits in an even, uncluttered 2-row by 3-column grid with consistent scale, head size, and clean white spacing between portraits (no heavy panel boxes).
            [Art Style] (zh: 【画风与渲染】) Strictly lock to the project art style and World Visual Bible rendering medium (linework, eye rendering, and shading) cleanly without background scenes or dark lighting distortion.
            [Face & Identity] (zh: 【样貌与身份】) Lock the exact same character across all 6 portraits matching anchor/reference visual: identical facial bone structure, skin tone, eye shape, iris color, brows, nose, lips, and any scars/marks/veil.
            [Hair & Headwear] (zh: 【发型与发饰】) Lock exact hairstyle, hair color, bangs direction, framing strands, bun/braid, and hair accessories identically across all 6 busts.
            [Collar & Accessories] (zh: 【领口与配饰】) Keep visible neckwear, inner/outer collar layering, shoulder drapery, earrings, and palette strictly consistent across all 6 portraits.
            [Expressions] (zh: 【六宫格微表情】) Specify 6 clear, expressive, character-appropriate facial micro-expressions across the 6 busts (e.g., calm neutral, fierce anger, startled surprise, restrained grief/melancholy, subtle knowing smirk, resolute determination) with concrete brow tension, eye aperture, eyelid crease, and mouth shape for each.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), flat even shadowless studio lighting, zero speech bubbles, zero comic SFX, zero text emotion labels, zero borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an expression sheet:
            Exclude inconsistent identity or hairstyle across panels, changed eye color or outfit collar, full-body figures, overlapping heads, complex backgrounds, dark dramatic shadows, heavy panel borders, text labels, emotion captions, speech bubbles, watermarks, distorted facial anatomy.
            """,
            List.of(
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Collar & Accessories", "领口与配饰")
            )
    ),

    /** 角色状态变体图（战损/换装/施法/变身等，纯白无影底，锁定基础身份）。 */
    STATE(
            AssetVisualKind.STATE,
            true,
            "2:3 or 3:4 full-body portrait",
            """
            [TARGET ARTIFACT: Character State Variant Design Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using all 9 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【视图与构图】) Begin with "Official character design state-variant reference sheet, full-body view, clear studio projection". Full head-to-toe centered uncropped figure with clean top/bottom margins, locking unmistakable identity continuity with the reference/anchor visual.
            [Art Style] (zh: 【画风与渲染】) Preserve the project art style's linework, shading, and texture rendering while stripping scene environments and depth-of-field blur.
            [Body & Proportions] (zh: 【身份与身材】) Lock identical gender, visual age, body build, head-to-body proportions, and core silhouette from the anchor visual.
            [Face & Expression] (zh: 【样貌与神态】) Lock exact facial features and identity while adapting expression/gaze/facial details (e.g., dust, sweat, awakened iris glow, tense brows) to fit the target state.
            [Hair & Headwear] (zh: 【发型与发饰】) Preserve base hair color, length, and headwear while reflecting state changes (e.g., loosened strands, wind-tousled hair, slightly askew hairpin).
            [Costume & Accessories] (zh: 【服饰与配饰】) Maintain recognizable base garments or requested alternate attire, detailing exact state modifications (e.g., torn sleeves, singed hem, mud/ash stains, bandaged forearm, ceremonial robes).
            [Palette & Materials] (zh: 【配色与材质】) Preserve base color palette while adding concrete surface textures, wear patterns, and localized state accent colors.
            [State & Pose] (zh: 【状态变化与姿态】) Precisely describe the core state transformation/effects (e.g., battle-damaged condition, restrained spiritual energy around hands/weapon) and a natural controlled standing or ready pose that clearly displays every change without obscuring face or torso.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), clean even studio lighting (allowing only restrained localized glow on the character if the state requires energy effects, without tinting or darkening the white backdrop), zero scenery, zero text labels, zero watermarks, zero borders.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a state-variant sheet:
            Exclude changed face or unrecognizable character identity, complex scene background, dark or gradient backdrop, excessive obscuring smoke or particle clutter, cropped head or feet, multiple characters, text labels, borders, watermarks, extra limbs, malformed hands.
            """,
            List.of(
                    new SectionTag("Face & Expression", "样貌与神态"),
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Costume & Accessories", "服饰与配饰")
            )
    ),

    /** 角色实景定妆场景图（完整环境与影视光影融合）。 */
    CONTEXT(
            AssetVisualKind.CONTEXT,
            false,
            "16:9 widescreen cinematic frame",
            """
            [TARGET ARTIFACT: Character In-Context Environmental Concept Frame — Full Cinematic Scene]
            Write a production-ready PURE ENGLISH prompt using all 9 modular single-line sections below in exact order, separated by single newlines (NO Markdown headings/bold/bullets, NO extra sections, NO Chinese inside value; mirror the exact matching Chinese labels and line order in zh; omit a section ONLY when explicitly permitted by the non-human form override rule):
            [Framing & View] (zh: 【镜头构图】) Begin with "Full-frame narrative environmental character keyframe, medium-full or wide environmental character shot". Specify camera angle, lens perspective, rule-of-thirds composition, and foreground/midground/background depth.
            [Art Style] (zh: 【画风与渲染】) Strictly lock to the COMPLETE project art style and World Visual Bible rendering medium (linework/brushwork, shading, color grading, atmospheric perspective, and surface treatment) consistently across both the character and the surrounding environment — NEVER mix conflicting rendering media between character and background.
            [Body & Proportions] (zh: 【身份与身材】) Lock the character's exact visual age, build, height proportions, and silhouette from the asset profile and anchor visual.
            [Face & Expression] (zh: 【样貌与神态】) Lock exact facial features, skin tone, eye shape/iris color, marks/veil, and specify a natural narrative expression and gaze direction fitting the scene.
            [Hair & Headwear] (zh: 【发型与发饰】) Lock exact hairstyle, hair color, length, bun/ornaments, showing natural environmental physics (e.g., gentle breeze or damp strands).
            [Costume & Accessories] (zh: 【服饰与配饰】) Lock exact layered costume, fabrics, embroidery, accessories, and 60/30/10 palette from the anchor visual, reacting naturally to movement and weather.
            [Pose & Action] (zh: 【实景动作与交互】) Describe natural in-scene posture, body weight shift, restrained narrative action, and physical interaction with story props or terrain (NO stiff turnaround A-pose).
            [Environment & Props] (zh: 【环境与陈设】) Describe concrete story-accurate architecture, terrain, weather, vegetation, and surrounding props with tactile surface realism.
            [Atmosphere & Lighting] (zh: 【氛围与影视布光】) Specify time of day, key-light direction, rim highlights on hair/shoulders, environmental bounce light, volumetric mist/haze, color harmony, and clean single-frame purity (zero speech bubbles, zero subtitles, zero UI overlays, zero split panels, zero watermarks).
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an in-context character scene:
            Exclude plain white studio backdrop, stiff turnaround A-pose, inconsistent character face or costume, flat unlit compositing, split panels, comic borders, speech bubbles, text, subtitles, watermarks, anatomical distortion, malformed hands.
            """,
            List.of(
                    new SectionTag("Face & Expression", "样貌与神态"),
                    new SectionTag("Hair & Headwear", "发型与发饰"),
                    new SectionTag("Costume & Accessories", "服饰与配饰")
            )
    ),

    /** 场景设定图（严格纯空镜、严禁人物、三层空间纵深与光影）。 */
    SCENE_DESIGN(
            AssetVisualKind.SCENE_DESIGN,
            false,
            "16:9 widescreen establishing location design",
            """
            [TARGET ARTIFACT: Empty Environment / Location Concept Design Art — Strictly Zero People]
            Write a production-ready PURE ENGLISH prompt using EXACTLY these 7 modular single-line sections separated by single newlines (NO Markdown headings/bold/bullets, NO Chinese inside value; mirror the exact matching Chinese labels in zh):
            [Framing & View] (zh: 【构图与视角】) Begin with "Production-grade wide establishing location design, strictly empty scene with zero people, no characters, and no human silhouettes". Specify camera height, wide framing, spatial scale, and viewing direction (including spatial linkage to parent or neighboring locations when provided).
            [Art Style] (zh: 【画风与渲染】) Strictly lock to the project's locked art style and World Visual Bible rendering medium verbatim (exact linework/brushwork/shading/rendering medium, color mood, and era tone) — NEVER invent a different rendering technique or drift into conflicting photorealistic/3D/painterly media outside the locked project style.
            [Spatial Layout] (zh: 【空间纵深】) Explicitly compose foreground framing elements, midground hero architectural/spatial focal area, and distant background horizon/geographic extension that visually echoes parent or neighboring locations in the same world when applicable.
            [Architecture & Props] (zh: 【建筑与陈设】) Describe exact building grammar, roof/wall/courtyard/interior structures, furniture, vegetation, and environmental storytelling landmarks strictly consistent with the World Visual Bible and related locations.
            [Materials & Weathering] (zh: 【材质与年代感】) Specify surface materials and aging (e.g., rammed earth, aged thatch, weathered timber, river stone, moss, oxidized metal) rendered strictly within the project's locked visual medium and World Visual Bible material dictionary.
            [Weather & Lighting] (zh: 【天气与光影色调】) Specify exact time of day, weather condition, primary light source direction, shadow fall, atmospheric perspective, and dominant + accent color palette harmonized with the World Visual Bible color script.
            [Scene Purity] (zh: 【空镜纯净约束】) Strictly empty uninhabited location, zero pedestrians, zero crowds, zero human silhouettes, zero garbled signboard text, zero frame borders, zero watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for an empty environment concept sheet:
            Exclude any people, characters, human figures, pedestrians, crowds, human silhouettes, animals distracting from architecture, readable garbled text or signage, split panels, comic frames, speech bubbles, lens flare overexposure, UI overlays, watermarks.
            """,
            List.of()
    ),

    /** 道具工业级多角度概念设定表（纯白无影底，含正/侧/背及微距细节拆解，严禁出现人手）。 */
    PROP_DESIGN(
            AssetVisualKind.PROP_DESIGN,
            true,
            "16:9 or 1:1 studio prop concept sheet",
            """
            [TARGET ARTIFACT: Multi-Angle Prop Concept Design Sheet — Pure White Background]
            Write a production-ready PURE ENGLISH prompt using EXACTLY these 6 modular single-line sections separated by single newlines (NO Markdown headings/bold/bullets, NO Chinese inside value; mirror the exact matching Chinese labels in zh):
            [Framing & View] (zh: 【多角度布局】) Begin with "Official production prop concept design sheet, multi-angle studio turnaround on a pure solid white canvas". Arrange crisp unobstructed views of the EXACT SAME prop with unified scale: primary full front view on the left, side-profile thickness view and full back view arranged neatly to the right, plus one crisp macro close-up detail callout.
            [Art Style] (zh: 【画风与渲染】) Apply the project art style's linework precision and high-detail material rendering ONLY; strip environment scenery and background clutter.
            [Form & Construction] (zh: 【造型与结构】) Precisely describe overall geometric silhouette, apparent physical scale (e.g., palm-sized circular mirror, two-handed blade), edge thickness, symmetry or deliberate asymmetrical wear, and component joints/handle/clasp/inlay construction kept identical across all views.
            [Motifs & Details] (zh: 【纹饰与细节】) Detail surface engravings, recessed relief motifs, hairline cracks, notches, runic patterns, and exact crack/pattern topology highlighted in the macro callout and kept identical across views.
            [Materials & Aging] (zh: 【材质与做旧】) Specify physically believable substances and patina (e.g., tarnished greenish-gray oxidized bronze, chipped bevels, matte aged lacquer, worn leather wrapping, dull forged steel) with tactile physical weight and zero cheap plastic gloss.
            [Background & Lighting] (zh: 【背景与打光】) Pure solid seamless white background (#FFFFFF), clean even top-side studio product lighting revealing relief depth without heavy floor shadows; strictly NO human hands holding the prop, NO characters, NO environment table/scenery, NO text callouts/arrows/labels, NO borders, NO watermarks.
            """,
            """
            Write a concise PURE ENGLISH negative constraint list (comma-separated) for a prop concept sheet:
            Exclude human hands, fingers holding object, characters, table or environment scenery, complex background, gray or gradient backdrop, heavy floor shadows, inconsistent prop shape across views, cheap glossy plastic texture, text labels, dimension arrows, callout numbers, borders, watermarks.
            """,
            List.of()
    );

    /** 单个分模块提示词的中英文标签对。 */
    public record SectionTag(String enTag, String zhTag) {
        /** 格式化为指令中引用的双语模块标识。 */
        public String formattedPair() {
            return "[%s] (【%s】)".formatted(enTag, zhTag);
        }
    }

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

    /** 非人形/真身形态覆盖时允许省略的人体专属模块白名单，其余模块必须保持固定顺序输出。 */
    private final List<SectionTag> optionalNonHumanSections;

    /** 返回供提示词指令引用的非人形可省略模块双语列表，空列表返回空串。 */
    public String formatOptionalNonHumanSections() {
        return optionalNonHumanSections.stream()
                .map(SectionTag::formattedPair)
                .collect(Collectors.joining(", "));
    }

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
