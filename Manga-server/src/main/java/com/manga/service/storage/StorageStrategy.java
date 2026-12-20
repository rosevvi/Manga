package com.manga.service.storage;

import com.manga.common.constant.StorageConstants;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 定义媒体文件保存到不同存储后端的统一契约。 */
public interface StorageStrategy {

    /** 返回策略类型，供存储服务选择实现。 */
    String getType();

    /** 保存二进制文件并返回站内或公网可访问地址。 */
    String storeBytes(byte[] data, String subDir, String extension);

    /** 使用服务端生成的稳定名称保存，恢复转存时覆盖同一对象而不生成重复文件。 */
    String storeNamedBytes(byte[] data, String subDir, String extension, String stableName);
    /** 在写入前获得可持久化位置，物理位置不能包含访问密钥。 */
    default GeneratedMediaReference generatedReference(String jobId, long epoch) {
        return generatedReference(jobId, epoch, GeneratedMediaFormat.PNG);
    }
    /** 解析指定格式的物理对象位置。 */
    GeneratedMediaReference generatedReference(String jobId, long epoch, GeneratedMediaFormat format);
    /** 校验引用后写入已登记位置。 */
    void writeGenerated(byte[] data, GeneratedMediaReference reference);
    /** 校验引用后将本地临时文件流式持久化到已登记位置，避免大视频整文件驻留堆内存。 */
    default void writeGenerated(Path sourceFile, long byteSize, GeneratedMediaReference reference) {
        try {
            writeGenerated(Files.readAllBytes(sourceFile), reference);
        } catch (IOException exception) {
            throw new IllegalStateException(StorageConstants.STORAGE_FILE_SAVE_FAILED, exception);
        }
    }
    /** 按服务端登记位置读取有界图片输入。 */
    byte[] readGenerated(GeneratedMediaReference reference, int byteLimit);
    /** 幂等删除受限生成对象，不能删除任意路径或 URL。 */
    void deleteGenerated(GeneratedMediaReference reference);
}
