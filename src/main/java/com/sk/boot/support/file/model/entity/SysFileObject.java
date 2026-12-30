package com.sk.boot.support.file.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 物理文件对象去重表（内容寻址 CAS + 引用计数）
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_file_object")
public class SysFileObject extends BaseEntity {

    /** 文件 SHA-256 摘要（小写十六进制） */
    private String sha256;

    /** 文件字节大小 */
    private Long fileSize;

    /** 存储驱动标识：local / minio / aliyun / s3 */
    private String storageType;

    /** 存储桶或本地根标识 */
    private String bucket;

    /** 对象存储键或相对路径 */
    private String objectKey;

    /** MIME 类型 */
    private String mimeType;

    /** 引用计数 */
    private Integer refCount;
}
