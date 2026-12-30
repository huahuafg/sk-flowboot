package com.sk.boot.support.print.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 保存/更新打印模板入参 DTO（隔离实体字段，防止 Mass Assignment）
 *
 * @author sk
 */
@Data
@Schema(description = "打印模板保存请求")
public class PrintTemplateSaveDTO {

    @Schema(description = "模板ID（编辑时传）")
    private Long id;

    @NotBlank(message = "模板编码不能为空")
    @Size(max = 64, message = "模板编码长度不能超过64字符")
    @Pattern(regexp = "^[A-Za-z0-9_\\-]+$", message = "模板编码仅允许字母、数字、下划线和中划线")
    @Schema(description = "模板唯一编码")
    private String templateCode;

    @NotBlank(message = "模板名称不能为空")
    @Size(max = 128, message = "模板名称长度不能超过128字符")
    @Schema(description = "模板名称")
    private String templateName;

    @Size(max = 64, message = "业务类型长度不能超过64字符")
    @Schema(description = "关联业务类型")
    private String bizType;

    @NotBlank(message = "引擎类型不能为空")
    @Pattern(regexp = "^(HTML_PDF|EXCEL)$", message = "引擎类型仅支持 HTML_PDF 或 EXCEL")
    @Schema(description = "引擎类型：HTML_PDF / EXCEL")
    private String engineType;

    @NotBlank(message = "纸张规格不能为空")
    @Pattern(regexp = "^(A4|A5|CUSTOM)$", message = "纸张规格仅支持 A4 / A5 / CUSTOM")
    @Schema(description = "纸张规格：A4 / A5 / CUSTOM")
    private String paperSize;

    @Min(value = 20, message = "自定义宽度最小20mm")
    @Max(value = 1000, message = "自定义宽度最大1000mm")
    @Schema(description = "自定义宽度(mm)")
    private Integer paperWidthMm;

    @Min(value = 20, message = "自定义高度最小20mm")
    @Max(value = 1000, message = "自定义高度最大1000mm")
    @Schema(description = "自定义高度(mm)")
    private Integer paperHeightMm;

    @NotBlank(message = "纸张方向不能为空")
    @Pattern(regexp = "^(PORTRAIT|LANDSCAPE)$", message = "纸张方向仅支持 PORTRAIT 或 LANDSCAPE")
    @Schema(description = "方向：PORTRAIT / LANDSCAPE")
    private String orientation;

    @Schema(description = "HTML_PDF 模板内容（Velocity 语法）")
    private String templateContent;

    @Schema(description = "EXCEL 模板文件组ID")
    private Long excelFileGroupId;

    @Size(max = 255, message = "水印规则长度不能超过255字符")
    @Schema(description = "水印规则")
    private String watermarkRule;

    @Size(max = 255, message = "二维码规则长度不能超过255字符")
    @Schema(description = "防伪验真二维码内容规则")
    private String qrCodeRule;

    @Min(value = 0, message = "状态值只能为 0 或 1")
    @Max(value = 1, message = "状态值只能为 0 或 1")
    @Schema(description = "状态（1启用 0停用）")
    private Integer status;
}
