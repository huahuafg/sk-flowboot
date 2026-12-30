package com.sk.boot.trail.util;

import cn.hutool.crypto.digest.DigestUtil;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计哈希链工具
 * <p>
 * 采用 SHA-256：curHash = SHA256(prevHash + bizType + bizId + action + operator + operateTime + detail)
 * 形成不可篡改的链式存证，任意一条记录被篡改都会破坏后续哈希连续性。
 * </p>
 *
 * @author sk
 */
public final class AuditHashUtil {

    private AuditHashUtil() {
    }

    /**
     * 计算当前记录哈希
     */
    public static String computeHash(String prevHash, String bizType, String bizId,
                                      String action, String operator, String operateTime, String detail) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("prevHash", prevHash == null ? "" : prevHash);
        fields.put("bizType", nvl(bizType));
        fields.put("bizId", nvl(bizId));
        fields.put("action", nvl(action));
        fields.put("operator", nvl(operator));
        fields.put("operateTime", nvl(operateTime));
        fields.put("detail", nvl(detail));

        StringBuilder sb = new StringBuilder();
        fields.forEach((k, v) -> sb.append(k).append("=").append(v).append("&"));
        return DigestUtil.sha256Hex(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 查询上一条记录哈希（链尾）
     */
    public static String emptyPrevHash() {
        return "";
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
