package com.manga.service.storyboard;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.*;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectService;
import com.manga.service.StoryAgentClient;
import com.manga.service.StoryAgentRequest;
import com.manga.service.WorldVisualBibleCodec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.manga.common.exception.BusinessException.conflict;
import static org.springframework.util.StringUtils.hasText;

/** 按场内顺序导演一段。脚本全文由导演生成，末帧单独传给下一段。 */
@Service
@RequiredArgsConstructor
public class PerformanceDirector {
    private static final Pattern PUNCTUATION = Pattern.compile("[\\p{P}\\p{Z}\\s]+");
    private static final Pattern TIMING = Pattern.compile(
            "(?im)^\\h*镜头\\h*\\d+[\\h｜|：:（(]+(\\d+(?:\\.\\d+)?)\\h*[s秒]?\\h*[-–—~～至→]\\h*(\\d+(?:\\.\\d+)?)");
    private static final Pattern REFERENCE = Pattern.compile("[@＠]\\h*图片?\\h*\\d*");

    private final StoryAgentClient agents;
    private final ProjectService projects;
    private final ProjectAssetService assets;
    private final ProjectArtStyleResolver styles;
    private final WorldVisualBibleCodec world;
    private final ChangeSetCodec codec;

    public List<BoardImage> images(long projectId, long chapterId, long userId, StoryboardPlan plan) {
        var cast = plan.scenes().stream().flatMap(scene -> scene.beats().stream())
                .flatMap(beat -> beat.assets().stream()).distinct().toList();
        if (cast.isEmpty()) return List.of();
        return available(assets.chapter(projectId, chapterId, userId), cast);
    }

    private List<BoardImage> available(List<Asset> catalog, List<BoardAsset> cast) {
        var result = new ArrayList<BoardImage>();
        for (var asset : catalog) {
            var states = cast.stream().filter(ref -> ref.assetId() == asset.id()).toList();
            if (states.isEmpty()) continue;
            for (var visual : asset.visuals()) {
                if (visual.currentArtifactId() == null || !hasText(visual.previewUrl())) continue;
                String name = asset.fields().displayName();
                if (visual.variantId() != null) {
                    var state = states.stream().filter(ref -> visual.variantId().equals(ref.variantId())).findFirst();
                    if (state.isEmpty()) continue;
                    name += " · " + state.get().stateName();
                }
                if (hasText(visual.displayName())) name += " · " + visual.displayName();
                result.add(new BoardImage(visual.currentArtifactId(), asset.id(), visual.variantId(), name, visual.previewUrl()));
            }
        }
        return result;
    }

    public DirectorScript direct(StoryAgentRequest request, BoardSource source, BoardScene scene, BoardBeat beat,
                                 DirectorScript previous, List<Long> artifactIds, String feedback) {
        var project = projects.requireOwnedProject(source.projectId(), source.userId());
        var style = styles.resolve(project);
        var catalog = assets.chapter(source.projectId(), source.chapterId(), source.userId());
        var byId = catalog.stream().collect(Collectors.toMap(Asset::id, Function.identity()));
        var ids = Set.copyOf(beat.blockIds());
        var blocks = source.script().scenes().stream().flatMap(item -> item.content().stream())
                .filter(block -> ids.contains(block.id())).toList();

        var input = new LinkedHashMap<String, Object>();
        input.put("projectName", source.projectName());
        input.put("chapterTitle", source.chapterTitle());
        input.put("aspectRatio", project.getAspectRatio());
        input.put("theme", project.getVisualTheme());
        if (style != null) {
            input.put("medium", style.name());
            input.put("artDirection", style.corePromptZh());
            input.put("avoid", style.negativePromptZh());
        }
        input.put("world", artGuide(project.getWorldVisualBibleJson()));
        input.put("scene", scene);
        input.put("beatId", beat.id());
        input.put("durationSeconds", beat.durationSeconds());
        input.put("original", source.original());
        input.put("blocks", blocks);
        input.put("assets", beat.assets().stream().map(ref -> design(byId.get(ref.assetId()), ref)).toList());
        input.put("pictures", pictures(catalog, beat, artifactIds));
        if (previous != null) {
            input.put("previousEndState", previous.endState());
            input.put("continuesScene", scene.beats().stream().anyMatch(item -> item.id().equals(previous.beatId())));
        }
        input.put("feedback", feedback);
        var reply = agents.complete(request, codec.write(input));
        var result = new DirectorScript(beat.id(), beat.durationSeconds(), artifactIds,
                reply.path("script").asText("").strip(), reply.path("endState").asText("").strip());
        validate(result);
        // 只核对生成稿，手动改稿可自由调整台词。标点和空白差异不影响匹配。
        String text = PUNCTUATION.matcher(result.script()).replaceAll("");
        int from = 0;
        for (var block : blocks) {
            if ("ACTION".equals(block.type())) continue;
            String line = PUNCTUATION.matcher(block.text()).replaceAll("");
            int offset = text.indexOf(line, from);
            if (offset < 0) throw conflict("「" + beat.title() + "」的导演脚本遗漏或改写了台词，请重试本段");
            from = offset + line.length();
        }
        return result;
    }

