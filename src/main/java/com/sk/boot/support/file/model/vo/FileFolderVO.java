package com.sk.boot.support.file.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 文件目录树节点 VO
 *
 * @author sk
 */
@Data
@Schema(description = "文件目录树节点")
public class FileFolderVO {

    private Long id;
    private Long parentId;
    private String treePath;
    private String folderName;
    private String ownerType;
    private Long ownerId;
    private Integer sortOrder;
    private List<FileFolderVO> children = new ArrayList<>();
}
