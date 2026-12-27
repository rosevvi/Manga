package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.PromptAutoApplyOutcome;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.agent.prompt.PromptDraftStepReader;
import com.manga.agent.changeset.ChangeSetResponseCode;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectStyleAnchorRequest;
import com.manga.dto.WorldBibleDraftPayload;
import com.manga.dto.WorldBibleSceneTopologyPatch;
import com.manga.dto.WorldVisualBible;
import com.manga.dto.WorldVisualBibleResponse;
import com.manga.dto.WorldVisualBibleUpdateRequest;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ProjectMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectRepository;
import jakarta.validation.Validation;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证《世界美术圣经》读写、项目画风锚点校验及 AI 自动落库场景拓扑（含环路拦截与手工母场景保护）。
 */
class WorldVisualBibleServiceTests {

    private static final long PROJECT_ID = 9L;
    private static final long USER_ID = 15L;

    @Test
    void savesReadsStyleAnchorAndAutoAppliesSceneTopologySafely() throws Exception {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:world_bible_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Connection conn = dataSource.getConnection(); Statement sql = conn.createStatement()) {
            seedSchema(sql);
        }

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(ProjectMapper.class);
        configuration.addMapper(ProjectAssetMapper.class);
        configuration.addMapper(AssetVisualMapper.class);
        configuration.addMapper(AssetVisualReferenceMapper.class);
        configuration.addMapper(ScriptChapterAssetRefMapper.class);
        configuration.addMapper(CreativeArtifactMapper.class);

        MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(configuration);
        factoryBean.setMapperLocations(
                new ClassPathResource("mapper/ProjectMapper.xml"),
                new ClassPathResource("mapper/ProjectAssetMapper.xml"),
                new ClassPathResource("mapper/AssetVisualMapper.xml"),
                new ClassPathResource("mapper/AssetVisualReferenceMapper.xml"));
        SqlSessionFactory sqlSessionFactory = factoryBean.getObject();
        SqlSessionTemplate sqlSessionTemplate = new SqlSessionTemplate(sqlSessionFactory);

        ProjectRepository projectRepository = new ProjectRepository(sqlSessionTemplate.getMapper(ProjectMapper.class));
        ProjectAssetRepository assetRepository = new ProjectAssetRepository(
                sqlSessionTemplate.getMapper(ProjectAssetMapper.class),
                sqlSessionTemplate.getMapper(ScriptChapterAssetRefMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualReferenceMapper.class),
                sqlSessionTemplate.getMapper(CreativeArtifactMapper.class));
        ChangeSetCodec codec = new ChangeSetCodec(new ObjectMapper(), Validation.buildDefaultValidatorFactory().getValidator());
        WorldVisualBibleCodec bibleCodec = new WorldVisualBibleCodec(codec);
        ProjectService projectService = mock(ProjectService.class);
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        when(mediaStorage.previewGeneratedMedia(anyString())).thenAnswer(inv -> "signed://" + inv.getArgument(0));

        WorldVisualBibleService service = new WorldVisualBibleService(
                projectService, revisions, projectRepository, assetRepository,
                new PromptDraftStepReader(stepRepository, codec), mediaStorage, bibleCodec, codec);

        when(revisions.lock(PROJECT_ID, USER_ID)).thenAnswer(inv -> projectRepository.findWorldVisualConfigById(PROJECT_ID).orElseThrow());
        // 1. 手动保存圣经并读取
        WorldVisualBible manual = new WorldVisualBible(
                "统一 2D 墨线与赛璐璐块面，人物与场景同介质",
                "低饱和灰黄土色与青灰冷影 60/30/10",
                "灰黄夯土墙 + 旧枯稻草硬山顶 + 河卵石基座 + 旧竹篱",
                "低矮青灰远山与清浅鹅卵石溪流",
                "严禁写实照片与3D建模渲染", java.util.Map.of(com.manga.common.enums.ProjectAssetKind.SCENE,
                        new com.manga.dto.AssetArtGuide("重彩泼墨", 201L)));
        WorldVisualBibleResponse saved = service.saveWorldVisualBible(PROJECT_ID, USER_ID, new WorldVisualBibleUpdateRequest(manual));
        assertThat(saved.bible().renderingMedium()).contains("统一 2D 墨线");
        assertThat(saved.sceneTopology()).hasSize(3);

        // 2. 设置项目画风锚点（未生图的 202 必须拒绝，已生图的 201 成功）
        assertThatThrownBy(() -> service.setStyleAnchorVisual(PROJECT_ID, USER_ID, new ProjectStyleAnchorRequest(202L)))
                .isInstanceOf(BusinessException.class);
        WorldVisualBibleResponse anchored = service.setStyleAnchorVisual(PROJECT_ID, USER_ID, new ProjectStyleAnchorRequest(201L));
        assertThat(anchored.styleAnchorVisualId()).isEqualTo(201L);
        assertThat(anchored.styleAnchorAssetName()).isEqualTo("村落与稻田");
        assertThat(anchored.styleAnchorPreviewUrl()).isEqualTo("signed:///uploads/generated/village.png");

