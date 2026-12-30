package com.sk.boot.flowengine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.flowengine.model.entity.FlowFormConfig;
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程-主表单绑定配置 Mapper
 *
 * @author sk
 */
@Mapper
public interface FlowFormConfigMapper extends BaseMapper<FlowFormConfig> {
}