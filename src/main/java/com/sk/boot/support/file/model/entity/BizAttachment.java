package com.sk.boot.support.file.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 业务附件编排绑定表
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_attachment")
public class BizAttachment extends BaseEntity {

    /** 业务类型（如 leave / contract / purchase） */
    private String bizType;

    /** 业务单据ID */
    private Long bizId;

    /** 附件槽位标识 */
    private String slotKey;

    /** 逻辑文件组ID */
    private Long fileGroupId;

    /** 排序号 */
    private Integer sortOrder;

    /** 绑定人ID */
    private Long createBy;

    /** 逻辑删除标志 */
    @TableLogic
    private Integer isDeleted;
}
