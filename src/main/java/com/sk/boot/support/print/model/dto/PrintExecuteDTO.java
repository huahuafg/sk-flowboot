package com.sk.boot.support.print.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

/**
 * 打印预览/归档请求
 *
 * @author sk
 */
@Data
@Schema(description = "打印预览/归档请求")
public class PrintExecuteDTO {

    @NotBlank(message = "模板编码不能为空")
    private String templateCode;

    @NotNull(message = "业务单据ID不能为空")
    private Long bizId;

    /** 可选：覆盖模板关联的 bizType */
    private String bizType;

    /** 输出格式：pdf / html / excel（默认按模板引擎） */
    private String outputFormat;

    /** 可选：额外补充变量 */
    private Map<String, Object> extraParams;
}
