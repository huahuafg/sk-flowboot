package com.sk.boot.trail.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.trail.model.entity.AuditOperation;
import org.apache.ibatis.annotations.Mapper;

/**
 * 操作审计轨迹 Mapper
 *
 * @author sk
 */
@Mapper
public interface AuditOperationMapper extends BaseMapper<AuditOperation> {
}
