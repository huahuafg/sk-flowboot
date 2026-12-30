package com.sk.boot.support.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.file.model.entity.SysFileObject;
import org.apache.ibatis.annotations.Mapper;

/**
 * 物理文件对象 Mapper
 *
 * @author sk
 */
@Mapper
public interface SysFileObjectMapper extends BaseMapper<SysFileObject> {
}
