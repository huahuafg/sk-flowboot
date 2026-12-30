package com.sk.boot.support.file.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.DocOnlineProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * DocOnline 在线文档服务后端签名代理客户端
 *
 * <p>{@code apiSecret} 仅在本类内部参与签名计算，严禁下发至前端。
 * 签名算法：{@code MD5(apiKey + apiSecret + timestamp + documentId).toLowerCase()}。
 * 复用基于 JDK {@link HttpClient} 的连接池化流式客户端，避免每次请求重建连接及大文件堆缓冲。
 *
 * @author sk
 */
@Slf4j
@Component
public class DocOnlineClient {

    private static final long SIGNATURE_TTL_MS = 5 * 60 * 1000L;

    private final DocOnlineProperties properties;
    private final JsonMapper jsonMapper;
    private volatile RestTemplate sharedRestTemplate;

    public DocOnlineClient(DocOnlineProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    public boolean isEnabled() {
        return properties.isEnabled()
                && StrUtil.isNotBlank(properties.getBaseUrl())
                && StrUtil.isNotBlank(properties.getApiKey())
                && StrUtil.isNotBlank(properties.getApiSecret());
    }

    /**
     * 计算 DocOnline 请求签名（32位小写 MD5）
     */
    public String computeSignature(long timestamp, String documentId) {
        String signStr = properties.getApiKey() + properties.getApiSecret() + timestamp + documentId;
        return DigestUtil.md5Hex(signStr).toLowerCase(Locale.ROOT);
    }

    /**
     * 校验 DocOnline 回调签名与时间戳有效性（5 分钟窗口 + 常量时间比对防计时攻击）
     */
    public boolean verifyCallbackSignature(String apiKey, String timestampStr, String documentId, String signature) {
        if (!isEnabled() || StrUtil.hasBlank(apiKey, timestampStr, documentId, signature)) {
            return false;
        }
        if (!MessageDigest.isEqual(
                properties.getApiKey().getBytes(StandardCharsets.UTF_8),
                apiKey.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        try {
            long ts = Long.parseLong(timestampStr);
            if (Math.abs(System.currentTimeMillis() - ts) > SIGNATURE_TTL_MS) {
                return false;
            }
            String expected = computeSignature(ts, documentId);
            String provided = signature.trim().toLowerCase(Locale.ROOT);
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    provided.getBytes(StandardCharsets.UTF_8));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * 查询文档是否已在 DocOnline 中存在（用于幂等会话编排，避免二次 create 报错）
     */
    public boolean documentExists(String documentId) {
        ensureEnabled();
        String url = trimBaseUrl() + "/api/v1/documents/" + documentId;
        HttpHeaders headers = buildAuthHeaders(documentId);
        try {
            ResponseEntity<String> resp = restTemplate().exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            if (!resp.getStatusCode().is2xxSuccessful() || StrUtil.isBlank(resp.getBody())) {
                return false;
            }
            JsonNode root = jsonMapper.readTree(resp.getBody());
            return root.path("code").asInt(-1) == 0 && !root.path("data").isMissingNode() && !root.path("data").isNull();
        } catch (Exception e) {
            log.debug("查询 DocOnline 文档存在性返回异常(按不存在处理): docId={}, err={}", documentId, e.getMessage());
            return false;
        }
    }

    /**
     * 上传/同步文档到 DocOnline 并获取编辑器/预览 URL
     */
    public String createDocument(String documentId, String userId, String userName,
                                 String fileName, String fileType, String callbackUrl,
                                 InputStream fileStream, long contentLength) {
        ensureEnabled();
        String url = trimBaseUrl() + "/api/v1/documents/create";
        HttpHeaders headers = buildAuthHeaders(documentId);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("documentId", documentId);
        body.add("userId", userId);
        body.add("userName", userName);
        body.add("name", fileName);
        body.add("fileType", fileType);
        if (StrUtil.isNotBlank(callbackUrl)) {
            body.add("callbackUrl", callbackUrl);
        }
        if (fileStream != null) {
            InputStreamResource resource = new InputStreamResource(fileStream) {
                @Override
                public String getFilename() {
                    return fileName;
                }

                @Override
                public long contentLength() {
                    return contentLength > 0 ? contentLength : -1;
                }
            };
            body.add("file", resource);
        }

        ResponseEntity<String> resp = restTemplate().postForEntity(url, new HttpEntity<>(body, headers), String.class);
        return extractEditorUrl(resp.getBody());
    }

    /**
     * 获取只读预览 URL
     */
    public String getPreviewUrl(String documentId, String userId, String userName) {
        ensureEnabled();
        String url = trimBaseUrl() + "/api/v1/documents/" + documentId + "/preview";
        return requestEditorUrl(url, documentId, userId, userName);
    }

    /**
     * 获取可编辑 URL
     */
    public String getEditUrl(String documentId, String userId, String userName) {
        ensureEnabled();
        String url = trimBaseUrl() + "/api/v1/documents/" + documentId + "/edit";
        return requestEditorUrl(url, documentId, userId, userName);
    }

    /**
     * 流式下载 DocOnline 最新文档内容（不落地全量 byte[]）
     */
    public void downloadDocumentStream(String documentId, Consumer<InputStream> streamConsumer) {
        ensureEnabled();
        String url = trimBaseUrl() + "/api/v1/documents/" + documentId + "/download";
        HttpHeaders headers = buildAuthHeaders(documentId);
        restTemplate().execute(url, HttpMethod.GET, req -> req.getHeaders().addAll(headers), clientResp -> {
            if (!clientResp.getStatusCode().is2xxSuccessful()) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR, "从 DocOnline 拉取文档失败: " + clientResp.getStatusCode());
            }
            MediaType ct = clientResp.getHeaders().getContentType();
            if (ct != null && MediaType.APPLICATION_JSON.isCompatibleWith(ct)) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR, "DocOnline 文档下载返回错误响应，文档可能尚未保存");
            }
            try (InputStream in = clientResp.getBody()) {
                streamConsumer.accept(in);
            } catch (IOException e) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR, "读取 DocOnline 文档流失败");
            }
            return null;
        });
    }

    private String requestEditorUrl(String url, String documentId, String userId, String userName) {
        HttpHeaders headers = buildAuthHeaders(documentId);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        body.add("userId", userId);
        body.add("userName", userName);
        ResponseEntity<String> resp = restTemplate().postForEntity(url, new HttpEntity<>(body, headers), String.class);
        return extractEditorUrl(resp.getBody());
    }

    private HttpHeaders buildAuthHeaders(String documentId) {
        long ts = System.currentTimeMillis();
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-API-Key", properties.getApiKey());
        headers.set("X-Timestamp", String.valueOf(ts));
        headers.set("X-Signature", computeSignature(ts, documentId));
        return headers;
    }

    private String extractEditorUrl(String json) {
        try {
            JsonNode root = jsonMapper.readTree(json);
            int code = root.path("code").asInt(-1);
            if (code != 0) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR,
                        "DocOnline 返回错误: " + root.path("message").asText("未知错误"));
            }
            String editorUrl = root.path("data").path("editor").path("url").asText("");
            if (StrUtil.isBlank(editorUrl)) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR, "DocOnline 未返回编辑器 URL");
            }
            return editorUrl;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析 DocOnline 响应失败: {}", json, e);
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "解析 DocOnline 响应失败");
        }
    }

    private RestTemplate restTemplate() {
        RestTemplate rt = this.sharedRestTemplate;
        if (rt == null) {
            synchronized (this) {
                rt = this.sharedRestTemplate;
                if (rt == null) {
                    Duration timeout = Duration.ofMillis(Math.max(1000, properties.getTimeoutMs()));
                    HttpClient httpClient = HttpClient.newBuilder()
                            .connectTimeout(timeout)
                            .build();
                    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
                    factory.setReadTimeout(timeout);
                    rt = new RestTemplate(factory);
                    this.sharedRestTemplate = rt;
                }
            }
        }
        return rt;
    }

    private void ensureEnabled() {
        if (!isEnabled()) {
            throw new BusinessException(ResultCode.SYSTEM_ERROR, "DocOnline 在线文档服务未启用或配置不完整");
        }
    }

    private String trimBaseUrl() {
        String base = properties.getBaseUrl().trim();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
