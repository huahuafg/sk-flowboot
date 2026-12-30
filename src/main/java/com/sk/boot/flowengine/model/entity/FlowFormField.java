package com.sk.boot.flowengine.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 流程-字段清单（表驱动，多表）
 *
 * <p>每条记录代表表单中的一个字段，field_key 用「表.列」唯一标识（如 biz_apply.amount、biz_detail.item_no），
 * 支持多表：table_name 就是来源表，关联表字段同样以「表.列」编入清单。
 *
 * <p>来源：绑定主表后从 information_schema / JDBC 元数据自动带出，自动过滤主键(is_pri)与审计列(is_audit)，
 * 人工可增删/加表/改标签。字段权限在流程设计器按该清单配置。
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("workflow_form_field")
public class FlowFormField extends BaseEntity {

    /** 流程编码 */
    private String flowCode;

    /** 字段唯一标识（表.列） */
    private String fieldKey;

    /** 来源表 */
    private String tableName;

    /** 列名 */
    private String columnName;

    /** 中文标签（默认取列注释，可改） */
    private String label;

    /** MySQL 类型（varchar/int/decimal/date/datetime/text 等） */
    private String columnType;

    /** 列注释 / 备注 */
    private String columnComment;

    /** 是否主键(1是 0否，自动过滤不入配置) */
    private Integer isPri;

    /** 是否审计列(1是 0否，自动过滤) */
    private Integer isAudit;

    /** 是否可配置权限(1可 0不可，主键/审计=0) */
    private Integer configurable;

    /** 排序 */
    private Integer fieldOrder;

    /** 删除标志(0未删 1删) */
    private Integer deleted;
}