<template>
  <div class="login-page">
    <div class="login-layout">
      <!-- 左侧深色品牌区 -->
      <aside class="login-brand">
        <div class="login-brand__header">
          <el-image :src="logo" class="login-brand__logo" fit="contain" />
          <div class="login-brand__identity">
            <span class="login-brand__name">{{ appConfig.title }}</span>
            <span class="login-brand__version">v{{ appConfig.version }}</span>
          </div>
        </div>

        <div class="login-brand__hero">
          <div class="login-brand__badge">
            <span class="login-brand__badge-dot" />
            <span>安全 · 可信 · 可扩展</span>
          </div>
          <h1 class="login-brand__title">枢流快速开发平台<br />企业级工作流引擎</h1>
          <p class="login-brand__desc">
            统一五级权限治理、可视化流程编排与防篡改审计哈希链，为审计、风控与 OA 业务系统提供开箱即用的研发底座。
          </p>

          <div class="login-brand__features">
            <div class="login-brand__feature">
              <span class="login-brand__feature-icon-wrap">
                <span class="login-brand__feature-icon i-svg:role" />
              </span>
              <div class="login-brand__feature-meta">
                <strong>五级 RBAC 权限</strong>
                <span>数据 · 菜单 · 按钮 · 接口 · 字段级管控</span>
              </div>
            </div>
            <div class="login-brand__feature">
              <span class="login-brand__feature-icon-wrap">
                <span class="login-brand__feature-icon i-svg:flow" />
              </span>
              <div class="login-brand__feature-meta">
                <strong>深度工作流集成</strong>
                <span>动态表单绑定、实时流程图与转办/加签全周期审批</span>
              </div>
            </div>
            <div class="login-brand__feature">
              <span class="login-brand__feature-icon-wrap">
                <span class="login-brand__feature-icon i-svg:monitor" />
              </span>
              <div class="login-brand__feature-meta">
                <strong>可信审计与文件底座</strong>
                <span>SHA-256 审计哈希链、大文件断点续传与在线预览</span>
              </div>
            </div>
          </div>
        </div>

        <div class="login-brand__footer">
          <span>权限管控</span>
          <span class="login-brand__dot">·</span>
          <span>流程编排</span>
          <span class="login-brand__dot">·</span>
          <span>可信审计</span>
          <span class="login-brand__dot">·</span>
          <span>文件中心</span>
        </div>
      </aside>

      <!-- 右侧浅色认证区 -->
      <main class="login-panel">
        <div class="login-toolbar">
          <ThemeSwitch />
          <LangSelect size="text-18px" />
        </div>

        <div class="login-panel__inner">
          <template v-if="component !== 'resetPwd'">
            <div class="login-panel__heading">
              <div class="login-panel__eyebrow-bar" aria-hidden="true" />
              <h2 class="login-panel__title">欢迎登录</h2>
              <p class="login-panel__desc">选择方式完成身份验证后进入系统</p>
            </div>

            <!-- 顶部三态 Tab：Lucide 线性图标（1.5px 描边）+ 选中态主色下划线 -->
            <div class="login-tabs" role="tablist" aria-label="登录方式">
              <button
                type="button"
                role="tab"
                :aria-selected="component === 'login'"
                class="login-tabs__item"
                :class="{ 'is-active': component === 'login' }"
                @click="component = 'login'"
              >
                <svg
                  class="login-tabs__svg"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.5"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  aria-hidden="true"
                >
                  <path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2" />
                  <circle cx="12" cy="7" r="4" />
                </svg>
                <span>账号登录</span>
              </button>
              <button
                type="button"
                role="tab"
                :aria-selected="component === 'sms'"
                class="login-tabs__item"
                :class="{ 'is-active': component === 'sms' }"
                @click="component = 'sms'"
              >
                <svg
                  class="login-tabs__svg"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.5"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  aria-hidden="true"
                >
                  <rect width="14" height="20" x="5" y="2" rx="2" ry="2" />
                  <path d="M12 18h.01" />
                </svg>
                <span>短信登录</span>
              </button>
              <button
                type="button"
                role="tab"
                :aria-selected="component === 'qrcode'"
                class="login-tabs__item"
                :class="{ 'is-active': component === 'qrcode' }"
                @click="component = 'qrcode'"
              >
                <svg
                  class="login-tabs__svg"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.5"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  aria-hidden="true"
                >
                  <rect width="5" height="5" x="3" y="3" rx="1" />
                  <rect width="5" height="5" x="16" y="3" rx="1" />
                  <rect width="5" height="5" x="3" y="16" rx="1" />
                  <path d="M21 16h-3a2 2 0 0 0-2 2v3" />
                  <path d="M21 21v.01" />
                  <path d="M12 7v3a2 2 0 0 1-2 2H7" />
                  <path d="M3 12h.01" />
                  <path d="M12 3h.01" />
                  <path d="M12 16v.01" />
                  <path d="M16 12h1" />
                  <path d="M21 12v.01" />
                  <path d="M12 21v-1" />
                </svg>
                <span>微信扫码</span>
              </button>
            </div>
          </template>

          <!-- 固定最小高度容器，三种方式切换时顶部标题与分段条零跳动 -->
          <div class="login-panel__stage">
            <transition name="fade-slide" mode="out-in">
              <div v-if="component === 'login'" key="login" class="login-form-wrap">
                <el-form
                  ref="loginFormRef"
                  :model="loginFormData"
                  :rules="loginRules"
                  size="large"
                  :validate-on-rule-change="false"
                >
                  <el-form-item prop="username">
                    <el-input
                      v-model.trim="loginFormData.username"
                      placeholder="请输入用户名"
                      :prefix-icon="UserIcon"
                      autocomplete="username"
                    />
                  </el-form-item>

                  <el-tooltip :visible="isCapsLock" content="大写锁定已开启" placement="right">
                    <el-form-item prop="password">
                      <el-input
                        v-model.trim="loginFormData.password"
                        placeholder="请输入密码"
                        type="password"
                        show-password
                        autocomplete="current-password"
                        :prefix-icon="LockIcon"
                        @keyup="checkCapsLock"
                        @keyup.enter="handleLoginSubmit"
                      />
                    </el-form-item>
                  </el-tooltip>

                  <el-form-item prop="captchaCode">
                    <div class="captcha-row">
                      <el-input
                        v-model.trim="loginFormData.captchaCode"
                        placeholder="请输入验证码"
                        class="captcha-row__input"
                        @keyup.enter="handleLoginSubmit"
                      >
                        <template #prefix>
                          <svg
                            class="input-prefix-icon"
                            viewBox="0 0 24 24"
                            fill="none"
                            stroke="currentColor"
                            stroke-width="1.5"
                            stroke-linecap="round"
                            stroke-linejoin="round"
                            aria-hidden="true"
                          >
                            <path d="M12 3 5 6v5c0 4.5 3 8.2 7 10 4-1.8 7-5.5 7-10V6l-7-3Z" />
                            <path d="m9 12 2 2 4-4" />
                          </svg>
                        </template>
                      </el-input>
                      <div class="captcha-img" title="点击刷新验证码" @click="getCaptcha">
                        <el-icon v-if="codeLoading" class="is-loading" :size="16">
                          <Loading />
                        </el-icon>
                        <img v-else-if="captchaBase64" :src="captchaBase64" alt="验证码" />
                        <el-icon v-else :size="16"><Refresh /></el-icon>
                      </div>
                      <button
                        type="button"
                        class="captcha-refresh"
                        title="刷新验证码"
                        aria-label="刷新验证码"
                        @click="getCaptcha"
                      >
                        <svg
                          viewBox="0 0 24 24"
                          fill="none"
                          stroke="currentColor"
                          stroke-width="1.5"
                          stroke-linecap="round"
                          stroke-linejoin="round"
                          aria-hidden="true"
                        >
                          <path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8" />
                          <path d="M21 3v5h-5" />
                          <path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16" />
                          <path d="M8 16H3v5" />
                        </svg>
                      </button>
                    </div>
                  </el-form-item>

                  <div class="login-options">
                    <el-checkbox v-model="loginFormData.rememberMe">记住我</el-checkbox>
                    <a class="login-options__link" @click="component = 'resetPwd'">忘记密码？</a>
                  </div>

                  <el-button
                    :loading="loading"
                    type="primary"
                    size="large"
                    class="login-btn"
                    @click="handleLoginSubmit"
                  >
                    登录
                  </el-button>
                </el-form>
              </div>

              <SmsLogin
                v-else-if="component === 'sms'"
                key="sms"
                class="login-form-wrap"
              />

              <QrCodeLogin
                v-else-if="component === 'qrcode'"
                key="qrcode"
                class="login-form-wrap"
              />

              <ResetPwd
                v-else
                key="resetPwd"
                class="login-form-wrap"
                @update:model-value="component = $event"
              />
            </transition>
          </div>

          <p class="login-panel__posture">
            <span class="login-panel__posture-dot" aria-hidden="true" />
            <span>可信身份入口 · 本次访问已被记录</span>
          </p>
        </div>

        <footer class="login-footer">
          <span>安全 · 可信 · 可扩展</span>
          <span class="login-footer__meta">Copyright © 2026 SK-FlowBoot · v{{ appConfig.version }}</span>
        </footer>
      </main>

      <!-- 右侧深蓝品牌收边列（与左栏同色系，构成三段式） -->
      <aside class="login-spine" aria-hidden="true">
        <span class="login-spine__line login-spine__line--top" />
        <span class="login-spine__text">枢流快速开发平台</span>
        <span class="login-spine__line login-spine__line--bottom" />
      </aside>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "LoginPage", inheritAttrs: false });

