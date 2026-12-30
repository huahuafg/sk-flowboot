package com.sk.boot.support.file.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 文件目录保存请求
 *
 * @author sk
 */
@Data
@Schema(description = "文件目录保存请求")
public class FolderSaveDTO {

    private Long parentId = 0L;

    @NotBlank(message = "目录名称不能为空")
    private String folderName;

    /** SYS / DEPT / USER */
    private String ownerType = "SYS";

    private Long ownerId = 0L;

    private Integer sortOrder = 0;
}
