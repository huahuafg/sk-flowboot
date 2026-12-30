package com.sk.boot.support.message.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 消息模板实体
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_message_template")
public class SysMessageTemplate extends BaseEntity {

    /** 模板编码（如 TODO_ARRIVED / FILE_VERSION_UPDATED） */
    private String templateCode;

    /** 模板名称 */
    private String templateName;

    /** 默认投递渠道（逗号分隔，如 IN_APP,SSE,EMAIL） */
    private String channels;

    /** 标题模板 */
    private String titleTemplate;

    /** 内容模板 */
    private String contentTemplate;

    /** SSE 主题 */
    private String sseTopic;

    /** 状态（1启用 0停用） */
    private Integer status;

    /** 逻辑删除标志 */
    @TableLogic
    private Integer isDeleted;
}
