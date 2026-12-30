package com.sk.boot.support.message.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 保存/更新消息模板入参 DTO（防 Mass Assignment）
 *
 * @author sk
 */
@Data
@Schema(description = "消息模板保存请求")
public class MessageTemplateSaveDTO {

    @Schema(description = "模板ID（编辑时传）")
    private Long id;

    @NotBlank(message = "模板编码不能为空")
    @Size(max = 64, message = "模板编码长度不能超过64字符")
    @Pattern(regexp = "^[A-Za-z0-9_\\-]+$", message = "模板编码仅允许字母、数字、下划线和中划线")
    @Schema(description = "模板编码（如 TODO_ARRIVED）")
    private String templateCode;

    @NotBlank(message = "模板名称不能为空")
    @Size(max = 128, message = "模板名称长度不能超过128字符")
    @Schema(description = "模板名称")
    private String templateName;

    @NotBlank(message = "投递渠道不能为空")
    @Size(max = 128, message = "渠道配置长度不能超过128字符")
    @Schema(description = "默认投递渠道（逗号分隔，如 IN_APP,SSE,EMAIL）")
    private String channels;

    @NotBlank(message = "标题模板不能为空")
    @Size(max = 255, message = "标题模板长度不能超过255字符")
    @Schema(description = "标题模板（支持 ${var} 占位符）")
    private String titleTemplate;

    @NotBlank(message = "内容模板不能为空")
    @Size(max = 4000, message = "内容模板长度不能超过4000字符")
    @Schema(description = "内容模板（支持 ${var} 占位符）")
    private String contentTemplate;

    @Size(max = 64, message = "SSE 主题长度不能超过64字符")
    @Schema(description = "SSE 主题（可选）")
    private String sseTopic;

    @Min(value = 0, message = "状态值只能为 0 或 1")
    @Max(value = 1, message = "状态值只能为 0 或 1")
    @Schema(description = "状态（1启用 0停用）")
    private Integer status;
}
