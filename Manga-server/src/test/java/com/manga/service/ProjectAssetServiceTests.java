package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.agent.prompt.PromptLanguage;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.RecognizedAsset;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import com.manga.repository.GenerationMediaObjectRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * 验证资产图片项删除的自身/引用方任务拦截、基准图清空、参考关系清理、保存与删除统一项目锁及真实 Spring 事务回滚。
 */
class ProjectAssetServiceTests {

    private static final long PROJECT_ID = 7L;
    private static final long USER_ID = 11L;
    private static final long ASSET_ID = 101L;

    @Test
    void deleteVisualBlocksSelfAndReferencingBusyVisualsAndClearsPrimaryWhenIdle() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            // 202 引用了 201，且 202 当前存在排队中的生图任务；203 自身正在生成中。
            sql.execute("""
                    INSERT INTO manga_creative_run (id, project_id, target_type, target_id, operation_type, status) VALUES
                    (1, 7, 'ASSET_VISUAL', 203, 'GENERATE_ASSET_IMAGE', 'ACTIVE'),
                    (2, 7, 'ASSET_VISUAL', 202, 'GENERATE_ASSET_IMAGE', 'QUEUED')""");
        }

        // 1. 自身生成中不可删除（409 GENERATING）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 203L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.GENERATING);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });

        // 2. 自身空闲但被正在排队/待审批的 202 作为参考图引用，不可删除（409 REFERENCE_IN_USE）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.REFERENCE_IN_USE);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
        assertThat(env.repository().findVisual(201L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isEqualTo(201L);
        assertThat(env.repository().findReferencingVisualIds(201L)).containsExactly(202L);

        // 3. 跨资产图片不可越权删除（404 NOT_FOUND）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 204L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.NOT_FOUND);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });

        // 4. 等引用方 202 的任务结束后，删除基准图 201 应清空 primary_visual_id 并清理双向参考关系
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            sql.execute("UPDATE manga_creative_run SET status = 'COMPLETED' WHERE id = 2");
        }
        env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID);

        assertThat(env.repository().findVisual(201L)).isEmpty();
        assertThat(env.repository().findVisual(202L)).isPresent();
        assertThat(env.repository().findVisual(203L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isNull();
        assertThat(env.repository().findReferences(List.of(201L, 202L))).isEmpty();
    }

    @Test
    void deleteVisualRollsBackPrimaryPointerAndReferencesWhenVisualDeletionFails() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
        }

        // 在清空基准图指针和清理参考关系之后、真正删除图片记录时抛出运行期异常，验证整笔 Spring 事务完整回滚。
        doThrow(new IllegalStateException("simulated delete failure"))
                .when(env.repository()).deleteVisual(201L);

        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("simulated delete failure");

        assertThat(env.repository().findVisual(201L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isEqualTo(201L);
        assertThat(env.repository().findReferences(List.of(201L, 202L))).hasSize(2);
    }

    @Test
    void saveVisualLocksProjectBeforeReadingAndLockingVisuals() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            sql.execute("UPDATE manga_asset_visual SET current_artifact_id = 900 WHERE id = 201");
        }

        SaveVisual request = new SaveVisual(
                AssetVisualKind.SIDE,
                "侧面精修图",
                "Side profile view of cultivator",
                null,
                1024,
                1536,
                null,
                null,
                null,
                List.of(201L));
        long savedId = env.service().saveVisual(PROJECT_ID, ASSET_ID, 202L, USER_ID, request);

        assertThat(savedId).isEqualTo(202L);
        var order = inOrder(env.revisions(), env.repository());
        order.verify(env.revisions()).lock(PROJECT_ID, USER_ID);
        order.verify(env.repository()).lockVisual(202L);
        order.verify(env.repository()).findVisualIds(List.of(201L));
    }

    @Test
    void resolveAssetPromptLanguageRecognizesChineseMarker() {
        assertThat(ProjectAssetService.resolveAssetPromptLanguage(null)).isEqualTo(PromptLanguage.EN);
        assertThat(ProjectAssetService.resolveAssetPromptLanguage("生成资产图片")).isEqualTo(PromptLanguage.EN);
        assertThat(ProjectAssetService.resolveAssetPromptLanguage("生成资产图片（中文提示词）")).isEqualTo(PromptLanguage.ZH);
        assertThat(ProjectAssetService.resolveAssetPromptLanguage("promptLanguage=ZH")).isEqualTo(PromptLanguage.ZH);
        assertThat(ProjectAssetService.resolveAssetPromptLanguage("zh")).isEqualTo(PromptLanguage.ZH);
    }

    @Test
    void saveVisualPersistsChineseOnlyPromptAndGenerationSettingsUsesRequestedLanguage() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
        }
        when(env.imageConfigs().canonicalize(any(ImageGenerationChange.class), eq(USER_ID)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(env.imageConfigs().supportsReferences(any(), any())).thenReturn(true);

        // 仅填写中文提示词（英文为空）时，应完整保存 promptZh 与 negativePromptZh，而非清空
        SaveVisual chineseOnly = new SaveVisual(
                AssetVisualKind.FRONT,
                "中文设定图",
                "",
                "",
                1024,
                1536,
                GenerationProviderKey.OPENAI,
                null,
                "gpt-image-1",
                List.of(),
                "【视图与构图】全身正面设定图。\n【服饰与配饰】青衫束发，纯白背景。",
                "文字水印");
        env.service().saveVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID, chineseOnly);

        var savedVisual = env.repository().findVisual(201L).orElseThrow();
        assertThat(savedVisual.getPrompt()).isEmpty();
        assertThat(savedVisual.getPromptZh()).isEqualTo("【视图与构图】全身正面设定图。\n【服饰与配饰】青衫束发，纯白背景。");
        assertThat(savedVisual.getNegativePromptZh()).isEqualTo("文字水印");

        // 选择 ZH 生成时直接提交剥离模块标签后的中文正/负向提示词
        ImageGenerationChange zhSettings = env.service().generationSettings(PROJECT_ID, 201L, USER_ID, PromptLanguage.ZH);
        assertThat(zhSettings.prompt())
                .doesNotContain("【视图与构图】", "【服饰与配饰】")
                .isEqualTo("全身正面设定图。 青衫束发，纯白背景。\n\n严格避免：文字水印");

        // 英文主源为空时按 EN 生成应报 INVALID_VISUAL
        assertThatThrownBy(() -> env.service().generationSettings(PROJECT_ID, 201L, USER_ID, PromptLanguage.EN))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getResponseCode())
                        .isEqualTo(ProjectAssetError.INVALID_VISUAL));
    }

    /** 构造基于真实 H2 JDBC 连接与 Spring @Transactional 代理的测试环境。 */
    private TestEnv createTransactionalEnvironment() throws Exception {
        String dbName = "asset_visual_tx_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(ProjectAssetMapper.class);
        configuration.addMapper(ScriptChapterAssetRefMapper.class);
        configuration.addMapper(AssetVisualReferenceMapper.class);

        MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(configuration);
        factoryBean.setMapperLocations(
                new ClassPathResource("mapper/AssetVisualMapper.xml"),
                new ClassPathResource("mapper/ProjectAssetMapper.xml"),
                new ClassPathResource("mapper/AssetVisualReferenceMapper.xml"));
        SqlSessionFactory sqlSessionFactory = factoryBean.getObject();
        SqlSessionTemplate sqlSessionTemplate = new SqlSessionTemplate(sqlSessionFactory);

        ProjectAssetRepository repository = spy(new ProjectAssetRepository(
                sqlSessionTemplate.getMapper(ProjectAssetMapper.class),
                sqlSessionTemplate.getMapper(ScriptChapterAssetRefMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualReferenceMapper.class),
                mock(CreativeArtifactMapper.class)));
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);
        ImageGenerationConfigService imageConfigs = mock(ImageGenerationConfigService.class);

        ProjectService projectService = mock(ProjectService.class);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        GenerationMediaObjectRepository mediaObjects = mock(GenerationMediaObjectRepository.class);
        AssetVisualReferenceResolver referenceResolver = new AssetVisualReferenceResolver(repository, mediaStorage, mediaObjects);
        AssetVisualGenerationSettingsBuilder settingsBuilder = new AssetVisualGenerationSettingsBuilder(
                repository, projectService, imageConfigs, referenceResolver);
        ProjectAssetService target = new ProjectAssetService(
                repository,
                projectService,
                revisions,
                mediaStorage,
                mock(StoryboardShotRepository.class),
                mock(StoryboardShotService.class),
                null,
                referenceResolver,
                settingsBuilder);

        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager, new AnnotationTransactionAttributeSource()));
        ProjectAssetService proxiedService = (ProjectAssetService) proxyFactory.getProxy();

        return new TestEnv(dataSource, repository, revisions, imageConfigs, proxiedService);
    }

    /** 初始化资产、图片项、双向参考关系和运行记录表及基础夹具数据。 */
    private void seedFixture(Statement sql) throws Exception {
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
                    created_by VARCHAR(128) NOT NULL DEFAULT 'user:11',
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
                    prompt VARCHAR(6000) NULL,
                    prompt_zh VARCHAR(6000) NULL,
                    negative_prompt VARCHAR(1000) NULL,
                    negative_prompt_zh VARCHAR(1000) NULL,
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
                CREATE TABLE manga_asset_visual_reference (
                    id BIGINT PRIMARY KEY AUTO_INCREMENT,
                    visual_id BIGINT NOT NULL,
                    reference_visual_id BIGINT NOT NULL,
                    reference_role VARCHAR(32) NOT NULL DEFAULT 'SUBJECT',
                    display_order INT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL,
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_creative_run (
                    id BIGINT PRIMARY KEY,
                    project_id BIGINT NOT NULL,
                    target_type VARCHAR(32) NOT NULL,
                    target_id BIGINT NOT NULL,
                    operation_type VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL
                )""");
        sql.execute("""
                INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, primary_visual_id, updated_by) VALUES
                (101, 7, 'CHARACTER', '李通崖', 201, 'user:11'),
                (102, 7, 'CHARACTER', '李渊修', NULL, 'user:11')""");
        sql.execute("""
                INSERT INTO manga_asset_visual (id, project_asset_id, visual_kind, display_name, created_by, updated_by) VALUES
                (201, 101, 'FRONT', '正面主设定图', 'user:11', 'user:11'),
                (202, 101, 'SIDE', '侧面设定图', 'user:11', 'user:11'),
                (203, 101, 'BACK', '背面生成中', 'user:11', 'user:11'),
                (204, 102, 'FRONT', '其他角色图', 'user:11', 'user:11')""");
        sql.execute("""
                INSERT INTO manga_asset_visual_reference (visual_id, reference_visual_id, display_order, created_by, updated_by) VALUES
                (202, 201, 0, 'user:11', 'user:11'),
                (201, 202, 0, 'user:11', 'user:11')""");
    }

    @Test
    void registerRecognizedDetailedReturnsOnlyNewlyInsertedAssetsAndProtectsExistingOnes() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            sql.execute("""
                    CREATE TABLE manga_script_chapter_asset_ref (
                        id BIGINT PRIMARY KEY AUTO_INCREMENT,
                        chapter_id BIGINT NOT NULL,
                        project_asset_id BIGINT NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(128) NOT NULL,
                        updated_by VARCHAR(128) NOT NULL
                    )""");
        }

        var result = env.service().registerRecognizedDetailed(PROJECT_ID, 30L, USER_ID, List.of(
                // 通过 existingAssetId 复用已有角色 101
                new RecognizedAsset(ProjectAssetKind.CHARACTER, 101L,
                        new Fields("李通崖", "新章覆盖尝试", "主角", "", "", "", "", "", "", "", "")),
                // 通过同名复用已有角色 102
                new RecognizedAsset(ProjectAssetKind.CHARACTER, null,
                        new Fields("李渊修", "同名复用", "", "", "", "", "", "", "", "", "")),
                // 首次新建的场景与道具
                new RecognizedAsset(ProjectAssetKind.SCENE, null,
                        new Fields("望月台", "山巅观月石台", "", "", "", "", "", "青崖峰顶", "荒石青苔", "冷月清辉", "")),
                new RecognizedAsset(ProjectAssetKind.PROP, null,
                        new Fields("青铜古镜", "神秘圆镜", "", "", "", "", "", "", "", "", "古铜"))
        ));

        assertThat(result.totalCount()).isEqualTo(4);
        assertThat(result.newlyCreatedAssetIds()).hasSize(2);
        assertThat(result.newlyCreatedAssetIds()).doesNotContain(101L, 102L);
        // 已有角色 101 原始字段保持未覆写
        assertThat(env.repository().findAsset(PROJECT_ID, 101L).orElseThrow().getOverview()).isNull();
    }

    @Test
    void saveVisualSupportsCrossAssetReferencesWithRolesAndPrependsRoleGuidance() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            sql.execute("""
                    INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, primary_visual_id, updated_by) VALUES
                    (103, 7, 'SCENE', '黎泾村与稻田', 205, 'user:11'),
                    (104, 7, 'SCENE', '村口大槐树', NULL, 'user:11')""");
            sql.execute("""
                    INSERT INTO manga_asset_visual (id, project_asset_id, visual_kind, display_name, current_artifact_id, created_by, updated_by) VALUES
                    (205, 103, 'SCENE_DESIGN', '村落全景', 501, 'user:11', 'user:11'),
                    (206, 104, 'SCENE_DESIGN', '村口视角', NULL, 'user:11', 'user:11')""");
            sql.execute("UPDATE manga_asset_visual SET current_artifact_id = 502 WHERE id = 201");
        }

        // 场景 104 跨资产引用母场景 103 的图 205（场景联动）与角色 101 的图 201（画风锚点）
        SaveVisual request = new SaveVisual(
                AssetVisualKind.SCENE_DESIGN,
                "村口视角",
                "Wide establishing shot at village south gate",
                "",
                1248,
                832,
                GenerationProviderKey.AGNES,
                1L,
                "agnes-image-2.5-flash",
                List.of(205L, 201L),
                List.of(
                        new AssetVisualReferenceItem(205L, AssetReferenceRole.WORLD_ENV),
                        new AssetVisualReferenceItem(201L, AssetReferenceRole.STYLE_ANCHOR)),
                "村口广角定场",
                "");

        long savedId = env.service().saveVisual(PROJECT_ID, 104L, 206L, USER_ID, request);
        assertThat(savedId).isEqualTo(206L);

        var savedRefs = env.repository().findReferences(List.of(206L));
        assertThat(savedRefs).hasSize(2);
        assertThat(savedRefs.get(0).getReferenceVisualId()).isEqualTo(205L);
        assertThat(savedRefs.get(0).getReferenceRole()).isEqualTo(AssetReferenceRole.WORLD_ENV);
        assertThat(savedRefs.get(1).getReferenceVisualId()).isEqualTo(201L);
        assertThat(savedRefs.get(1).getReferenceRole()).isEqualTo(AssetReferenceRole.STYLE_ANCHOR);

        // 验证场景母子归属正常保存并拦截环路归属
        env.service().edit(PROJECT_ID, 104L, USER_ID, new Fields(
                "村口大槐树", "村口古槐", "", "", "", "", "", "村南口", "古槐树台", "午后日光", "",
                103L, "位于黎泾村南入口土路边，向北可见村落茅草屋群"));
        assertThat(env.repository().findAsset(PROJECT_ID, 104L).orElseThrow().getParentAssetId()).isEqualTo(103L);

        assertThatThrownBy(() -> env.service().edit(PROJECT_ID, 103L, USER_ID, new Fields(
                "黎泾村与稻田", "村落全景", "", "", "", "", "", "河谷", "茅草屋群", "白昼", "",
                104L, "非法回指子场景")))
                .isInstanceOf(BusinessException.class);
    }

    private record TestEnv(
            DataSource dataSource,
            ProjectAssetRepository repository,
            ProjectRevisionService revisions,
            ImageGenerationConfigService imageConfigs,
            ProjectAssetService service) {
    }
}
