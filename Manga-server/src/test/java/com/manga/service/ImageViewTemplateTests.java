package com.manga.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.generation.GenerationConstants;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.enums.UserRole;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ImageViewTemplateRequest;
import com.manga.dto.ProjectAssetContracts.CreateAsset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.entity.ImageViewTemplate;
import com.manga.mapper.AssetVisualMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:image_views;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@Transactional
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class ImageViewTemplateTests {
    private static final String ADMIN_PATH = "/api/v1/admin/system-config/image-views";
    private static final String PRESETS_PATH = "/api/v1/projects/presets/image-views";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TokenService tokens;
    @Autowired ImageViewTemplateService views;
    @Autowired ProjectAssetService assets;
    @Autowired AssetVisualMapper visuals;
    @Autowired JdbcTemplate db;

    @Test
    void adminsManageTemplatesAndProjectsOnlySeeEnabledViews() throws Exception {
        var admin = "Bearer " + tokens.issue(1L, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        var user = "Bearer " + tokens.issue(2L, "user", "User", Set.of(UserRole.USER), null, false).accessToken();
        mvc.perform(get(ADMIN_PATH).header("Authorization", user)).andExpect(status().isForbidden());
        assertThat(views.list(true)).extracting(ImageViewTemplate::getVisualKind).contains(AssetVisualKind.values());
        var body = json.writeValueAsBytes(new ImageViewTemplateRequest(AssetVisualKind.FRONT, "肩部近景", "平视近景", 0, true));
        var response = mvc.perform(post(ADMIN_PATH).header("Authorization", admin).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse();
        long id = json.readTree(response.getContentAsByteArray()).at("/data/id").asLong();
        mvc.perform(get(PRESETS_PATH).header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].name").value("肩部近景"));
        var disabled = json.writeValueAsBytes(new ImageViewTemplateRequest(AssetVisualKind.FRONT, "肩部近景", "平视近景", 0, false));
        mvc.perform(put(ADMIN_PATH + "/" + id).header("Authorization", admin).contentType(APPLICATION_JSON).content(disabled))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.enabled").value(false));
        mvc.perform(get(PRESETS_PATH).header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[?(@.name=='肩部近景')]").isEmpty());
        mvc.perform(delete(ADMIN_PATH + "/" + id).header("Authorization", admin)).andExpect(status().isOk());
        assertThat(views.list(false)).extracting(ImageViewTemplate::getId).doesNotContain(id);
    }

    @Test
    void defaultCharacterViewsAlsoFitNonHumanForms() {
        var viewsByName = views.list(true).stream()
                .filter(view -> Set.of("正面全身", "侧面全身", "背面全身").contains(view.getName())).toList();
        assertThat(viewsByName).hasSize(3).allSatisfy(view ->
                assertThat(view.getPrompt()).contains("轮廓").doesNotContain("衣物", "发型", "站立", "配饰"));
    }

    @Test
    void templateAndVariantAreOptionalSourcesAndNeverRewriteEditedPrompt() {
        db.update("INSERT INTO manga_project(owner_user_id,name,visual_theme,created_by,updated_by) VALUES (1,'湖畔','仙侠','test','test')");
        long project = db.queryForObject("SELECT id FROM manga_project WHERE name='湖畔'", Long.class);
        long first = character(project, "阿宁");
        long second = character(project, "阿兰");
        db.update("INSERT INTO manga_asset_variant(asset_id, state_name) VALUES (?, '少年')", first);
        long variant = db.queryForObject("SELECT id FROM manga_asset_variant WHERE asset_id=? AND state_name='少年'", Long.class, first);
        var template = views.save(null, new ImageViewTemplateRequest(AssetVisualKind.FRONT, "近景", "平视近景", 0, true));
        String prompt = "  月光下的少年，面向镜头。\n  旧衣袖口沾着泥点。\n";
        var request = new SaveVisual(AssetVisualKind.FRONT, "近景", prompt, "其他约束", 1024, 1024,
                GenerationProviderKey.FAKE, null, GenerationConstants.FAKE_MODEL, List.of(), List.of(), template.getId(), variant, null);
        long image = assets.saveVisual(project, first, null, 1, request);
        assertThat(visuals.selectById(image).getVariantId()).isEqualTo(variant);
        assertThat(visuals.selectById(image).getViewTemplateId()).isEqualTo(template.getId());
        assertThatThrownBy(() -> assets.saveVisual(project, second, null, 1, request)).isInstanceOf(BusinessException.class);
        views.save(template.getId(), new ImageViewTemplateRequest(AssetVisualKind.FRONT, "近景", "微俯拍", 0, false));
        assertThatThrownBy(() -> assets.saveVisual(project, first, null, 1, request)).isInstanceOf(BusinessException.class);
        assets.saveVisual(project, first, image, 1, request);
        views.delete(template.getId());
        assertThat(visuals.selectById(image).getViewTemplateId()).isNull();
        assertThat(assets.generationSettings(project, image, 1).prompt()).isEqualTo(prompt);
    }

    private long character(long project, String name) {
        return assets.create(project, 1, new CreateAsset(ProjectAssetKind.CHARACTER, null,
                new Fields(name, null, null, null, null, null, null, null, null, null, null)));
    }
}
