package com.sk.boot.support.file.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 分片上传会话表（断点续传）
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_file_chunk_session")
public class SysFileChunkSession extends BaseEntity {

    /** 上传会话唯一标识 */
    private String uploadId;

    /** 目标文件 SHA-256 */
    private String sha256;

    /** 目标文件总字节数 */
    private Long fileSize;

    /** 原始文件名 */
    private String fileName;

    /** MIME 类型 */
    private String mimeType;

    /** 分片大小（字节） */
    private Long chunkSize;

    /** 总分片数 */
    private Integer totalChunks;

    /** 目标存储驱动 */
    private String storageType;

    /** 存储桶 */
    private String bucket;

    /** 临时分片目录或前缀 */
    private String tempKey;

    /** 状态：INIT / UPLOADING / MERGING / COMPLETED / EXPIRED */
    private String status;

    /** 会话过期时间 */
    private LocalDateTime expireTime;

    /** 发起人ID */
    private Long createBy;
}
