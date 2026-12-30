<template>
  <div class="qr-login">
    <div class="qr-login__board">
      <div v-if="state === 'loading'" class="qr-login__state">
        <el-icon class="is-loading qr-login__spinner" :size="24"><Loading /></el-icon>
        <span class="qr-login__state-desc">正在生成安全二维码...</span>
      </div>

      <div v-else-if="state === 'unconfigured'" class="qr-login__state">
        <div class="qr-login__icon-badge">
          <span class="qr-login__icon i-svg:qr-code" />
        </div>
        <strong class="qr-login__state-title">微信开放平台尚未配置</strong>
        <p class="qr-login__state-desc">
          请在服务端配置 <code>wx.open</code> 参数后启用微信扫码登录
        </p>
        <el-button size="small" class="qr-login__retry-btn" @click="start">
          <el-icon><Refresh /></el-icon>
          <span>重新检测</span>
        </el-button>
      </div>

      <div v-else-if="state === 'error'" class="qr-login__state">
        <div class="qr-login__icon-badge qr-login__icon-badge--warn">
          <el-icon :size="22"><Warning /></el-icon>
        </div>
        <strong class="qr-login__state-title">二维码加载失败</strong>
        <p class="qr-login__state-desc">{{ errorMessage }}</p>
        <el-button size="small" type="primary" plain class="qr-login__retry-btn" @click="start">
          <el-icon><Refresh /></el-icon>
          <span>点击重试</span>
        </el-button>
      </div>

      <div
        v-show="state === 'ready'"
        id="wx_login_container"
        ref="containerRef"
        class="qr-login__container"
      />
    </div>

    <div class="qr-login__footer">
      <p v-if="state === 'ready'" class="qr-login__tip">使用微信扫一扫，在手机上确认登录</p>
      <a v-if="state === 'ready' && authorizeUrl" class="qr-login__link" :href="authorizeUrl">
        无法扫码？打开微信独立登录页
      </a>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "QrCodeLogin", inheritAttrs: false });

import { Loading, Refresh, Warning } from "@element-plus/icons-vue";
import AuthAPI from "@/api/auth";
import { useRoute } from "vue-router";
import { onMounted, ref } from "vue";

type State = "loading" | "ready" | "unconfigured" | "error";

interface WXLoginOptions {
  self_redirect: boolean;
  id: string;
  appid: string;
  scope: string;
  redirect_uri: string;
  state: string;
  style?: string;
  href?: string;
}

type WXLoginCtor = new (options: WXLoginOptions) => void;

const WX_LOGIN_SCRIPT_URL =
  "https://res.wx.qq.com/connect/zh_CN/htmledition/js/wxLogin.js";
const CONTAINER_ID = "wx_login_container";

const route = useRoute();
const containerRef = ref<HTMLDivElement>();
const state = ref<State>("loading");
const errorMessage = ref("");
const authorizeUrl = ref("");

let scriptPromise: Promise<void> | null = null;

/** 动态加载微信官方 WXLogin 脚本（只需加载一次） */
function loadWxLoginScript(): Promise<void> {
  if ((window as unknown as { WXLogin?: WXLoginCtor }).WXLogin) {
    return Promise.resolve();
  }
  if (scriptPromise) return scriptPromise;

  scriptPromise = new Promise<void>((resolve, reject) => {
    const script = document.createElement("script");
    script.src = WX_LOGIN_SCRIPT_URL;
    script.async = true;
    script.onload = () => resolve();
    script.onerror = () => {
      scriptPromise = null;
      reject(new Error("加载微信登录脚本失败"));
    };
    document.head.appendChild(script);
  });
  return scriptPromise;
}

