package com.sk.boot.biz.leave.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import org.apache.ibatis.annotations.Mapper;

/**
 * 请假申请 Mapper
 *
 * @author sk
 */
@Mapper
public interface LeaveRequestMapper extends BaseMapper<LeaveRequest> {
}
