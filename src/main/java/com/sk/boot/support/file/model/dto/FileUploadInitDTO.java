package com.sk.boot.support.file.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 分片上传预检/初始化请求
 *
 * @author sk
 */
@Data
@Schema(description = "分片上传预检请求")
public class FileUploadInitDTO {

    @NotBlank(message = "文件SHA-256不能为空")
    @Schema(description = "文件SHA-256（小写十六进制）", requiredMode = Schema.RequiredMode.REQUIRED)
    private String sha256;

    @NotNull(message = "文件大小不能为空")
    @Min(value = 1, message = "文件大小必须大于0")
    @Schema(description = "文件字节数", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long fileSize;

    @NotBlank(message = "文件名不能为空")
    @Schema(description = "原始文件名", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileName;

    @Schema(description = "MIME类型")
    private String mimeType;

    @Schema(description = "期望分片大小（字节）")
    private Long chunkSize;

    @Schema(description = "目标目录ID（可选）")
    private Long folderId;

    @Schema(description = "业务类型（可选，传则秒传后自动绑定）")
    private String bizType;

    @Schema(description = "业务单据ID（可选）")
    private Long bizId;

    @Schema(description = "业务附件槽位（可选，默认 default）")
    private String slotKey;
}