import { Lock, Loading, Refresh, User } from "@element-plus/icons-vue";
import type { FormInstance } from "element-plus";
import AuthAPI from "@/api/auth";
import type { LoginRequest } from "@/api/auth";
import router from "@/router";
import { useUserStore } from "@/stores";
import { AuthStorage } from "@/utils/auth";
import { appConfig } from "@/settings";
import ThemeSwitch from "@/components/ThemeSwitch/index.vue";
import ResetPwd from "./components/ResetPwd.vue";
import QrCodeLogin from "./components/QrCodeLogin.vue";
import SmsLogin from "./components/SmsLogin.vue";
import logo from "@/assets/images/logo.png";

type LoginMode = "login" | "sms" | "qrcode" | "resetPwd";

const WX_ERROR_MAP: Record<string, string> = {
  A0260: "微信开放平台登录尚未配置，请联系管理员",
  A0261: "微信登录状态已过期，请重新扫码",
  A0262: "微信授权码无效或已过期，请重新扫码",
  A0263: "微信登录凭据无效或已过期，请重新扫码",
  A0264: "微信账号绑定凭据无效或已过期，请重新扫码",
  A0202: "未找到对应的系统账号",
  A0203: "当前账号已被禁用，请联系管理员",
};

function resolveSafeRedirect(raw?: string, fallback = "/"): string {
  if (!raw) return fallback;
  try {
    const decoded = decodeURIComponent(raw);
    if (!decoded.startsWith("/") || decoded.startsWith("//") || decoded.includes("\\")) {
      return fallback;
    }
    return decoded;
  } catch {
    return fallback;
  }
}

