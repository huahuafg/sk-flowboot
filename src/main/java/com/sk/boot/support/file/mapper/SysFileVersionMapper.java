package com.sk.boot.support.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.file.model.entity.SysFileVersion;
import org.apache.ibatis.annotations.Mapper;

/**
 * 逻辑文件与增量版本 Mapper
 *
 * @author sk
 */
@Mapper
public interface SysFileVersionMapper extends BaseMapper<SysFileVersion> {
}