        // 3. AI 自动落库圣经与场景拓扑：自动补全未设母场景的子场景，且拦截环路、保留既有手工设定
        PromptDraftContext context = PromptDraftContext.builder()
                .field(PromptDraftRequest.Field.WORLD_VISUAL_BIBLE)
                .autoApply(Boolean.TRUE)
                .references(List.of())
                .anchorVisuals(List.of())
                .build();
        String snapshotJson = codec.write(new PromptDraftSnapshot("fp-wb", context));
        WorldBibleDraftPayload aiPayload = new WorldBibleDraftPayload(
                "AI 增量更新后的渲染介质铁律",
                "AI 更新后的主色盘",
                "AI 更新后的统一村落建筑辞典",
                "AI 更新后的山河植被规范",
                "禁止风格混搭",
                List.of(
                        new WorldBibleSceneTopologyPatch("村口大槐树", "村落与稻田", "位于村南入口土路旁，向北可见稻田与村舍"),
                        new WorldBibleSceneTopologyPatch("李木田家", "村落与稻田", "位于村内西侧，门前有小塘"),
                        // 尝试让母场景反向归属子场景形成环路，必须被拦截
                        new WorldBibleSceneTopologyPatch("村落与稻田", "村口大槐树", "非法环路")));

        boolean applied = service.applyDraftIfApplicable(PROJECT_ID, USER_ID, snapshotJson, codec.write(aiPayload));
        assertThat(applied).isTrue();

