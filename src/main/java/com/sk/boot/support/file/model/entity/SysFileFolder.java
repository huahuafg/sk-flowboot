package com.sk.boot.support.file.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 通用文件目录编排表
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_file_folder")
public class SysFileFolder extends BaseEntity {

    /** 父目录ID（0为根） */
    private Long parentId;

    /** 祖先路径（如 0,1,3） */
    private String treePath;

    /** 目录名称 */
    private String folderName;

    /** 归属类型：SYS / DEPT / USER */
    private String ownerType;

    /** 归属主体ID */
    private Long ownerId;

    /** 排序号 */
    private Integer sortOrder;

    /** 创建人ID */
    private Long createBy;

    /** 逻辑删除标志 */
    @TableLogic
    private Integer isDeleted;
}
