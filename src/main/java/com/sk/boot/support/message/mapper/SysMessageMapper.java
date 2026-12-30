package com.sk.boot.support.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.message.model.entity.SysMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysMessageMapper extends BaseMapper<SysMessage> {
}
