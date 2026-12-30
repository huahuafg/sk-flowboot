<template>
  <div class="social-page">
    <div class="social-card">
      <div class="social-card__brand">
        <el-image :src="logo" class="social-card__logo" fit="contain" />
        <span class="social-card__brand-name">{{ appConfig.title }}</span>
      </div>

      <div class="social-card__body">
        <div class="social-card__spinner-wrap">
          <el-icon class="is-loading" :size="26"><Loading /></el-icon>
        </div>
        <h2 class="social-card__title">正在完成微信登录</h2>
        <p class="social-card__desc">{{ message }}</p>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "WxOpenCallback" });

import { Loading } from "@element-plus/icons-vue";
import AuthAPI from "@/api/auth";
import router from "@/router";
import { useUserStore } from "@/stores";
import { appConfig } from "@/settings";
import logo from "@/assets/images/logo.png";
import { onMounted, ref } from "vue";

function resolveSafeRedirect(raw?: string, fallback = "/dashboard"): string {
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

const route = useRoute();
const userStore = useUserStore();
const message = ref("正在安全换取登录凭证，请稍候...");

async function finishLogin() {
  const ticket = route.query.ticket as string | undefined;
  if (!ticket) {
    await router.replace("/login?wxError=A0263");
    return;
  }
  try {
    const result = await AuthAPI.wxOpenExchange(ticket);
    userStore.loginByWxOpen(result);
    await router.replace(resolveSafeRedirect(result.redirect, "/dashboard"));
  } catch (err: unknown) {
    const code = (err as { code?: string })?.code || "A0263";
    await router.replace(`/login?wxError=${encodeURIComponent(code)}`);
  }
}

onMounted(finishLogin);
</script>

<style lang="scss" scoped>
$primary: #1e4b8f;

.social-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px;
  background: #f4f6f9;
}

.social-card {
  width: 420px;
  max-width: 100%;
  padding: 36px 32px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 16px 48px rgb(15 23 42 / 8%);

  &__brand {
    display: flex;
    gap: 10px;
    align-items: center;
    justify-content: center;
    margin-bottom: 28px;
  }

  &__logo {
    width: 30px;
    height: 30px;
  }

  &__brand-name {
    font-size: 16px;
    font-weight: 600;
    color: #1e293b;
  }

  &__body {
    display: flex;
    flex-direction: column;
    gap: 10px;
    align-items: center;
    text-align: center;
  }

  &__spinner-wrap {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 52px;
    height: 52px;
    margin-bottom: 6px;
    color: $primary;
    background: rgba($primary, 0.08);
    border-radius: 50%;
  }

  &__title {
    margin: 0;
    font-size: 20px;
    font-weight: 650;
    color: #1e293b;
  }

  &__desc {
    margin: 0;
    font-size: 13px;
    color: #64748b;
  }
}

.dark .social-page {
  background: #0b1020;
}

.dark .social-card {
  background: #0f172a;
  box-shadow: 0 16px 48px rgb(0 0 0 / 35%);

  &__brand-name,
  &__title {
    color: #f1f5f9;
  }

  &__spinner-wrap {
    color: #93c5fd;
    background: rgb(59 130 246 / 14%);
  }

  &__desc {
    color: #94a3b8;
  }
}
</style>
