package com.sk.boot.flowengine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.flowengine.model.entity.FlowMessage;
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程站内消息 Mapper
 *
 * @author sk
 */
@Mapper
public interface FlowMessageMapper extends BaseMapper<FlowMessage> {
}