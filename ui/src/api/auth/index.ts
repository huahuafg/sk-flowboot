import request from "@/utils/request";
import type { CaptchaInfo, LoginRequest, LoginResult } from "./types";

/** 申请扫码票据的响应：票据字符串与有效期（秒） */
export interface QrCodeGenerateResult {
  /** 一次扫码登录会话的唯一票据，由 PC 端编码进二维码 */
  ticket: string;
  /** 票据有效期（秒），默认 300，过期后 Redis 自动清理 */
  expireSeconds: number;
}

/** 轮询扫码状态的响应 */
export interface QrCodeStatusResult {
  /** 当前票据 */
  ticket: string;
  /** 状态：WAITING/SCANNED/CONFIRMED/LOGGED_IN/CANCELED/EXPIRED */
  status: "WAITING" | "SCANNED" | "CONFIRMED" | "LOGGED_IN" | "CANCELED" | "EXPIRED";
  /** 脱敏昵称，仅 SCANNED 之后返回，WAITING 为 undefined */
  nickname?: string;
  /** 头像 URL，仅 SCANNED 之后返回 */
  avatar?: string;
  /** 票据剩余有效期（秒） */
  expireSeconds: number;
}

/** 微信开放平台网站应用扫码授权地址 */
export interface WxOpenAuthorizeResult {
  authorizeUrl: string;
  state: string;
  expireSeconds: number;
  appid: string;
  redirectUri: string;
}

/** 微信扫码登录最终结果（含原始跳转目标） */
export interface WxOpenLoginResult extends LoginResult {
  redirect: string;
}

const AUTH_BASE_URL = "/api/v1/auth";

const AuthAPI = {
  login(data: LoginRequest) {
    const payload: Pick<
      LoginRequest,
      "username" | "password" | "captchaId" | "captchaCode" | "tenantId"
    > = {
      username: data.username,
      password: data.password,
      captchaId: data.captchaId,
      captchaCode: data.captchaCode,
    };

    // 仅多租户场景传入 tenantId
    if (typeof data.tenantId !== "undefined") {
      payload.tenantId = data.tenantId;
    }

    return request<unknown, LoginResult>({
      url: `${AUTH_BASE_URL}/login`,
      method: "post",
      data: payload,
    });
  },

  switchTenant(tenantId: number) {
    return request<unknown, LoginResult>({
      url: `${AUTH_BASE_URL}/switch-tenant`,
      method: "post",
      params: { tenantId },
    });
  },

  refreshToken(refreshToken: string) {
    return request<unknown, LoginResult>({
      url: `${AUTH_BASE_URL}/refresh-token`,
      method: "post",
      params: { refreshToken },
      headers: {
        Authorization: "no-auth",
      },
    });
  },

  logout() {
    return request({
      url: `${AUTH_BASE_URL}/logout`,
      method: "delete",
    });
  },

  getCaptcha() {
    return request<unknown, CaptchaInfo>({
      url: `${AUTH_BASE_URL}/captcha`,
      method: "get",
    });
  },

  // ============ 手机号 + 短信验证码快捷登录 ============

  /** 发送登录短信验证码；本地测试模式返回测试验证码，生产模式返回 null */
  smsSendCode(mobile: string): Promise<string | null> {
    return request<unknown, string | null>({
      url: `${AUTH_BASE_URL}/sms/code`,
      method: "post",
      params: { mobile },
    });
  },

  smsLogin(mobile: string, code: string): Promise<LoginResult> {
    return request<unknown, LoginResult>({
      url: `${AUTH_BASE_URL}/sms/login`,
      method: "post",
      params: { mobile, code },
    });
  },

  // ============ 扫码登录 ============

  qrGenerate(): Promise<QrCodeGenerateResult> {
    return request<unknown, QrCodeGenerateResult>({
      url: `${AUTH_BASE_URL}/qr-code/generate`,
      method: "post",
    });
  },

  qrStatus(ticket: string): Promise<QrCodeStatusResult> {
    return request<unknown, QrCodeStatusResult>({
      url: `${AUTH_BASE_URL}/qr-code/status`,
      method: "get",
      params: { ticket },
    });
  },

  qrLogin(ticket: string): Promise<LoginResult> {
    return request<unknown, LoginResult>({
      url: `${AUTH_BASE_URL}/qr-code/login`,
      method: "post",
      data: { ticket },
    });
  },

  // ============ 微信开放平台扫码登录 ============

  wxOpenAuthorizeUrl(redirect?: string): Promise<WxOpenAuthorizeResult> {
    return request<unknown, WxOpenAuthorizeResult>({
      url: `${AUTH_BASE_URL}/wechat-open/authorize-url`,
      method: "get",
      params: redirect ? { redirect } : undefined,
      silentError: true,
    });
  },

  wxOpenExchange(ticket: string): Promise<WxOpenLoginResult> {
    return request<unknown, WxOpenLoginResult>({
      url: `${AUTH_BASE_URL}/wechat-open/exchange`,
      method: "post",
      data: { ticket },
    });
  },

  wxOpenSendCode(bindKey: string, mobile: string): Promise<string | null> {
    return request<unknown, string | null>({
      url: `${AUTH_BASE_URL}/wechat-open/send-code`,
      method: "post",
      params: { bindKey, mobile },
    });
  },

  wxOpenBind(data: {
    bindKey: string;
    mobile: string;
    smsCode: string;
  }): Promise<WxOpenLoginResult> {
    return request<unknown, WxOpenLoginResult>({
      url: `${AUTH_BASE_URL}/wechat-open/bind`,
      method: "post",
      data,
    });
  },
};

export default AuthAPI;

// 重导出类型
export * from "./types";
