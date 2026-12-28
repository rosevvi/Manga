package com.manga.service.storyboard;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.dto.*;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.service.ProjectAssetService;
import com.manga.service.ScriptEditor;
import com.manga.service.StoryAgentClient;
import com.manga.service.StoryAgentRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manga.common.enums.ProjectAssetKind.SCENE;
import static com.manga.common.exception.BusinessException.conflict;
import static org.springframework.util.StringUtils.hasText;

/** 一次规划整章。对模型使用短编号，入库前恢复到本次制作稿中的实际内容编号。 */
@Service
@RequiredArgsConstructor
public class StoryboardPlanner {
    private static final int MIN_PLANNED_SECONDS = 10;
    private final StoryAgentClient agents;
    private final ProjectAssetService assets;
    private final ChangeSetCodec codec;

    public StoryboardPlan plan(StoryAgentRequest request, BoardSource source, String feedback) {
        var catalog = assets.chapter(source.projectId(), source.chapterId(), source.userId());
        var numbers = new LinkedHashMap<String, String>();
        var input = new LinkedHashMap<String, Object>();
        input.put("projectName", source.projectName());
        input.put("chapterTitle", source.chapterTitle());
        input.put("overview", source.overview());
        input.put("original", source.original());
        input.put("script", numbered(source.script(), numbers));
        input.put("catalog", catalog.stream().map(asset -> identity(asset, numbers)).toList());
        input.put("feedback", feedback);
        var reply = agents.complete(request, codec.write(input));
        try {
            return normalize(source, codec.read(reply.toString(), StoryboardPlan.class), catalog, false);
        } catch (ChangeSetCorruptedException error) {
            throw conflict("分镜结果格式不正确，请重新规划");
        }
    }

    public StoryboardPlan validate(BoardSource source, StoryboardPlan plan) {
        return normalize(source, plan, assets.chapter(source.projectId(), source.chapterId(), source.userId()), true);
    }

    private ProductionScript numbered(ProductionScript script, Map<String, String> numbers) {
        var scenes = new ArrayList<ScriptScene>();
        for (var scene : script.scenes()) {
            var content = new ArrayList<ScriptBlock>();
            for (var block : scene.content()) {
                String number = String.valueOf(numbers.size() + 1);
                numbers.put(block.id(), number);
                content.add(new ScriptBlock(number, block.type(), block.text(), block.speaker(), block.emotion(), block.origin()));
            }
            scenes.add(new ScriptScene(null, scene.title(), scene.location(), scene.time(), scene.realityMode(),
                    null, null, content));
        }
        return new ProductionScript(script.synopsis(), scenes);
    }

