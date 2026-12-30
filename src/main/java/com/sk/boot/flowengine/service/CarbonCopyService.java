package com.sk.boot.flowengine.service;

import com.sk.boot.flowengine.model.entity.FlowCarbonCopy;

import java.util.List;

/**
 * 流程抄送服务
 *
 * @author sk
 */
public interface CarbonCopyService {

    /**
     * 保存抄送记录（按单个任务维度，可包含多名抄送人）
     *
     * @param instanceId 流程实例id
     * @param taskId     任务id
     * @param nodeCode   节点编码
     * @param nodeName   节点名称
     * @param flowCode   流程编码
     * @param businessId 业务id
     * @param ccUsers    抄送人（多个用英文逗号隔开）
     */
    void save(Long instanceId, Long taskId, String nodeCode, String nodeName,
              String flowCode, String businessId, String ccUsers);

    /**
     * 查询指定用户收到的抄送列表（未读优先）
     *
     * @param user 用户标识
     * @return 抄送记录
     */
    List<FlowCarbonCopy> listByUser(String user);

    /**
     * 按流程实例 ID 清理关联的抄送记录（重置/删除实例时联动清理，防止出现死链）
     */
    void deleteByInstanceId(Long instanceId);
}
