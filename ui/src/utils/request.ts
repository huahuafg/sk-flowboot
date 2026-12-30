import axios, { type InternalAxiosRequestConfig, type AxiosResponse } from "axios";
import qs from "qs";

declare module "axios" {
  interface AxiosRequestConfig {
    /** 为 true 时跳过全局 ElMessage.error，交由调用方自行渲染错误状态 */
    silentError?: boolean;
  }
}

import { ApiCodeEnum } from "@/enums/api";
import { useUserStoreHook } from "@/stores/user";
import { usePermissionStoreHook } from "@/stores/permission";
import { AuthStorage, redirectToLogin } from "@/utils/auth";
import type { ApiResult } from "@/api/common";

// 防止同一请求在 token 刷新后重复进入重试，导致死循环
const retriedRequests = new WeakSet<InternalAxiosRequestConfig>();

// 短时间相同错误提示去重，避免并发请求返回 403/500 时满屏叠加弹窗
let lastToastMsg = "";
let lastToastAt = 0;
function showErrorOnce(msg: string) {
  const now = Date.now();
  if (msg === lastToastMsg && now - lastToastAt < 1500) {
    return;
  }
  lastToastMsg = msg;
  lastToastAt = now;
  ElMessage.error(msg);
}

function createHandledError(msg: string, code?: string) {
  const err = new Error(msg) as Error & { _handled?: boolean; code?: string };
  err._handled = true;
  if (code) err.code = code;
  return err;
}

/** 尝试将 application/json 类型的 Blob 解析为标准 ApiResult */
async function tryParseJsonBlob(data: unknown, contentType?: string): Promise<ApiResult | null> {
  if (!(data instanceof Blob)) {
    return null;
  }
  const ct = (contentType || data.type || "").toLowerCase();
  if (!ct.includes("application/json")) {
    return null;
  }
  try {
    const text = await data.text();
    return JSON.parse(text) as ApiResult;
  } catch {
    return null;
  }
}

const http = axios.create({
  baseURL: import.meta.env.VITE_APP_BASE_API,
  timeout: 50000,
  headers: { "Content-Type": "application/json;charset=utf-8" },
  // 数组参数序列化为 ids=1&ids=2，而非 ids[]=1&ids[]=2
  paramsSerializer: (params) => qs.stringify(params, { arrayFormat: "repeat" }),
});

http.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const token = AuthStorage.getAccessToken();

    // 约定：调用方设置 Authorization 为 "no-auth" 即跳过 token 注入
    if (config.headers.Authorization === "no-auth") {
      delete config.headers.Authorization;
    } else if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }

    return config;
  },
  (error) => Promise.reject(error)
);

http.interceptors.response.use(
  async (response: AxiosResponse<ApiResult>): Promise<AxiosResponse | any> => {
    const { responseType } = response.config;

    // 二进制响应先检测是否实际返回了业务错误 JSON，避免将错误 JSON 保存为损坏文件
    if (responseType === "blob" || responseType === "arraybuffer") {
      const contentType = String(response.headers?.["content-type"] || "");
      const jsonErr = await tryParseJsonBlob(response.data, contentType);
      if (jsonErr && jsonErr.code && jsonErr.code !== ApiCodeEnum.SUCCESS) {
        const msg = jsonErr.msg || "文件处理失败";
        showErrorOnce(msg);
        return Promise.reject(createHandledError(msg, jsonErr.code));
      }
      return response;
    }

    const { code, data, msg } = response.data;

    if (code === ApiCodeEnum.SUCCESS) {
      return data;
    }

    if (!response.config?.silentError) {
      showErrorOnce(msg || "系统出错");
    }
    return Promise.reject(createHandledError(msg || "系统出错", code));
  },

  async (error) => {
    const { config, response } = error;

    if (!response) {
      showErrorOnce("网络连接失败，请检查后端服务是否正常");
      return Promise.reject(createHandledError("网络连接失败"));
    }

    const contentType = String(response.headers?.["content-type"] || "");
    const parsedBlob = await tryParseJsonBlob(response.data, contentType);
    const { code, msg } = (parsedBlob || response.data || {}) as ApiResult;

    // Token 过期
    if (code === ApiCodeEnum.ACCESS_TOKEN_INVALID) {
      if (!config || retriedRequests.has(config)) {
        await redirectToLogin("登录已过期，请重新登录");
        return Promise.reject(createHandledError("登录已过期，请重新登录", code));
      }

      retriedRequests.add(config);

      try {
        const userStore = useUserStoreHook();
        await userStore.refreshTokenOnce();

        const token = AuthStorage.getAccessToken();
        if (token) {
          config.headers.set("Authorization", `Bearer ${token}`);
        }

        return http(config);
      } catch {
        await redirectToLogin("登录已过期，请重新登录");
        return Promise.reject(createHandledError("登录已过期，请重新登录", code));
      }
    }

    // Refresh token 失效
    if (code === ApiCodeEnum.REFRESH_TOKEN_INVALID) {
      await redirectToLogin("登录已过期，请重新登录", false);
      return Promise.reject(createHandledError("登录已过期，请重新登录", code));
    }

    // 权限不足
    if (code === ApiCodeEnum.PERMISSION_DENIED || response.status === 403) {
      const permissionStore = usePermissionStoreHook();
      await permissionStore.refreshPermissions();
      const friendly =
        msg || "权限不足：您没有访问该功能的权限，请联系管理员在「角色管理」中分配对应菜单或按钮权限";
      showErrorOnce(friendly);
      return Promise.reject(createHandledError(friendly, code));
    }

    const fallback = msg || "请求失败，请稍后重试";
    if (!config?.silentError) {
      showErrorOnce(fallback);
    }
    return Promise.reject(createHandledError(fallback, code));
  }
);

export default http;
