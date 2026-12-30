package com.sk.boot.support.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.file.model.entity.SysFileChunkSession;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分片上传会话 Mapper
 *
 * @author sk
 */
@Mapper
public interface SysFileChunkSessionMapper extends BaseMapper<SysFileChunkSession> {
}