const userStore = useUserStore();
const route = useRoute();
const component = ref<LoginMode>("login");

const loginFormRef = ref<FormInstance>();
const loading = ref(false);
const isCapsLock = ref(false);
const captchaBase64 = ref<string>();
const codeLoading = ref(false);

const UserIcon = markRaw(User);
const LockIcon = markRaw(Lock);

const loginFormData = ref<LoginRequest>({
  username: "admin",
  password: "123456",
  captchaId: "",
  captchaCode: "",
  rememberMe: AuthStorage.getRememberMe(),
});

const loginRules = computed(() => ({
  username: [{ required: true, trigger: "blur", message: "请输入用户名" }],
  password: [
    { required: true, trigger: "blur", message: "请输入密码" },
    { min: 6, message: "密码不能少于6位", trigger: "blur" },
  ],
  captchaCode: [{ required: true, trigger: "blur", message: "请输入验证码" }],
}));

function getCaptcha() {
  codeLoading.value = true;
  AuthAPI.getCaptcha()
    .then((d) => {
      loginFormData.value.captchaId = d.captchaId;
      captchaBase64.value = d.captchaBase64;
    })
    .catch(() => {
      captchaBase64.value = undefined;
    })
    .finally(() => {
      codeLoading.value = false;
    });
}

async function handleLoginSubmit() {
  const valid = await loginFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  loading.value = true;
  try {
    await userStore.login(loginFormData.value);
    const target = resolveSafeRedirect(route.query.redirect as string | undefined, "/");
    await router.push(target);
  } catch {
    loginFormData.value.captchaCode = "";
    getCaptcha();
  } finally {
    loading.value = false;
  }
}

