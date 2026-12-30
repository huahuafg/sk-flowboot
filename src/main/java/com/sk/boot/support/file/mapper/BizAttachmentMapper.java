package com.sk.boot.support.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sk.boot.support.file.model.entity.BizAttachment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 业务附件编排 Mapper
 *
 * @author sk
 */
@Mapper
public interface BizAttachmentMapper extends BaseMapper<BizAttachment> {
}
