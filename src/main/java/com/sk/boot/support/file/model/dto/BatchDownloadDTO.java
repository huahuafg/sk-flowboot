package com.sk.boot.support.file.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/**
 * 批量打包下载请求
 *
 * @author sk
 */
@Data
@Schema(description = "批量打包下载请求")
public class BatchDownloadDTO {

    @Schema(description = "逻辑文件组ID列表")
    private List<Long> fileGroupIds;

    @Schema(description = "业务类型（与bizId配合使用）")
    private String bizType;

    @Schema(description = "业务单据ID")
    private Long bizId;

    @Schema(description = "业务槽位（可选）")
    private String slotKey;

    @Schema(description = "ZIP文件名（不含后缀）")
    private String zipName;
}
