package com.sk.boot.flowengine.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.flowengine.mapper.FlowCarbonCopyMapper;
import com.sk.boot.flowengine.model.entity.FlowCarbonCopy;
import com.sk.boot.flowengine.service.CarbonCopyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 流程抄送服务实现
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CarbonCopyServiceImpl implements CarbonCopyService {

    private final FlowCarbonCopyMapper carbonCopyMapper;

    @Override
    public void save(Long instanceId, Long taskId, String nodeCode, String nodeName,
                     String flowCode, String businessId, String ccUsers) {
        if (!StringUtils.hasText(ccUsers)) {
            return;
        }
        FlowCarbonCopy record = new FlowCarbonCopy();
        record.setInstanceId(instanceId);
        record.setTaskId(taskId);
        record.setNodeCode(nodeCode);
        record.setNodeName(nodeName);
        record.setFlowCode(flowCode);
        record.setBusinessId(businessId);
        record.setCcUsers(ccUsers);
        record.setReadFlag(0);
        record.setCreateTime(new Date());
        carbonCopyMapper.insert(record);
        log.info("[抄送] 实例={} 任务={} 节点={} 抄送人={}", instanceId, taskId, nodeCode, ccUsers);
    }

    @Override
    public List<FlowCarbonCopy> listByUser(String user) {
        if (!StringUtils.hasText(user)) {
            return new ArrayList<>();
        }
        LambdaQueryWrapper<FlowCarbonCopy> wrapper = new LambdaQueryWrapper<FlowCarbonCopy>()
                // FIND_IN_SET 精确匹配逗号分隔列表，避免 user:1 误命中 user:10
                .apply("FIND_IN_SET({0}, cc_users) > 0", user)
                .orderByDesc(FlowCarbonCopy::getReadFlag)
                .orderByDesc(FlowCarbonCopy::getCreateTime);
        return carbonCopyMapper.selectList(wrapper);
    }

    @Override
    public void deleteByInstanceId(Long instanceId) {
        if (instanceId == null) {
            return;
        }
        carbonCopyMapper.delete(new LambdaQueryWrapper<FlowCarbonCopy>()
                .eq(FlowCarbonCopy::getInstanceId, instanceId));
    }
}
