package com.sk.boot.support.file.model.entity;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 逻辑文件与增量版本表
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_file_version")
public class SysFileVersion extends BaseEntity {

    /** 逻辑文件组ID */
    private Long fileGroupId;

    /** 版本号（从1递增） */
    private Integer versionNo;

    /** 父版本ID */
    private Long parentVersionId;

    /** 关联物理对象ID（sys_file_object.id） */
    private Long objectId;

    /** 原始文件名 */
    private String originalName;

    /** 文件扩展名（小写不含点） */
    private String ext;

    /** 来源：UPLOAD / DOCONLINE_EDIT / PRINT / ROLLBACK */
    private String sourceType;

    /** 版本变更说明 */
    private String changeSummary;

    /** 所属目录ID（sys_file_folder.id） */
    private Long folderId;

    /** 是否最新版本（1是 0否） */
    private Integer isLatest;

    /** 创建人ID */
    private Long createBy;

    /** 逻辑删除标志（0未删 1已删） */
    @TableLogic
    private Integer isDeleted;
}
