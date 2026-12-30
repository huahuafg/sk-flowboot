package com.sk.boot.support.print.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 统一打印套打模板实体
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_print_template")
public class SysPrintTemplate extends BaseEntity {

    /** 模板唯一编码 */
    private String templateCode;

    /** 模板名称 */
    private String templateName;

    /** 关联业务类型（可选） */
    private String bizType;

    /** 引擎类型：HTML_PDF / EXCEL */
    private String engineType;

    /** 纸张规格：A4 / A5 / CUSTOM */
    private String paperSize;

    /** 自定义宽度(mm) */
    private Integer paperWidthMm;

    /** 自定义高度(mm) */
    private Integer paperHeightMm;

    /** 方向：PORTRAIT / LANDSCAPE */
    private String orientation;

    /** HTML_PDF 模板内容（Velocity 语法） */
    private String templateContent;

    /** EXCEL 模板文件组ID */
    private Long excelFileGroupId;

    /** 水印规则 */
    private String watermarkRule;

    /** 防伪验真二维码内容规则 */
    private String qrCodeRule;

    /** 状态（1启用 0停用） */
    private Integer status;

    /** 创建人ID */
    private Long createBy;

    /** 逻辑删除标志 */
    @TableLogic
    private Integer isDeleted;
}