function checkCapsLock(event: KeyboardEvent) {
  if (event instanceof KeyboardEvent) {
    isCapsLock.value = event.getModifierState("CapsLock");
  }
}

onMounted(() => {
  getCaptcha();
  const wxError = route.query.wxError as string | undefined;
  if (wxError) {
    ElMessage.error(WX_ERROR_MAP[wxError] || "微信扫码登录失败或已过期，请重新扫码");
    const safeRedirect = resolveSafeRedirect(route.query.redirect as string | undefined, "");
    router.replace({
      path: "/login",
      query: safeRedirect ? { redirect: safeRedirect } : undefined,
    });
  }
});
</script>

<style lang="scss" scoped>
$primary: #3b3f9c;
$primary-hover: #303483;
$bg: #f4f6f9;
$text-primary: #111827;
$text-secondary: #6b7280;
$text-muted: #9ca3af;
$input-h: 44px;

.login-page {
  --el-color-primary: #3b3f9c;
  --el-color-primary-light-3: #6c6fb5;
  --el-color-primary-light-5: #9598cc;
  --el-color-primary-light-7: #bfc1e1;
  --el-color-primary-light-8: #d4d5eb;
  --el-color-primary-light-9: #f0f1f8;
  --el-color-primary-dark-2: #303483;

  position: relative;
  display: flex;
  min-height: 100vh;
  overflow-x: hidden;
  background: $bg;
}

.login-toolbar {
  position: absolute;
  top: 20px;
  right: 24px;
  z-index: 10;
  display: flex;
  gap: 12px;
  align-items: center;
  color: $text-secondary;

  :deep(*) {
    cursor: pointer;
  }
}

.login-layout {
  display: flex;
  flex: 1;
  min-height: 100vh;
}

