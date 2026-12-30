package com.sk.boot.trail.service;


import java.util.List;/**
 * 操作审计轨迹服务（SHA-256 哈希链存证）
 *
 * @author sk
 */
public interface AuditOperationService {

    /**
     * 记录一条操作审计，并挂入哈希链。
     *
     * @param bizType 业务类型(workflow/rbac/...)
     * @param bizId   业务ID(流程实例ID/任务ID等)
     * @param action  动作(start/approve/transfer/delegate/addSign/reject/revoke)
     * @param payload 操作明细对象(序列化为JSON)
     */
    void record(String bizType, String bizId, String action, Object payload);

    /**
     * 校验某业务审计哈希链完整性。
     *
     * @return 第一个断裂的记录索引(0-based)；无断裂返回 null
     */
    Integer verifyChain(String bizType, String bizId);

    /**
     * 查询某业务的审计轨迹（按时间升序）。
     */
    java.util.List<com.sk.boot.trail.model.entity.AuditOperation> listByBiz(String bizType, String bizId);
}
