package com.manga.service;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.*;
import com.manga.dto.ProjectAssetContracts.CreateAsset;
import com.manga.dto.ProjectAssetContracts.Fields;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.manga.common.enums.ProjectAssetKind.*;
import static com.manga.entity.AssetVariant.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:asset_design;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@Transactional
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class AssetDesignServiceTests {
    @Autowired AssetDesignService designs;
    @Autowired ProjectAssetService assets;
    @Autowired ProjectScriptService scripts;
    @Autowired StoryWorkspace workspace;
    @Autowired ScreenplayService screenplays;
    @Autowired JdbcTemplate db;

    private long project;
    private long chapter;
    private long version;
    private static final String SOURCE = "陆江仙寄身鉴子，湖上升起白雾。";

    @BeforeEach
    void prepare() {
        db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES (1,'湖畔','test','test')");
        project = db.queryForObject("SELECT id FROM manga_project WHERE name='湖畔'", Long.class);
        chapter = add(1);
        version = workspace.require(chapter).getVersion();
    }

    private long add(int number) {
        long id = scripts.createTaskChapter(project, "章" + number, null, SOURCE, "TXT", number, 1, "test").getId();
        screenplays.original(project, id, 1, new ScreenplayEdit(1, null, null));
        return id;
    }

    private DetectedAsset item(ProjectAssetKind kind, String name, String space, String quote) {
        return new DetectedAsset(kind, null, name, List.of(), space, null, "识别概述", List.of(quote), List.of(),
                List.of(new DetectedOccurrence(BASE, null, null, quote)));
    }

    private int identify(DetectedAsset... items) {
        return designs.identify(project, chapter, 1, version, new AssetRecognition(List.of(items)));
    }

    @Test
    void resolvesEmbodimentAndOnlyDesignsNewStatesAcrossChapters() {
        var character = new DetectedAsset(CHARACTER, null, "陆江仙", List.of("镜中人"), null, "PRIMARY",
                "意识寄身古镜", List.of("主体为陆江仙"), List.of(new DetectedVariant("鉴子", "寄身", "本体", "静止")),
                List.of(new DetectedOccurrence("鉴子", null, null, "陆江仙寄身鉴子")));
        assertThat(identify(item(PROP, "鉴子", null, "鉴子"), character)).isOne();
        var asset = assets.chapter(project, chapter, 1).getFirst();
        assertThat(asset.aliases()).containsExactly("镜中人");
        assertThat(asset.variants()).extracting(AssetVariantView::stateName).containsExactly(BASE, "鉴子");
        assertThat(asset.occurrences()).allSatisfy(point -> {
            assertThat(point.editionId()).isNull();
            assertThat(point.variantId()).isEqualTo(asset.variants().getLast().id());
            assertThat(SOURCE.substring(point.start(), point.end())).isEqualTo(point.quote());
        });
        var pending = designs.pending(project, chapter, 1);
        assertThat(pending).extracting(AssetDesignInput::stateName).containsExactly(BASE, "鉴子");
        var result = new AssetDesignResult("常态白衣", List.of("白衣", "长发"));
        designs.publish(project, chapter, 1, version, pending.getFirst(), result);
        var special = designs.pending(project, chapter, 1).getFirst();
        assertThat(special.baseDescription()).isEqualTo(result.description());
        assertThat(special.relation()).isEqualTo("本体");
        var edit = new AssetVariantEdit(special.revision(), "灰青铜镜", List.of("裂纹"), "本体", "沉于水底");
        var saved = designs.edit(project, asset.id(), special.variantId(), 1, edit);
        assertThat(saved.edited()).isTrue();
        assertThatThrownBy(() -> designs.edit(project, asset.id(), special.variantId(), 1, edit))
                .isInstanceOf(BusinessException.class);
        designs.publish(project, chapter, 1, version, special, result);
        assertThat(designs.pending(project, chapter, 1)).isEmpty();
        long second = add(2);
        var next = new DetectedAsset(CHARACTER, null, "镜中人", List.of(), null, "SECONDARY",
                "另一个名字", List.of(), List.of(new DetectedVariant("神魂", "脱离", null, null)),
                List.of(new DetectedOccurrence("神魂", null, null, "陆江仙")));
        designs.identify(project, second, 1, workspace.require(second).getVersion(), new AssetRecognition(List.of(next)));
        assertThat(designs.catalog(project, 1)).hasSize(1);
        assertThat(designs.pending(project, second, 1)).extracting(AssetDesignInput::stateName).containsExactly("神魂");
        assertThat(designs.pending(project, chapter, 1)).isEmpty();
        var prior = assets.chapter(project, chapter, 1).getFirst();
        assertThat(prior.fields().overview()).isEqualTo("意识寄身古镜");
        assertThat(prior.roleImportance()).isEqualTo("PRIMARY");
        assertThat(prior.variants().get(1)).isEqualTo(saved);
        assertThat(prior.occurrences()).isEqualTo(asset.occurrences());
    }

    @Test
    void retakeReplacesAutomaticLinksAndPreservesManualLinksDetailsAndImages() {
        var physical = item(SCENE, "湖", "PHYSICAL", "湖上");
        var dream = item(SCENE, "湖", "DREAM", "白雾");
        var manual = new Fields("鉴子", "亲自维护", null, null, null, null, null, null, null, null, "青铜");
        long id = assets.create(project, 1, new CreateAsset(PROP, chapter, manual));
        assertThat(identify(physical, dream, item(PROP, "鉴子", null, "鉴子"))).isEqualTo(3);
        var list = assets.chapter(project, chapter, 1);
        assertThat(list.getFirst().fields().overview()).isEqualTo("亲自维护");
        assertThat(list.getFirst().variants()).hasSize(1);
        var scene = list.stream().filter(it -> "DREAM".equals(it.sceneRealityType())).findFirst().orElseThrow();
        assets.setChapterLink(project, chapter, scene.id(), 1, true);
        db.update("""
                INSERT INTO manga_asset_visual(project_asset_id,visual_kind,display_name,prompt,created_by,updated_by)
                VALUES (?, 'PROP_DESIGN', '旧图', '手动提示词', 'test', 'test')
                """, id);
        assertThat(identify()).isZero();
        var kept = assets.chapter(project, chapter, 1);
        assertThat(kept).extracting(ProjectAssetContracts.Asset::id).containsExactly(id, scene.id());
        assertThat(kept).allSatisfy(asset -> assertThat(asset.occurrences()).isEmpty());
        assertThat(kept.getFirst().visuals().getFirst().prompt()).isEqualTo("手动提示词");
        assertThat(designs.pending(project, chapter, 1)).isEmpty();
        assertThat(identify(physical)).isOne();
        assertThat(designs.catalog(project, 1)).hasSize(3);
    }

    @Test
    void manualRenameKeepsOriginalNameForMatchingAndNewlyIdentifiedClues() {
        long id = assets.create(project, 1, new CreateAsset(CHARACTER, null,
                new Fields("陆江仙", "原有", null, null, null, null, null, null, null, null, null)));
        assets.edit(project, id, 1, new Fields("陆先生", "本次修改", null, null, null, null, null, null, null, null, null));
        var character = new DetectedAsset(CHARACTER, null, "陆江仙", List.of(), null, "PRIMARY", "自动识别", List.of(),
                List.of(new DetectedVariant(BASE, "寄身", "主体", "不能拿起自己")),
                List.of(new DetectedOccurrence(BASE, null, null, "陆江仙")));
        identify(character);
        var asset = assets.chapter(project, chapter, 1).getFirst();
        assertThat(asset.id()).isEqualTo(id);
        assertThat(asset.fields().displayName()).isEqualTo("陆先生");
        assertThat(asset.fields().overview()).isEqualTo("本次修改");
        assertThat(asset.aliases()).containsExactly("陆江仙");
        assertThat(asset.variants().getFirst().relation()).isEqualTo("主体");
        var wrongKind = new DetectedAsset(PROP, id, "鉴子", List.of(), null, "PRIMARY", "误认", List.of(), List.of(),
                List.of(new DetectedOccurrence(BASE, null, null, "鉴子")));
        assertThatThrownBy(() -> identify(wrongKind)).isInstanceOf(BusinessException.class);
    }

    @Test
    void derivesOptimizedSourceFromRealBlockAndRejectsUnmatchedReferencesOrStaleWrites() {
        var story = workspace.require(chapter);
        var block = new ScriptBlock("b", "ACTION", "湖上升起白雾。", null, null, "AI");
        var scene = new ScriptScene("s", "湖", null, null, "PHYSICAL", null, null, List.of(block));
        workspace.publish(story, new ProductionScript("湖", List.of(scene)), SOURCE, null);
        var lake = item(SCENE, "湖", "PHYSICAL", "升起白雾");
        assertThatThrownBy(() -> identify(lake)).isInstanceOf(BusinessException.class);
        version = story.getVersion();
        identify(lake);
        var source = assets.chapter(project, chapter, 1).getFirst().occurrences().getFirst();
        assertThat(source.sceneId()).isEqualTo("s");
        assertThat(source.blockId()).isEqualTo("b");
        assertThat(source.editionId()).isEqualTo(story.getEditionId());
        assertThat(source.origin()).isEqualTo("AI");
        assertThatThrownBy(() -> identify(item(SCENE, "湖", "PHYSICAL", "不存在")))
                .isInstanceOf(BusinessException.class);
        assertThat(assets.chapter(project, chapter, 1).getFirst().occurrences()).containsExactly(source);
        var task = designs.pending(project, chapter, 1).getFirst();
        screenplays.original(project, chapter, 1, new ScreenplayEdit(version, null, null));
        assertThatThrownBy(() -> designs.publish(project, chapter, 1, version, task, new AssetDesignResult("错误设定", null)))
                .isInstanceOf(BusinessException.class);
    }
}
