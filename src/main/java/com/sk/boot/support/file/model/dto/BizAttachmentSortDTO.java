package com.sk.boot.support.file.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 业务附件排序请求
 *
 * @author sk
 */
@Data
@Schema(description = "业务附件排序请求")
public class BizAttachmentSortDTO {

    @NotBlank(message = "业务类型不能为空")
    private String bizType;

    @NotNull(message = "业务ID不能为空")
    private Long bizId;

    private String slotKey = "default";

    /** 按新顺序排列的 biz_attachment.id 列表 */
    @NotEmpty(message = "attachmentIds不能为空")
    private List<Long> attachmentIds;
}
