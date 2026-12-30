import { store } from "@/stores";

import AuthAPI from "@/api/auth";
import UserAPI from "@/api/system/user";
import type { LoginRequest, WxOpenLoginResult } from "@/api/auth";
import type { UserInfo } from "@/api/system/user";

import { AuthStorage } from "@/utils/auth";
import { usePermissionStoreHook } from "@/stores/permission";
import { useDictStoreHook } from "@/stores/dict";
import { useTagsViewStore } from "@/stores";
import { cleanupSseServices } from "@/composables";

// 登录保护窗口时长(ms)：成功写入 token 后的这段时间内，
// 由陈旧请求(如过期 token 触发的 401)引起的登出/清 token 会被忽略，
// 避免"登录成功却被并发到达的旧 401 拉回登录页"的竞态。
const LOGIN_PROTECTION_WINDOW_MS = 8_000;

export const useUserStore = defineStore("user", () => {
  // 用户信息
  const userInfo = ref<UserInfo>({} as UserInfo);
  // 记住我状态
  const rememberMe = ref(AuthStorage.getRememberMe());
  // 登录保护截止时间戳(0 表示未处于保护期)
  const loginProtectedUntil = ref(0);

  /** 开启登录保护窗口 */
  function enableLoginProtection(): void {
    loginProtectedUntil.value = Date.now() + LOGIN_PROTECTION_WINDOW_MS;
  }

  /** 是否正处于登录保护期 */
  function isLoginProtected(): boolean {
    return Date.now() < loginProtectedUntil.value;
  }

  /**
   * 登录
   */
  async function login(loginRequest: LoginRequest): Promise<void> {
    const { accessToken, refreshToken } = await AuthAPI.login(loginRequest);
    rememberMe.value = loginRequest.rememberMe ?? false;
    AuthStorage.setTokens(accessToken, refreshToken, rememberMe.value);
    enableLoginProtection();
  }

  /**
   * 手机号 + 短信验证码快捷登录
   */
  async function loginBySms(
    mobile: string,
    smsCode: string,
    rememberMeFlag = false
  ): Promise<void> {
    const { accessToken, refreshToken } = await AuthAPI.smsLogin(mobile, smsCode);
    rememberMe.value = rememberMeFlag;
    AuthStorage.setTokens(accessToken, refreshToken, rememberMeFlag);
    enableLoginProtection();
  }

  /**
   * 扫码登录：用票据换取会话令牌
   */
  async function loginByQrCode(ticket: string): Promise<void> {
    const { accessToken, refreshToken } = await AuthAPI.qrLogin(ticket);
    AuthStorage.setTokens(accessToken, refreshToken, false);
    enableLoginProtection();
  }

  /**
   * 微信开放平台扫码登录：写入回调换取的会话令牌
   */
  function loginByWxOpen(result: WxOpenLoginResult): void {
    AuthStorage.setTokens(result.accessToken, result.refreshToken, false);
    enableLoginProtection();
  }

  let refreshPromise: Promise<void> | null = null;

  /**
   * 刷新 token（单飞模式）
   *
   * 多个并发请求遇到 token 过期时，共享同一次 refresh 请求。
   */
  function refreshTokenOnce(): Promise<void> {
    if (refreshPromise) return refreshPromise;

    refreshPromise = doRefreshToken().finally(() => {
      refreshPromise = null;
    });

    return refreshPromise;
  }

  /**
   * 获取用户信息
   */
  async function getUserInfo(): Promise<UserInfo> {
    const data = await UserAPI.getInfo();
    if (!data) {
      throw new Error("Verification failed, please Login again.");
    }
    Object.assign(userInfo.value, data);
    return data;
  }

  /**
   * 登出
   */
  async function logout(): Promise<void> {
    await AuthAPI.logout();
    resetAllState();
  }

  /**
   * 重置所有系统状态
   *
   * 统一处理所有清理工作，包括用户凭证、路由、缓存等
   */
  function resetAllState(): void {
    // 1. 重置用户状态
    resetUserState();

    // 2. 重置其他模块状态
    usePermissionStoreHook().resetRouter();
    useDictStoreHook().clearDictCache();
    useTagsViewStore().delAllViews();

    // 3. 清理 SSE 连接
    cleanupSseServices();
  }

  /**
   * 重置用户状态
   *
   * 仅处理用户模块内的状态
   */
  function resetUserState(): void {
    AuthStorage.clearAuth();
    userInfo.value = {} as UserInfo;
  }

  /**
   * 刷新 token
   */
  async function doRefreshToken(): Promise<void> {
    const currentRefreshToken = AuthStorage.getRefreshToken();

    if (!currentRefreshToken) {
      throw new Error("没有有效的刷新令牌");
    }

    const { accessToken, refreshToken: newRefreshToken } =
      await AuthAPI.refreshToken(currentRefreshToken);
    AuthStorage.setTokens(accessToken, newRefreshToken, AuthStorage.getRememberMe());
  }

  return {
    userInfo,
    rememberMe,
    isLoggedIn: () => !!AuthStorage.getAccessToken(),
    isLoginProtected,
    login,
    loginBySms,
    loginByQrCode,
    loginByWxOpen,
    logout,
    getUserInfo,
    resetAllState,
    resetUserState,
    refreshToken: doRefreshToken,
    refreshTokenOnce,
  };
});

/**
 * 在组件外部使用 UserStore 的钩子函数
 *
 * @see https://pinia.vuejs.org/core-concepts/outside-component-usage.html
 */
export function useUserStoreHook() {
  return useUserStore(store);
}
