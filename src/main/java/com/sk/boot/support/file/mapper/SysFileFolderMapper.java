package com.sk.boot.support.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.file.model.entity.SysFileFolder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件目录 Mapper
 *
 * @author sk
 */
@Mapper
public interface SysFileFolderMapper extends BaseMapper<SysFileFolder> {
}