    /** 只提供身份、形态和当前稿可定位的出场依据，不携带图片及生图配置。 */
    private Map<String, Object> identity(Asset asset, Map<String, String> numbers) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("assetId", asset.id());
        entry.put("kind", asset.assetKind());
        entry.put("name", asset.fields().displayName());
        entry.put("aliases", asset.aliases());
        entry.put("realityMode", asset.sceneRealityType());
        entry.put("variants", asset.variants().stream().map(state -> Map.of(
                "variantId", state.id(), "stateName", state.stateName(),
                "clue", Objects.toString(state.clue(), ""), "relation", Objects.toString(state.relation(), ""),
                "actions", Objects.toString(state.actions(), ""),
                "blockIds", asset.occurrences().stream().filter(point -> point.variantId() == state.id())
                        .map(point -> numbers.get(point.blockId())).filter(Objects::nonNull).distinct().toList())).toList());
        return entry;
    }

    private StoryboardPlan normalize(BoardSource source, StoryboardPlan plan, List<Asset> catalog, boolean manual) {
        if (plan == null || !hasText(plan.chapterSummary()) || plan.scenes() == null || plan.scenes().isEmpty())
            throw conflict("分镜缺少整章概述或场次");
        var byId = catalog.stream().collect(Collectors.toMap(Asset::id, Function.identity()));
        var owners = new LinkedHashMap<String, ScriptScene>();
        for (var scene : source.script().scenes()) {
            for (var block : scene.content()) owners.put(block.id(), scene);
        }
        var order = owners.keySet().iterator();
        int position = 0;
        var beatIds = new HashSet<String>();
        var result = new ArrayList<BoardScene>();
        for (var scene : plan.scenes()) {
            if (scene == null || !hasText(scene.title()) || !hasText(scene.realityMode())
                    || !ScriptEditor.SPACES.contains(scene.realityMode()) || scene.beats() == null || scene.beats().isEmpty())
                throw conflict("分镜场次缺少标题、叙事空间或剧情段");
            var beats = new ArrayList<BoardBeat>();
            var locations = new HashSet<Long>();
            ScriptScene origin = null;
            for (var beat : scene.beats()) {
                if (beat == null || !hasText(beat.title()) || beat.durationSeconds() <= 0 || !hasText(beat.purpose())
                        || !hasText(beat.summary()) || beat.blockIds() == null || beat.blockIds().isEmpty())
                    throw conflict("剧情段缺少标题、时长、目的、事件或剧本出处");
                if (!manual && beat.durationSeconds() < MIN_PLANNED_SECONDS)
                    throw conflict("《" + beat.title() + "》的剧情段不足 " + MIN_PLANNED_SECONDS + " 秒，请重新规划");
                var ids = new ArrayList<String>();
                for (var token : beat.blockIds()) {
                    if (!order.hasNext()) throw conflict("分镜包含多余的剧本内容编号");
                    String expected = order.next();
                    position++;
                    if (!expected.equals(token) && (manual || !String.valueOf(position).equals(token)))
                        throw conflict("分镜未按制作稿顺序覆盖第 " + position + " 条内容，请检查遗漏或重复");
                    if (!source.original()) {
                        if (origin == null) origin = owners.get(expected);
                        if (origin != owners.get(expected) || !origin.realityMode().equals(scene.realityMode()))
                            throw conflict("《" + scene.title() + "》跨越剧本场次或改变了叙事空间");
                    }
                    ids.add(expected);
                }
                String id = manual ? beat.id() : UUID.randomUUID().toString();
                if (!hasText(id) || !beatIds.add(id)) throw conflict("剧情段编号缺失或重复");
                beats.add(new BoardBeat(id, beat.title(), beat.durationSeconds(), beat.purpose(), beat.summary(),
                        beat.carryOver(), ids, references(scene, beat, byId, locations)));
            }
            result.add(new BoardScene(scene.title(), scene.realityMode(), scene.timeAndWeather(), scene.coreConflict(),
                    scene.emotionalArc(), scene.exclusions() == null ? List.of() : scene.exclusions(), beats));
        }
        if (order.hasNext()) throw conflict("分镜未覆盖制作稿结尾，请从第 " + (position + 1) + " 条内容继续规划");
        return new StoryboardPlan(plan.chapterSummary(), result);
    }

    private List<BoardAsset> references(BoardScene scene, BoardBeat beat, Map<Long, Asset> byId, Set<Long> locations) {
        if (beat.assets() == null) return List.of();
        var refs = new LinkedHashSet<BoardAsset>();
        for (var ref : beat.assets()) {
            var asset = ref == null ? null : byId.get(ref.assetId());
            if (asset == null) throw conflict("《" + beat.title() + "》引用了本章未关联的资产");
            if (asset.assetKind() == SCENE) {
                locations.add(asset.id());
                if (locations.size() > 1 || hasText(asset.sceneRealityType()) && !asset.sceneRealityType().equals(scene.realityMode()))
                    throw conflict("《" + scene.title() + "》的主场景与叙事空间不一致");
            }
            refs.add(reference(asset, ref.variantId()));
        }
        return List.copyOf(refs);
    }

    private BoardAsset reference(Asset asset, Long variantId) {
        String name = asset.fields().displayName();
        if (asset.variants().isEmpty() && variantId == null)
            return new BoardAsset(asset.id(), null, name, null, asset.assetKind().name());
        var state = asset.variants().stream().filter(item -> variantId == null
                        ? asset.variants().size() == 1 : variantId == item.id())
                .findFirst().orElseThrow(() -> conflict("请为「" + name + "」指定本章已有的形态"));
        return new BoardAsset(asset.id(), state.id(), name, state.stateName(), asset.assetKind().name());
    }
}