/* ================= 左侧深色品牌区 ================= */
.login-brand {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  justify-content: space-between;
  min-width: 0;
  min-height: 100vh;
  padding: 32px 64px;
  overflow: hidden;
  background:
    linear-gradient(155deg, rgb(10 25 56 / 84%) 0%, rgb(13 31 66 / 72%) 52%, rgb(8 19 42 / 90%) 100%),
    url("@/assets/images/login/brand-bg.jpg") center / cover no-repeat;
  animation: login-pane-in 0.36s ease-out both;

  &::after {
    position: absolute;
    bottom: -120px;
    left: -120px;
    width: 420px;
    height: 420px;
    pointer-events: none;
    content: "";
    background: radial-gradient(circle, rgb(59 130 246 / 18%) 0%, transparent 70%);
    border-radius: 50%;
  }

  &__header,
  &__hero,
  &__footer {
    position: relative;
    z-index: 1;
  }

  &__header {
    display: flex;
    gap: 12px;
    align-items: center;
  }

  &__logo {
    flex-shrink: 0;
    width: 38px;
    height: 38px;
  }

  &__identity {
    display: inline-flex;
    gap: 10px;
    align-items: center;
    min-width: 0;
  }

  &__name {
    font-size: 20px;
    font-weight: 600;
    line-height: 1;
    color: rgb(255 255 255 / 96%);
    letter-spacing: 0.2px;
  }

  &__version {
    display: inline-flex;
    align-items: center;
    height: 20px;
    padding: 0 8px;
    font-size: 11px;
    font-weight: 600;
    line-height: 1;
    color: rgb(226 232 240 / 88%);
    background: rgb(255 255 255 / 10%);
    border: 1px solid rgb(255 255 255 / 18%);
    border-radius: 999px;
  }

  &__hero {
    display: flex;
    flex-direction: column;
    max-width: 580px;
    padding: 40px 0;
  }

  &__badge {
    display: inline-flex;
    gap: 8px;
    align-items: center;
    width: fit-content;
    height: 28px;
    padding: 0 12px;
    margin-bottom: 22px;
    font-size: 12px;
    font-weight: 500;
    color: rgb(226 232 240 / 92%);
    background: rgb(255 255 255 / 8%);
    border: 1px solid rgb(255 255 255 / 16%);
    border-radius: 999px;
    backdrop-filter: blur(8px);
  }

  &__badge-dot {
    width: 6px;
    height: 6px;
    background: #60a5fa;
    border-radius: 50%;
    box-shadow: 0 0 0 3px rgb(96 165 250 / 25%);
  }

  &__title {
    margin: 0 0 18px;
    font-size: 40px;
    font-weight: 700;
    line-height: 1.24;
    color: #fff;
    letter-spacing: 0.4px;
  }

  &__desc {
    max-width: 480px;
    margin: 0;
    font-size: 15px;
    line-height: 1.78;
    color: rgb(226 232 240 / 74%);
  }

  &__features {
    display: flex;
    flex-direction: column;
    gap: 14px;
    margin-top: 36px;
  }

  &__feature {
    display: flex;
    gap: 14px;
    align-items: center;
    max-width: 440px;
    padding: 12px 16px;
    background: rgb(255 255 255 / 6%);
    border: 1px solid rgb(255 255 255 / 10%);
    border-radius: 12px;
    backdrop-filter: blur(8px);
  }

  &__feature-icon-wrap {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 36px;
    height: 36px;
    background: rgb(255 255 255 / 10%);
    border: 1px solid rgb(255 255 255 / 12%);
    border-radius: 10px;
  }

  &__feature-icon {
    width: 18px;
    height: 18px;
    color: #93c5fd;
  }

  &__feature-meta {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;

    strong {
      font-size: 14px;
      font-weight: 600;
      color: rgb(255 255 255 / 94%);
    }

    span {
      font-size: 12px;
      color: rgb(226 232 240 / 64%);
    }
  }

  &__footer {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    font-size: 12px;
    color: rgb(226 232 240 / 50%);
    letter-spacing: 0.2px;
  }

  &__dot {
    opacity: 0.55;
  }
}

