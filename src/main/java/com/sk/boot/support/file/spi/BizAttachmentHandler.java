package com.sk.boot.support.file.spi;

import java.util.Collections;
import java.util.Set;

/**
 * 业务附件权限与回调 SPI（解耦文件中心与具体业务模块）
 *
 * <p>具体业务模块实现本接口并注册为 Spring Bean，文件中心在下载、预览、编辑、绑定/解绑附件时
 * 通过 {@link BizAttachmentHandlerRegistry} 校验当前用户权限，底座零反向依赖任何具体业务。
 *
 * @author sk
 */
public interface BizAttachmentHandler {

    /**
     * 业务类型标识（如 {@code leave}、{@code contract}、{@code purchase}）
     */
    String getBizType();

    /**
     * 校验用户是否可读取/下载/预览该业务单据下的附件
     */
    boolean canRead(Long bizId, Long userId);

    /**
     * 校验用户是否可上传/绑定/排序/删除该业务单据下的附件
     */
    default boolean canWrite(Long bizId, Long userId) {
        return canRead(bizId, userId);
    }

    /**
     * 校验用户是否可在线编辑该业务单据下的附件（可联动流程节点字段权限）
     */
    default boolean canEdit(Long bizId, Long userId) {
        return canWrite(bizId, userId);
    }

    /**
     * 该业务场景允许上传的扩展名白名单（空集合表示沿用全局配置，高危后缀黑名单始终生效）
     */
    default Set<String> getAllowedExtensions() {
        return Collections.emptySet();
    }
}
