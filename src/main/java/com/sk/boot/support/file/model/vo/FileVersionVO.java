package com.sk.boot.support.file.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 逻辑文件/版本展示对象
 *
 * @author sk
 */
@Data
@Builder
@Schema(description = "文件版本信息")
public class FileVersionVO {

    private Long versionId;
    private Long fileGroupId;
    private Integer versionNo;
    private Long parentVersionId;
    private Long objectId;
    private String originalName;
    private String ext;
    private Long fileSize;
    private String mimeType;
    private String sha256;
    private String storageType;
    private String sourceType;
    private String changeSummary;
    private Long folderId;
    private String folderName;
    private Integer isLatest;
    private Long createBy;
    private String uploaderName;
    private String bizType;
    private Long bizId;
    private String bizLabel;
    private Boolean canModify;
    private LocalDateTime createTime;
    private String downloadUrl;
    private String previewUrl;
}
