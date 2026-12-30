<template>
  <div class="social-page">
    <div class="social-card">
      <div class="social-card__brand">
        <el-image :src="logo" class="social-card__logo" fit="contain" />
        <span class="social-card__brand-name">{{ appConfig.title }}</span>
      </div>

      <div class="social-card__heading">
        <h2 class="social-card__title">绑定系统账号</h2>
        <p class="social-card__desc">
          该微信尚未关联系统账号，请验证系统内已绑定的手机号完成关联
        </p>
      </div>

      <el-form
        ref="formRef"
        :model="formData"
        :rules="rules"
        size="large"
        class="social-card__form"
        @submit.prevent="handleSubmit"
      >
        <el-form-item prop="mobile">
          <el-input
            v-model.trim="formData.mobile"
            placeholder="请输入系统账号绑定的手机号"
            :prefix-icon="PhoneIcon"
            maxlength="11"
            autocomplete="tel"
          />
        </el-form-item>

        <el-form-item prop="smsCode">
          <div class="social-card__code-row">
            <el-input
              v-model.trim="formData.smsCode"
              placeholder="请输入短信验证码"
              :prefix-icon="MessageIcon"
              maxlength="6"
              autocomplete="one-time-code"
              @keyup.enter="handleSubmit"
            />
            <el-button
              :disabled="countdown > 0"
              :loading="sending"
              class="social-card__code-btn"
              @click="sendCode"
            >
              {{ countdown > 0 ? `${countdown}s 后重发` : "获取验证码" }}
            </el-button>
          </div>
        </el-form-item>

        <el-button
          type="primary"
          size="large"
          class="social-card__submit"
          :loading="loading"
          @click="handleSubmit"
        >
          验证并绑定登录
        </el-button>
      </el-form>

      <div class="social-card__footer">
        <a class="social-card__back" @click="router.replace('/login')">返回账号登录</a>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "WxOpenBind" });

import { Message, Phone } from "@element-plus/icons-vue";
import type { FormInstance, FormRules } from "element-plus";
import AuthAPI from "@/api/auth";
import router from "@/router";
import { useUserStore } from "@/stores";
import { appConfig } from "@/settings";
import logo from "@/assets/images/logo.png";
import { markRaw, onBeforeUnmount, onMounted, reactive, ref } from "vue";

interface BindForm {
  mobile: string;
  smsCode: string;
}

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
const formRef = ref<FormInstance>();
const loading = ref(false);
const sending = ref(false);
const countdown = ref(0);
const bindKey = ref("");

const PhoneIcon = markRaw(Phone);
const MessageIcon = markRaw(Message);

const formData = reactive<BindForm>({
  mobile: "",
  smsCode: "",
});

const rules: FormRules<BindForm> = {
  mobile: [
    { required: true, message: "请输入手机号", trigger: "blur" },
    { pattern: /^1[3-9]\d{9}$/, message: "手机号格式不正确", trigger: "blur" },
  ],
  smsCode: [{ required: true, message: "请输入短信验证码", trigger: "blur" }],
};

let countdownTimer: ReturnType<typeof setInterval> | null = null;

function startCountdown() {
  stopCountdown();
  countdown.value = 60;
  countdownTimer = setInterval(() => {
    countdown.value -= 1;
    if (countdown.value <= 0) stopCountdown();
  }, 1000);
}

function stopCountdown() {
  if (countdownTimer) {
    clearInterval(countdownTimer);
    countdownTimer = null;
  }
  countdown.value = 0;
}

async function sendCode() {
  const valid = await formRef.value?.validateField("mobile").then(
    () => true,
    () => false
  );
  if (!valid || !bindKey.value) return;

  sending.value = true;
  try {
    const devCode = await AuthAPI.wxOpenSendCode(bindKey.value, formData.mobile);
    if (devCode) {
      ElMessage.info(`本地测试验证码：${devCode}`);
    } else {
      ElMessage.success("验证码已发送");
    }
    startCountdown();
  } catch (err: unknown) {
    if (!(err as { _handled?: boolean })?._handled) {
      ElMessage.error(err instanceof Error ? err.message : "发送失败，请重试");
    }
  } finally {
    sending.value = false;
  }
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid || !bindKey.value) return;

  loading.value = true;
  try {
    const result = await AuthAPI.wxOpenBind({
      bindKey: bindKey.value,
      mobile: formData.mobile,
      smsCode: formData.smsCode,
    });
    userStore.loginByWxOpen(result);
    await router.replace(resolveSafeRedirect(result.redirect, "/dashboard"));
  } catch (err: unknown) {
    if (!(err as { _handled?: boolean })?._handled) {
      ElMessage.error(err instanceof Error ? err.message : "绑定失败，请重试");
    }
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  bindKey.value = (route.query.bindKey as string) || "";
  if (!bindKey.value) {
    ElMessage.error("绑定凭据无效或已过期，请重新扫码登录");
    router.replace("/login");
  }
});

onBeforeUnmount(stopCountdown);
</script>

<style lang="scss" scoped>
$primary: #1e4b8f;
$input-h: 44px;

.social-page {
  --el-color-primary: #1e4b8f;

  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px;
  background: #f4f6f9;
}

.social-card {
  width: 440px;
  max-width: 100%;
  padding: 36px 36px 30px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 16px 48px rgb(15 23 42 / 8%);

  &__brand {
    display: flex;
    gap: 10px;
    align-items: center;
    margin-bottom: 24px;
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

  &__heading {
    margin-bottom: 24px;
  }

  &__title {
    margin: 0 0 8px;
    font-size: 24px;
    font-weight: 700;
    color: #1e293b;
  }

  &__desc {
    margin: 0;
    font-size: 13px;
    line-height: 1.6;
    color: #64748b;
  }

  :deep(.el-form-item) {
    margin-bottom: 18px;
  }

  :deep(.el-input__wrapper) {
    height: $input-h;
    border-radius: 10px;
    box-shadow: 0 0 0 1px #e2e8f0 inset;

    &.is-focus {
      box-shadow:
        0 0 0 1.5px $primary inset,
        0 0 0 4px rgba($primary, 0.08);
    }
  }

  &__code-row {
    display: flex;
    gap: 10px;
    width: 100%;
  }

  &__code-btn {
    flex-shrink: 0;
    width: 112px;
    height: $input-h;
    padding: 0;
    font-size: 13px;
    font-weight: 500;
    color: $primary;
    background: rgba($primary, 0.05);
    border-color: rgba($primary, 0.2);
    border-radius: 10px;

    &:disabled {
      color: #94a3b8;
      background: #f8fafc;
      border-color: #e2e8f0;
    }
  }

  &__submit {
    width: 100%;
    height: 44px;
    margin-top: 4px;
    font-size: 15px;
    font-weight: 600;
    border-radius: 10px;
    box-shadow: 0 8px 20px rgba($primary, 0.2);
  }

  &__footer {
    margin-top: 20px;
    text-align: center;
  }

  &__back {
    font-size: 13px;
    font-weight: 500;
    color: $primary;
    cursor: pointer;

    &:hover {
      opacity: 0.8;
    }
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

  &__desc {
    color: #94a3b8;
  }

  :deep(.el-input__wrapper) {
    background: rgb(255 255 255 / 4%);
    box-shadow: 0 0 0 1px rgb(255 255 255 / 12%) inset;
  }

  &__code-btn {
    color: #93c5fd;
    background: rgb(59 130 246 / 12%);
    border-color: rgb(59 130 246 / 28%);
  }

  &__back {
    color: #93c5fd;
  }
}
</style>
