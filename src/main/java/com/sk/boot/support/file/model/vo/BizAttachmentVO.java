package com.sk.boot.support.file.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 业务附件展示对象
 *
 * @author sk
 */
@Data
@Builder
@Schema(description = "业务附件信息")
public class BizAttachmentVO {

    private Long attachmentId;
    private String bizType;
    private Long bizId;
    private String slotKey;
    private Long fileGroupId;
    private Integer sortOrder;
    private String originalName;
    private String ext;
    private Long fileSize;
    private String mimeType;
    private Integer versionNo;
    private String sourceType;
    private String storageType;
    private String downloadUrl;
    private String previewUrl;
    private Long createBy;
    private String uploaderName;
    private Boolean canModify;
    private LocalDateTime createTime;
}