/* ================= 中栏浅色认证区 ================= */
.login-panel {
  position: relative;
  z-index: 2;
  box-sizing: border-box;
  display: flex;
  flex: 0 0 36%;
  align-items: center;
  justify-content: center;
  min-width: 480px;
  max-width: 560px;
  padding: 72px 32px;
  overflow: hidden;
  background: linear-gradient(180deg, #fafbfe 0%, #f5f7fb 100%);
  border-left: 1px solid #e5e7eb;
  animation: login-pane-in 0.36s ease-out 0.04s both;

  &__inner {
    position: relative;
    z-index: 2;
    box-sizing: border-box;
    flex-shrink: 0;
    width: 420px;
    max-width: 100%;
    padding: 36px 34px 28px;
    background: #fff;
    border: 1px solid rgb(226 232 240 / 80%);
    border-radius: 16px;
    box-shadow:
      0 18px 48px rgb(15 23 42 / 7%),
      0 2px 8px rgb(15 23 42 / 4%);
  }

  &__heading {
    margin-bottom: 20px;
  }

  &__eyebrow-bar {
    width: 24px;
    height: 3px;
    margin-bottom: 14px;
    background: $primary;
    border-radius: 2px;
  }

  &__title {
    margin: 0 0 8px;
    font-size: 26px;
    font-weight: 700;
    line-height: 1.2;
    color: $text-primary;
    letter-spacing: -0.2px;
  }

  &__desc {
    margin: 0;
    font-size: 13px;
    color: $text-secondary;
  }

  &__stage {
    min-height: 272px;
  }

  &__posture {
    display: flex;
    gap: 8px;
    align-items: center;
    margin: 20px 0 0;
    font-size: 12px;
    color: $text-muted;
    letter-spacing: 0.05em;
  }

  &__posture-dot {
    flex-shrink: 0;
    width: 4px;
    height: 4px;
    background: #c7cbdf;
    border-radius: 50%;
  }
}

/* ================= 右侧浅色品牌书脊列 ================= */
.login-spine {
  position: relative;
  z-index: 2;
  display: flex;
  flex: 0 0 64px;
  flex-direction: column;
  gap: 18px;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  overflow: hidden;
  user-select: none;
  background: #fff;
  border-left: 1px solid #e5e7eb;
  animation: login-pane-in 0.36s ease-out 0.08s both;

  &__line {
    width: 1px;
    height: 36px;
    background: #cbd5e1;
  }

  &__text {
    font-size: 17px;
    font-weight: 600;
    line-height: 1;
    color: #334155;
    text-indent: 0.32em;
    letter-spacing: 0.32em;
    writing-mode: vertical-rl;
  }
}

/* 三态下划线 Tab 切换器 */
.login-tabs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  margin-bottom: 22px;
  border-bottom: 1px solid #edeff4;

  &__item {
    position: relative;
    display: inline-flex;
    gap: 6px;
    align-items: center;
    justify-content: center;
    height: 40px;
    padding: 0 4px 8px;
    font-size: 13px;
    font-weight: 500;
    color: $text-secondary;
    white-space: nowrap;
    cursor: pointer;
    background: transparent;
    border: none;
    transition: color 0.18s ease;

    &::after {
      position: absolute;
      right: 0;
      bottom: -1px;
      left: 0;
      height: 2px;
      content: "";
      background: transparent;
      transition: background-color 0.18s ease;
    }

    &:hover:not(.is-active) {
      color: $text-primary;
    }

    &.is-active {
      font-weight: 600;
      color: $primary;

      &::after {
        background: $primary;
      }
    }
  }

  &__svg {
    flex-shrink: 0;
    width: 16px;
    height: 16px;
  }
}

.login-form-wrap {
  width: 100%;
}

:deep(.el-form-item) {
  margin-bottom: 18px;
}

/* 作用域内恢复登录页 44px 大控件高度，覆盖全局 element-plus-overrides.scss 的 !important */
:deep(.el-input--large) {
  --el-input-height: #{$input-h};
  height: $input-h !important;
}

:deep(.el-input--large .el-input__wrapper) {
  height: $input-h !important;
  padding: 1px 14px;
  background-color: #fafbfc;
  border-radius: 8px;
  box-shadow: 0 0 0 1px #dcdfe6 inset;
  transition:
    box-shadow 0.16s ease,
    background-color 0.16s ease;

  &:hover {
    box-shadow: 0 0 0 1px #c7cbdf inset;
  }

  &.is-focus,
  &:focus-within {
    background-color: #fff;
    box-shadow:
      0 0 0 1px $primary inset,
      0 0 0 3px rgb(59 63 156 / 10%) !important;
  }
}

