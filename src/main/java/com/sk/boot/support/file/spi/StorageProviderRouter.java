package com.sk.boot.support.file.spi;

import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.FileStorageProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 多存储方式路由器
 *
 * <p>写操作按全局配置 {@code file-storage.type} 路由到当前默认驱动；
 * 读/删操作按物理元数据 {@code sys_file_object.storage_type} 精确回源，
 * 确保切换存储方式后历史存量文件 100% 正常下载与预览。
 *
 * @author sk
 */
@Component
public class StorageProviderRouter {

    private final ObjectProvider<StorageProvider> providerStream;
    private final List<StorageProvider> staticProviders;
    private final FileStorageProperties fileStorageProperties;

    @Autowired
    public StorageProviderRouter(ObjectProvider<StorageProvider> providerStream,
                                 FileStorageProperties fileStorageProperties) {
        this.providerStream = providerStream;
        this.staticProviders = null;
        this.fileStorageProperties = fileStorageProperties;
    }

    /** 供单元测试直接构造 */
    public StorageProviderRouter(List<StorageProvider> providers,
                                 FileStorageProperties fileStorageProperties) {
        this.providerStream = null;
        this.staticProviders = providers == null ? Collections.emptyList() : List.copyOf(providers);
        this.fileStorageProperties = fileStorageProperties;
    }

    private List<StorageProvider> getProviders() {
        if (staticProviders != null) {
            return staticProviders;
        }
        return providerStream == null ? Collections.emptyList() : providerStream.orderedStream().toList();
    }

    /**
     * 获取当前默认写存储驱动（由 {@code file-storage.type} 决定，未配置时回退 local）
     */
    public StorageProvider getDefaultProvider() {
        String type = fileStorageProperties != null && StringUtils.hasText(fileStorageProperties.getType())
                ? fileStorageProperties.getType().trim().toLowerCase()
                : "local";
        return getProvider(type);
    }

    /**
     * 按存储类型精确回源路由
     */
    public StorageProvider getProvider(String storageType) {
        if (!StringUtils.hasText(storageType)) {
            return getDefaultProvider();
        }
        String target = storageType.trim().toLowerCase();
        Optional<StorageProvider> found = getProviders().stream()
                .filter(p -> target.equalsIgnoreCase(p.getStorageType()) && p.isAvailable())
                .findFirst();
        if (found.isPresent()) {
            return found.get();
        }
        throw new BusinessException(ResultCode.SYSTEM_ERROR, "未找到可用的存储驱动: " + storageType);
    }
}
