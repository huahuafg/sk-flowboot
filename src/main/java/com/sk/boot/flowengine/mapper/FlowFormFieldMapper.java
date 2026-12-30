package com.sk.boot.flowengine.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.flowengine.model.entity.FlowFormField;
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程-字段清单 Mapper
 *
 * @author sk
 */
@Mapper
public interface FlowFormFieldMapper extends BaseMapper<FlowFormField> {
}