    /** 分类画法只取文字。生图时选过的画风参考图不进入本段。 */
    private WorldVisualBible artGuide(String json) {
        var bible = world.parseOrNull(json);
        if (bible == null || bible.guides() == null) return bible;
        var guides = new EnumMap<ProjectAssetKind, AssetArtGuide>(ProjectAssetKind.class);
        bible.guides().forEach((kind, guide) -> {
            if (hasText(guide.instruction())) guides.put(kind, new AssetArtGuide(guide.instruction(), null));
        });
        return new WorldVisualBible(bible.renderingMedium(), bible.colorScript(), bible.architectureMaterials(),
                bible.natureLandscape(), bible.avoidRules(), guides);
    }

    private Map<String, Object> design(Asset asset, BoardAsset ref) {
        if (asset == null) throw conflict("「" + ref.name() + "」已移出本章，请更新分镜");
        var data = new LinkedHashMap<String, Object>();
        data.put("assetId", asset.id());
        data.put("fields", asset.fields());
        if (ref.variantId() != null) {
            data.put("variant", asset.variants().stream().filter(item -> item.id() == ref.variantId()).findFirst()
                    .orElseThrow(() -> conflict("「" + ref.name() + "」的出场形态已变更，请更新分镜")));
        }
        return data;
    }

    /** 只给实际选中的图片编号，不发送预览地址、生图提示词和其他资产的参考关系。 */
    private Map<String, String> pictures(List<Asset> catalog, BoardBeat beat, List<Long> artifactIds) {
        if (artifactIds.isEmpty()) return Map.of();
        var options = available(catalog, beat.assets()).stream().collect(Collectors.toMap(BoardImage::artifactId, BoardImage::name));
        var pictures = new LinkedHashMap<String, String>();
        for (long id : artifactIds) {
            String name = options.remove(id);
            if (name == null) throw conflict("本段参考图已失效、重复或与出场形态不符，请重新选择");
            pictures.put("@图片" + (pictures.size() + 1), name);
        }
        return pictures;
    }

    /** 自动生成与手动编辑共用。编号只在本段有效，末帧通过名称衔接。 */
    public void validate(DirectorScript script) {
        if (!hasText(script.script()) || !hasText(script.endState())) throw conflict("导演脚本和结尾状态不能为空");
        var used = new HashSet<String>();
        var references = REFERENCE.matcher(script.script());
        while (references.find()) used.add(references.group());
        for (int i = 1; i <= script.artifactIds().size(); i++) {
            if (!used.remove("@图片" + i)) throw conflict("导演脚本未使用所选参考图 @图片" + i);
        }
        if (!used.isEmpty()) throw conflict("导演脚本包含无效的参考图编号");
        if (REFERENCE.matcher(script.endState()).find()) throw conflict("请在结尾状态中使用资产名称，避免跨段引用图片编号");

        var timing = TIMING.matcher(script.script());
        var cursor = BigDecimal.ZERO;
        while (timing.find()) {
            var start = new BigDecimal(timing.group(1));
            var end = new BigDecimal(timing.group(2));
            if (start.compareTo(cursor) != 0 || end.compareTo(start) <= 0)
                throw conflict("镜头时间须从 0 秒连续推进，不能留空或重叠");
            cursor = end;
        }
        if (cursor.compareTo(BigDecimal.valueOf(script.durationSeconds())) != 0)
            throw conflict("请按“镜头01｜起始秒–结束秒｜标题”标注时间，并拍满 " + script.durationSeconds() + " 秒");
    }
}
