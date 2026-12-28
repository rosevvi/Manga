package com.manga.service;

import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ImageViewTemplateRequest;
import com.manga.entity.ImageViewTemplate;
import com.manga.mapper.ImageViewTemplateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ImageViewTemplateService {
    private final ImageViewTemplateMapper templates;

    public List<ImageViewTemplate> list(boolean enabledOnly) {
        return templates.listOrdered(enabledOnly);
    }

    @Transactional
    public ImageViewTemplate save(Long id, ImageViewTemplateRequest input) {
        var view = new ImageViewTemplate();
        view.setId(id);
        view.setVisualKind(input.visualKind());
        view.setName(input.name().strip());
        view.setPrompt(input.prompt().strip());
        view.setSortOrder(input.sortOrder());
        view.setEnabled(input.enabled());
        try {
            if (id == null) templates.insert(view);
            else if (templates.updateById(view) == 0) throw missing();
        } catch (DuplicateKeyException conflict) {
            throw new BusinessException(ProjectResponseCode.IMAGE_VIEW_DUPLICATE, HttpStatus.CONFLICT);
        }
        return view;
    }

    /** 外键仅清空图片上的模板指针，已保存的提示词不依赖模板是否存在。 */
    @Transactional
    public void delete(long id) {
        if (templates.deleteById(id) == 0) throw missing();
    }

    private BusinessException missing() {
        return new BusinessException(ProjectResponseCode.IMAGE_VIEW_NOT_FOUND, HttpStatus.NOT_FOUND);
    }
}