:deep(.el-input--large .el-input__inner) {
  height: calc(#{$input-h} - 2px) !important;
  font-size: 14px;
  line-height: calc(#{$input-h} - 2px);
}

:deep(.el-button--large) {
  height: $input-h !important;
}

:deep(.el-checkbox) {
  --el-checkbox-checked-bg-color: #{$primary};
  --el-checkbox-checked-input-border-color: #{$primary};
  --el-checkbox-checked-text-color: #{$text-secondary};
  --el-checkbox-input-border-color-hover: #{$primary};

  .el-checkbox__inner {
    width: 14px;
    height: 14px;
    border-color: #dcdfe6;
    border-radius: 3px;
  }

  .el-checkbox__input.is-checked .el-checkbox__inner {
    background-color: $primary;
    border-color: $primary;
  }

  .el-checkbox__input.is-checked + .el-checkbox__label {
    color: $text-secondary;
  }
}

.input-prefix-icon {
  display: inline-flex;
  width: 15px;
  height: 15px;
  color: $text-muted;
}

.captcha-row {
  display: flex;
  gap: 10px;
  align-items: center;
  width: 100%;

  &__input {
    flex: 1;
    min-width: 0;
  }
}

.captcha-img {
  box-sizing: border-box;
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 120px;
  height: $input-h;
  overflow: hidden;
  color: $text-muted;
  cursor: pointer;
  background: #f7f8fc;
  border: 1px solid #dcdfe6;
  border-radius: 8px;
  transition: border-color 0.2s ease;

  &:hover {
    border-color: $primary;
  }

  img {
    display: block;
    width: 100%;
    height: 100%;
    object-fit: contain;
  }
}

.captcha-refresh {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  color: $text-muted;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 4px;
  transition: color 0.16s ease;

  svg {
    width: 16px;
    height: 16px;
  }

  &:hover {
    color: $primary;
  }
}

.login-options {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: -2px 0 22px;
  font-size: 13px;
  color: $text-secondary;

  :deep(.el-checkbox) {
    height: auto;
  }

  &__link {
    font-size: 13px;
    font-weight: 500;
    color: $primary;
    cursor: pointer;
    transition: opacity 0.15s ease;

    &:hover {
      opacity: 0.78;
    }
  }
}

.login-btn {
  width: 100%;
  height: 46px !important;
  font-size: 16px;
  font-weight: 600;
  color: #fff;
  text-indent: 0.1em;
  letter-spacing: 0.1em;
  background-color: $primary;
  border-color: $primary;
  border-radius: 8px;
  box-shadow: 0 6px 18px rgb(59 63 156 / 26%);
  transition:
    transform 0.16s ease,
    background-color 0.16s ease,
    border-color 0.16s ease,
    box-shadow 0.16s ease;

  &:hover {
    background-color: $primary-hover;
    border-color: $primary-hover;
    box-shadow: 0 8px 20px rgb(59 63 156 / 30%);
    transform: translateY(-1px);
  }

  &:active {
    background-color: $primary-hover;
    border-color: $primary-hover;
    transform: translateY(0);
  }
}

.login-footer {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 28px 20px;
  font-size: 11px;
  color: $text-muted;
  border-top: 1px solid #eceff5;

  &__meta {
    font-variant-numeric: tabular-nums;
  }
}

/* ================= 暗黑模式 ================= */
.dark .login-page {
  background: #0b1020;
}

.dark .login-brand {
  background:
    linear-gradient(155deg, rgb(5 12 26 / 88%) 0%, rgb(8 17 36 / 80%) 52%, rgb(4 10 22 / 94%) 100%),
    url("@/assets/images/login/brand-bg.jpg") center / cover no-repeat;
}

.dark .login-toolbar {
  color: #cbd5e1;
}

.dark .login-panel {
  background: linear-gradient(180deg, #0d1424 0%, #0a101d 100%);
  border-left-color: rgb(255 255 255 / 8%);

  &__inner {
    background: #141e33;
    border-color: rgb(255 255 255 / 10%);
    box-shadow: 0 18px 48px rgb(0 0 0 / 36%);
  }

  &__eyebrow-bar {
    background: #8b90e0;
  }

  &__title {
    color: #f1f5f9;
  }

  &__desc {
    color: #94a3b8;
  }

  &__posture {
    color: #64748b;
  }

  &__posture-dot {
    background: #475569;
  }
}

.dark .login-spine {
  background: #0b1222;
  border-left-color: rgb(255 255 255 / 8%);

  &__line {
    background: rgb(148 163 184 / 28%);
  }

  &__text {
    color: #cbd5e1;
  }
}

.dark .login-tabs {
  border-bottom-color: rgb(255 255 255 / 10%);

  &__item {
    color: #94a3b8;

    &:hover:not(.is-active) {
      color: #e2e8f0;
    }

    &.is-active {
      color: #a5a9ec;

      &::after {
        background: #8b90e0;
      }
    }
  }
}

.dark :deep(.el-input--large .el-input__wrapper) {
  background-color: rgb(255 255 255 / 4%);
  box-shadow: 0 0 0 1px rgb(255 255 255 / 12%) inset;

  &:hover {
    box-shadow: 0 0 0 1px rgb(255 255 255 / 22%) inset;
  }

  &.is-focus,
  &:focus-within {
    background-color: rgb(255 255 255 / 6%);
    box-shadow:
      0 0 0 1px #8b90e0 inset,
      0 0 0 3px rgb(139 144 224 / 18%) !important;
  }
}

.dark :deep(.el-checkbox) {
  --el-checkbox-checked-bg-color: #8b90e0;
  --el-checkbox-checked-input-border-color: #8b90e0;
  --el-checkbox-checked-text-color: #cbd5e1;

  .el-checkbox__inner {
    background-color: transparent;
    border-color: rgb(255 255 255 / 24%);
  }

  .el-checkbox__input.is-checked .el-checkbox__inner {
    background-color: #8b90e0;
    border-color: #8b90e0;
  }

  .el-checkbox__input.is-checked + .el-checkbox__label {
    color: #cbd5e1;
  }
}

.dark .captcha-img {
  color: #6b7280;
  background: #f7f8fc;
  border-color: rgb(255 255 255 / 16%);
}

.dark .captcha-refresh {
  color: #64748b;

  &:hover {
    color: #a5a9ec;
  }
}

.dark .login-options__link {
  color: #a5a9ec;
}

.dark .login-footer {
  color: rgb(255 255 255 / 42%);
  border-top-color: rgb(255 255 255 / 8%);
}

/* ================= 切换动效 ================= */
.fade-slide-enter-active,
.fade-slide-leave-active {
  transition:
    opacity 0.18s ease,
    transform 0.18s ease;
}

.fade-slide-enter-from,
.fade-slide-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

@keyframes login-pane-in {
  from {
    opacity: 0;
  }

  to {
    opacity: 1;
  }
}

/* ================= 响应式适配 ================= */
@media (max-width: 1024px) {
  .login-layout {
    flex-direction: column;
  }

  .login-brand {
    flex: none;
    min-height: auto;
    padding: 24px 28px 12px;
    background: #fff;

    &::after,
    &__hero,
    &__footer {
      display: none;
    }

    &__name {
      color: $text-primary;
    }

    &__version {
      color: $primary;
      background: rgba($primary, 0.08);
      border-color: rgba($primary, 0.16);
    }
  }

  .dark .login-brand {
    background: #0f172a;

    &__name {
      color: #f1f5f9;
    }

    &__version {
      color: #93c5fd;
      background: rgb(59 130 246 / 14%);
      border-color: rgb(59 130 246 / 28%);
    }
  }

  .login-panel {
    flex: 1;
    justify-content: center;
    min-width: 0;
    max-width: none;
    padding: 72px 24px 80px;
    border-left: none;

    &__inner {
      width: 100%;
      max-width: 420px;
      padding: 32px 28px 24px;
    }
  }

  .login-spine {
    display: none;
  }

  .login-footer {
    flex-wrap: wrap;
    gap: 8px;
    padding: 12px 24px 18px;
  }
}

@media (max-width: 640px) {
  .login-brand {
    padding: 20px 20px 8px;
  }

  .login-panel {
    padding: 64px 20px 72px;

    &__inner {
      max-width: none;
      padding: 28px 20px 22px;
    }
  }

  .login-footer {
    justify-content: center;
    padding: 12px 20px 18px;
    text-align: center;

    &__meta {
      width: 100%;
      text-align: center;
    }
  }
}
</style>
