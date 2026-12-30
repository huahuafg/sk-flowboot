package com.sk.boot.support.file.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 分片上传预检响应
 *
 * @author sk
 */
@Data
@Builder
@Schema(description = "分片上传预检响应")
public class FileUploadInitVO {

    @Schema(description = "是否秒传命中")
    private boolean instant;

    @Schema(description = "上传会话ID（非秒传时返回）")
    private String uploadId;

    @Schema(description = "分片大小（字节）")
    private Long chunkSize;

    @Schema(description = "总分片数")
    private Integer totalChunks;

    @Schema(description = "已上传分片索引列表（断点续传）")
    private List<Integer> uploadedChunks;

    @Schema(description = "存储驱动类型")
    private String storageType;

    @Schema(description = "上传模式：SERVER（经应用网关） / PRESIGNED（客户端预签名直传对象存储）")
    private String uploadMode;

    @Schema(description = "分片预签名 PUT URL（仅 PRESIGNED 模式返回，key=chunkIndex）")
    private Map<Integer, String> presignedChunkUrls;

    @Schema(description = "秒传命中后生成的文件版本信息")
    private FileVersionVO file;
}