async function start() {
  state.value = "loading";
  errorMessage.value = "";
  authorizeUrl.value = "";
  if (containerRef.value) {
    containerRef.value.innerHTML = "";
  }
  try {
    const redirect = (route.query.redirect as string) || undefined;
    const res = await AuthAPI.wxOpenAuthorizeUrl(redirect);
    await loadWxLoginScript();

    const WXLogin = (window as unknown as { WXLogin?: WXLoginCtor }).WXLogin;
    if (!WXLogin || !containerRef.value) {
      throw new Error("微信登录组件不可用");
    }

    authorizeUrl.value = res.authorizeUrl;
    new WXLogin({
      self_redirect: false,
      id: CONTAINER_ID,
      appid: res.appid,
      scope: "snsapi_login",
      redirect_uri: encodeURIComponent(res.redirectUri),
      state: res.state,
      style: "black",
    });
    state.value = "ready";
  } catch (err: unknown) {
    const errCode = (err as { code?: string })?.code;
    if (errCode === "A0260") {
      state.value = "unconfigured";
      return;
    }
    errorMessage.value = "请检查网络连接或稍后重试";
    state.value = "error";
  }
}

onMounted(start);
</script>

<style lang="scss" scoped>
$primary: #3b3f9c;
$text-primary: #0f172a;
$text-muted: #64748b;

.qr-login {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  text-align: center;

  &__board {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 248px;
    height: 260px;
    overflow: hidden;
    background: #f8fafc;
    border: 1px solid #e2e8f0;
    border-radius: 14px;
  }

  &__container {
    position: relative;
    display: flex;
    align-items: flex-start;
    justify-content: center;
    width: 100%;
    height: 100%;
    overflow: hidden;

    /* 微信官方 iframe 顶部自带重复「微信登录」大标题，上移裁切只保留清爽二维码 */
    :deep(iframe) {
      width: 300px;
      height: 360px;
      margin-top: -54px;
      border: 0;
    }
  }

  &__state {
    display: flex;
    flex-direction: column;
    gap: 10px;
    align-items: center;
    justify-content: center;
    padding: 20px;
  }

  &__spinner {
    color: $primary;
  }

  &__icon-badge {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 48px;
    height: 48px;
    margin-bottom: 4px;
    color: $primary;
    background: rgba($primary, 0.08);
    border: 1px solid rgba($primary, 0.14);
    border-radius: 14px;

    &--warn {
      color: #d97706;
      background: #fffbeb;
      border-color: #fde68a;
    }
  }

  &__icon {
    width: 24px;
    height: 24px;
  }

  &__state-title {
    font-size: 15px;
    font-weight: 600;
    color: $text-primary;
  }

  &__state-desc {
    max-width: 196px;
    margin: 0;
    font-size: 12px;
    line-height: 1.6;
    color: $text-muted;

    code {
      padding: 1px 5px;
      font-size: 11px;
      color: $primary;
      background: rgba($primary, 0.08);
      border-radius: 4px;
    }
  }

  &__retry-btn {
    margin-top: 6px;
    border-radius: 8px;
  }

  &__footer {
    display: flex;
    flex-direction: column;
    gap: 6px;
    align-items: center;
    min-height: 38px;
    margin-top: 14px;
  }

  &__tip {
    margin: 0;
    font-size: 13px;
    color: $text-muted;
  }

  &__link {
    font-size: 12px;
    color: $primary;
    text-decoration: none;

    &:hover {
      text-decoration: underline;
    }
  }
}

.dark .qr-login {
  &__board {
    background: rgb(255 255 255 / 4%);
    border-color: rgb(255 255 255 / 12%);
  }

  &__state-title {
    color: #f1f5f9;
  }

  &__state-desc {
    color: #94a3b8;

    code {
      color: #a5a9ec;
      background: rgb(139 144 224 / 16%);
    }
  }

  &__icon-badge {
    color: #93c5fd;
    background: rgb(59 130 246 / 14%);
    border-color: rgb(59 130 246 / 26%);

    &--warn {
      color: #fbbf24;
      background: rgb(245 158 11 / 12%);
      border-color: rgb(245 158 11 / 25%);
    }
  }

  &__tip {
    color: #94a3b8;
  }

  &__link {
    color: #93c5fd;
  }
}
</style>