        WorldVisualBibleResponse afterAi = service.getWorldVisualBible(PROJECT_ID, USER_ID);
        assertThat(afterAi.bible().guides()).isEqualTo(manual.guides());
        assertThat(afterAi.bible().renderingMedium()).isEqualTo("AI 增量更新后的渲染介质铁律");
        assertThat(afterAi.sceneTopology())
                .filteredOn(item -> item.displayName().equals("村口大槐树"))
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.parentAssetId()).isEqualTo(101L);
                    assertThat(item.parentAssetName()).isEqualTo("村落与稻田");
                    assertThat(item.spatialRelation()).contains("村南入口");
                });
        assertThat(afterAi.sceneTopology())
                .filteredOn(item -> item.displayName().equals("村落与稻田"))
                .singleElement()
                .satisfies(item -> assertThat(item.parentAssetId()).isNull());
    }

    @Test
    void separatesDataParseErrorsFromDatabaseAndBusinessExceptions() {
        ChangeSetCodec codec = new ChangeSetCodec(new ObjectMapper(), Validation.buildDefaultValidatorFactory().getValidator());
        WorldVisualBibleCodec bibleCodec = new WorldVisualBibleCodec(codec);
        ProjectService projectService = mock(ProjectService.class);
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);
        ProjectRepository projectRepository = mock(ProjectRepository.class);
        ProjectAssetRepository assetRepository = mock(ProjectAssetRepository.class);
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        WorldVisualBibleService service = new WorldVisualBibleService(
                projectService, revisions, projectRepository, assetRepository,
                new PromptDraftStepReader(stepRepository, codec), mediaStorage, bibleCodec, codec);

        PromptDraftContext context = PromptDraftContext.builder()
                .field(PromptDraftRequest.Field.WORLD_VISUAL_BIBLE)
                .autoApply(Boolean.TRUE)
                .references(List.of())
                .anchorVisuals(List.of())
                .build();
        String snapshotJson = codec.write(new PromptDraftSnapshot("fp-wb-err", context));
        String validPayloadJson = codec.write(new WorldBibleDraftPayload(
                "统一 2D 墨线渲染", "主色盘", "村落建筑", "山河植被", "禁止风格混搭", List.of()));

        // 1. 数据解析异常：在加锁写库之前拦截并返回明确未落库结果，不触发任何 DB 操作
        PromptAutoApplyOutcome corruptedOutcome = service.applyDraftWithOutcome(PROJECT_ID, USER_ID, snapshotJson, "{corrupted-json");
        assertThat(corruptedOutcome.persisted()).isFalse();
        assertThat(corruptedOutcome.message()).contains("格式无效");
        assertThat(service.applyDraftIfApplicable(PROJECT_ID, USER_ID, snapshotJson, "{corrupted-json")).isFalse();
        verify(revisions, never()).lock(anyLong(), anyLong());

        // 2. 数据库异常：必须原样上抛以触发事务完整回滚，绝不可吞掉返回 false
        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(new com.manga.entity.MangaProject());
        doThrow(new DataAccessResourceFailureException("db write timeout"))
                .when(projectRepository).updateWorldVisualBible(anyLong(), anyLong(), any(), anyString());
        assertThatThrownBy(() -> service.applyDraftIfApplicable(PROJECT_ID, USER_ID, snapshotJson, validPayloadJson))
                .isInstanceOf(DataAccessResourceFailureException.class);

        // 3. 写库前业务异常（如项目已删除无法加锁）：必须上抛，不静默掩盖
        doThrow(new BusinessException(ChangeSetResponseCode.NOT_FOUND, HttpStatus.NOT_FOUND))
                .when(revisions).lock(PROJECT_ID, USER_ID);
        assertThatThrownBy(() -> service.applyDraftIfApplicable(PROJECT_ID, USER_ID, snapshotJson, validPayloadJson))
                .isInstanceOf(BusinessException.class);
    }

    /** 初始化项目、资产、图片项和产物测试表及场景夹具。 */
    private void seedSchema(Statement sql) throws Exception {
        sql.execute("""
                CREATE TABLE manga_project (
                    id BIGINT PRIMARY KEY,
                    owner_user_id BIGINT NOT NULL,
                    revision BIGINT NOT NULL DEFAULT 1,
                    name VARCHAR(120) NOT NULL,
                    description VARCHAR(1000) NULL,
                    genre VARCHAR(64) NULL,
                    aspect_ratio VARCHAR(20) NULL,
                    visual_theme VARCHAR(64) NULL,
                    art_style VARCHAR(64) NULL,
                    art_style_description VARCHAR(2000) NULL,
                    art_style_image_prompt VARCHAR(2000) NULL,
                    world_visual_bible_json TEXT NULL,
                    style_anchor_visual_id BIGINT NULL,
                    updated_by VARCHAR(128) NULL,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )""");
        sql.execute("""
                CREATE TABLE manga_project_asset (
                    id BIGINT PRIMARY KEY AUTO_INCREMENT,
                    project_id BIGINT NOT NULL,
                    asset_kind VARCHAR(16) NOT NULL,
                    display_name VARCHAR(120) NOT NULL,
                    overview VARCHAR(2000) NULL,
                    role_label VARCHAR(40) NULL,
                    identity_description VARCHAR(300) NULL,
                    age_group VARCHAR(40) NULL,
                    appearance_description VARCHAR(800) NULL,
                    costume_description VARCHAR(800) NULL,
                    location_description VARCHAR(300) NULL,
                    environment_description VARCHAR(800) NULL,
                    lighting_description VARCHAR(300) NULL,
                    material_description VARCHAR(300) NULL,
                    primary_visual_id BIGINT NULL,
                    parent_asset_id BIGINT NULL,
                    spatial_relation VARCHAR(300) NULL,
                    spatial_slots_json TEXT NULL,
                    voice_profile_json TEXT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL DEFAULT 'user:15',
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_asset_visual (
                    id BIGINT PRIMARY KEY,
                    project_asset_id BIGINT NOT NULL,
                    visual_kind VARCHAR(24) NOT NULL,
                    display_name VARCHAR(120) NOT NULL,
                    variant_tag VARCHAR(64) NULL,
                    current_artifact_id BIGINT NULL,
                    prompt TEXT NULL,
                    negative_prompt VARCHAR(1000) NULL,
                    image_width INT NULL,
                    image_height INT NULL,
                    provider VARCHAR(24) NULL,
                    model_config_id BIGINT NULL,
                    model_name VARCHAR(100) NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL,
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_creative_artifact (
                    id BIGINT PRIMARY KEY,
                    job_id VARCHAR(64) NULL,
                    run_id VARCHAR(64) NULL,
                    step_id VARCHAR(64) NULL,
                    change_set_id VARCHAR(64) NULL,
                    user_id BIGINT NULL,
                    project_id BIGINT NOT NULL,
                    url VARCHAR(1024) NOT NULL,
                    media_type VARCHAR(64) NOT NULL,
                    byte_size BIGINT NULL,
                    sha256 VARCHAR(128) NULL,
                    media_object_id BIGINT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NULL,
                    updated_by VARCHAR(128) NULL
                )""");
        sql.execute("""
                INSERT INTO manga_project (id, owner_user_id, name, aspect_ratio, art_style)
                VALUES (9, 15, '玄鉴仙族', '16:9', 'anime_cn')""");
        sql.execute("""
                INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, primary_visual_id, updated_by) VALUES
                (101, 9, 'SCENE', '村落与稻田', 201, 'user:15'),
                (102, 9, 'SCENE', '村口大槐树', NULL, 'user:15'),
                (103, 9, 'SCENE', '李木田家', NULL, 'user:15')""");
        sql.execute("""
                INSERT INTO manga_creative_artifact (id, project_id, url, media_type) VALUES
                (301, 9, '/uploads/generated/village.png', 'image/png')""");
        sql.execute("""
                INSERT INTO manga_asset_visual (id, project_asset_id, visual_kind, display_name, current_artifact_id, created_by, updated_by) VALUES
                (201, 101, 'SCENE_DESIGN', '黎泾村全景', 301, 'user:15', 'user:15'),
                (202, 102, 'SCENE_DESIGN', '村口未生图', NULL, 'user:15', 'user:15')""");
    }
}
