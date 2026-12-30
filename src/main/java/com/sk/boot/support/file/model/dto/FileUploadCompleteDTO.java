package com.sk.boot.support.file.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 分片合并完成请求
 *
 * @author sk
 */
@Data
@Schema(description = "分片合并完成请求")
public class FileUploadCompleteDTO {

    @NotBlank(message = "uploadId不能为空")
    @Schema(description = "上传会话ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String uploadId;

    @Schema(description = "目标目录ID（可选）")
    private Long folderId;

    @Schema(description = "业务类型（可选）")
    private String bizType;

    @Schema(description = "业务单据ID（可选）")
    private Long bizId;

    @Schema(description = "业务附件槽位（可选）")
    private String slotKey;

    @Schema(description = "变更说明（可选）")
    private String changeSummary;
}
