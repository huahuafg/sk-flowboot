package com.sk.boot.support.file.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 文件预览/编辑会话响应
 *
 * @author sk
 */
@Data
@Builder
@Schema(description = "文件预览/编辑会话响应")
public class FilePreviewVO {

    /** 预览模式：DIRECT_STREAM / PRESIGNED / DOCONLINE / UNSUPPORTED */
    private String mode;

    /** 预览或编辑器 URL */
    private String url;

    /** 文件名 */
    private String fileName;

    /** 扩展名 */
    private String ext;

    /** MIME 类型 */
    private String mimeType;

    /** DocOnline 文档ID（仅 doconline 模式） */
    private String documentId;

    /** 是否可编辑 */
    private boolean editable;

    /** 预览水印文案（姓名/工号/时间，供前端防截屏叠加展示） */
    private String watermarkText;
}
