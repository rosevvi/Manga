package com.manga.service;

import com.manga.common.enums.CommonResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.MediaUploadProperties;
import com.manga.dto.MediaUploadResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.manga.common.constant.MediaUploadConstants.*;
import static com.manga.common.constant.StorageConstants.DEFAULT_AUDIO_SUB_DIR;
import static com.manga.common.constant.StorageConstants.DEFAULT_IMAGE_SUB_DIR;

/** 保存用户上传图片，并生成前端可直接展示的访问地址。 */
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    /** 合法上传子目录格式。 */
    private static final Pattern SUB_DIR_PATTERN = Pattern.compile(UPLOAD_SUB_DIR_PATTERN);

    private final MediaUploadProperties uploadProperties;
    private final MediaStorageService mediaStorageService;

    /** 校验并保存图片文件，分别返回稳定存储引用和即时预览地址。 */
    public MediaUploadResponse uploadImage(long userId, MultipartFile file, String subDir, HttpServletRequest request) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR, UPLOAD_IMAGE_EMPTY, HttpStatus.BAD_REQUEST);
        }
        if (file.getSize() > uploadProperties.maxImageSize().toBytes()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    UPLOAD_IMAGE_TOO_LARGE.formatted(uploadProperties.maxImageSize()), HttpStatus.BAD_REQUEST);
        }

        String contentType = normalizeContentType(file.getContentType());
        if (!SUPPORTED_IMAGE_CONTENT_TYPES.contains(contentType)) {
            throw new BusinessException(
                    CommonResponseCode.VALIDATION_ERROR, UPLOAD_IMAGE_TYPE_UNSUPPORTED, HttpStatus.BAD_REQUEST);
        }

        String extension = IMAGE_EXTENSION_BY_CONTENT_TYPE.get(contentType);
        try {
            String path = mediaStorageService.storeUserImage(userId, file.getBytes(), normalizeSubDir(subDir, DEFAULT_IMAGE_SUB_DIR), extension);
            String url = toAbsoluteUrl(path, request);
            return new MediaUploadResponse(url, path, file.getOriginalFilename(), file.getSize(),
                    mediaStorageService.previewUserImage(path, userId));
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            throw new BusinessException(
                    CommonResponseCode.INTERNAL_ERROR, UPLOAD_IMAGE_FAILED, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /** 校验并保存参考音频文件，分别返回稳定存储引用和即时试听地址。 */
    public MediaUploadResponse uploadAudio(long userId, MultipartFile file, String subDir, HttpServletRequest request) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR, UPLOAD_AUDIO_EMPTY, HttpStatus.BAD_REQUEST);
        }
        if (file.getSize() > uploadProperties.maxAudioSize().toBytes()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    UPLOAD_AUDIO_TOO_LARGE.formatted(uploadProperties.maxAudioSize()), HttpStatus.BAD_REQUEST);
        }
        String extension = resolveAudioExtension(file.getContentType(), file.getOriginalFilename());
        if (extension == null) {
            throw new BusinessException(
                    CommonResponseCode.VALIDATION_ERROR, UPLOAD_AUDIO_TYPE_UNSUPPORTED, HttpStatus.BAD_REQUEST);
        }
        try {
            byte[] bytes = file.getBytes();
            if (!looksLikeSupportedAudio(bytes, extension)) {
                throw new BusinessException(
                        CommonResponseCode.VALIDATION_ERROR, UPLOAD_AUDIO_TYPE_UNSUPPORTED, HttpStatus.BAD_REQUEST);
            }
            String path = mediaStorageService.storeUserAudio(userId, bytes, normalizeSubDir(subDir, DEFAULT_AUDIO_SUB_DIR), extension);
            String url = toAbsoluteUrl(path, request);
            return new MediaUploadResponse(url, path, file.getOriginalFilename(), file.getSize(),
                    mediaStorageService.previewUserAudio(path, userId));
        } catch (BusinessException exception) {
            throw exception;
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            throw new BusinessException(
                    CommonResponseCode.INTERNAL_ERROR, UPLOAD_AUDIO_FAILED, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /** 根据 MIME 类型与文件名扩展名解析受支持的音频后缀。 */
    private String resolveAudioExtension(String rawContentType, String originalFilename) {
        String contentType = normalizeContentType(rawContentType);
        String byContentType = AUDIO_EXTENSION_BY_CONTENT_TYPE.get(contentType);
        if (byContentType != null) {
            return byContentType;
        }
        if ((contentType.isEmpty() || "application/octet-stream".equals(contentType)) && originalFilename != null) {
            String lower = originalFilename.trim().toLowerCase(Locale.ROOT);
            for (String candidate : SUPPORTED_AUDIO_EXTENSIONS) {
                if (lower.endsWith(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** 校验常见音频容器魔数，拦截伪装扩展名的非音频文件。 */
    private static boolean looksLikeSupportedAudio(byte[] bytes, String extension) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        return switch (extension) {
            case ".mp3" -> (bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3')
                    || ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0);
            case ".wav" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'A' && bytes[10] == 'V' && bytes[11] == 'E';
            case ".m4a" -> bytes.length >= 8
                    && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
            case ".ogg" -> bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S';
            case ".aac" -> ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xF0) == 0xF0)
                    || (bytes[0] == 'A' && bytes[1] == 'D' && bytes[2] == 'I' && bytes[3] == 'F')
                    || (bytes.length >= 8 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p');
            case ".webm" -> (bytes[0] & 0xFF) == 0x1A && (bytes[1] & 0xFF) == 0x45
                    && (bytes[2] & 0xFF) == 0xDF && (bytes[3] & 0xFF) == 0xA3;
            default -> false;
        };
    }

    /** 校验并规范上传子目录。 */
    private String normalizeSubDir(String subDir, String defaultSubDir) {
        String normalized = subDir == null || subDir.isBlank() ? defaultSubDir : subDir.trim();
        if (!SUB_DIR_PATTERN.matcher(normalized).matches() || normalized.contains("..")) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR, UPLOAD_SUB_DIR_INVALID,
                    HttpStatus.BAD_REQUEST);
        }
        return normalized;
    }

    /** 规范上传文件内容类型。 */
    private String normalizeContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        int separator = contentType.indexOf(';');
        String value = separator >= 0 ? contentType.substring(0, separator) : contentType;
        return value.trim().toLowerCase(Locale.ROOT);
    }

    /** 将站内媒体路径转换为绝对访问地址。 */
    private String toAbsoluteUrl(String path, HttpServletRequest request) {
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        return ServletUriComponentsBuilder.fromRequestUri(request)
                .replacePath(path)
                .replaceQuery(null)
                .build()
                .toUriString();
    }
}
