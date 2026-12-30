<template>
  <div class="sms-login">
    <el-form
      ref="formRef"
      :model="formData"
      :rules="rules"
      size="large"
      :validate-on-rule-change="false"
    >
      <el-form-item prop="mobile">
        <el-input
          v-model.trim="formData.mobile"
          placeholder="请输入已绑定手机号"
          :prefix-icon="PhoneIcon"
          maxlength="11"
          autocomplete="tel"
        />
      </el-form-item>

      <el-form-item prop="smsCode">
        <div class="sms-login__code-row">
          <el-input
            v-model.trim="formData.smsCode"
            placeholder="请输入短信验证码"
            :prefix-icon="MessageIcon"
            maxlength="6"
            autocomplete="one-time-code"
            @keyup.enter="handleSubmit"
          />
          <el-button
            :loading="sending"
            :disabled="countdown > 0"
            class="sms-login__code-btn"
            @click="handleSendCode"
          >
            {{ countdown > 0 ? `${countdown}s 后重发` : "获取验证码" }}
          </el-button>
        </div>
      </el-form-item>

      <div class="sms-login__options">
        <el-checkbox v-model="formData.rememberMe">记住我</el-checkbox>
        <span class="sms-login__hint">仅限系统已绑定手机号</span>
      </div>

      <el-button
        :loading="loading"
        type="primary"
        size="large"
        class="sms-login__submit"
        @click="handleSubmit"
      >
        登录
      </el-button>
    </el-form>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "SmsLogin", inheritAttrs: false });

import { markRaw, onUnmounted, ref } from "vue";
import { Message, Phone } from "@element-plus/icons-vue";
import type { FormInstance } from "element-plus";
import AuthAPI from "@/api/auth";
import router from "@/router";
import { useUserStore } from "@/stores";
import { AuthStorage } from "@/utils/auth";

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

const formRef = ref<FormInstance>();
const loading = ref(false);
const sending = ref(false);
const countdown = ref(0);
let timer: ReturnType<typeof setInterval> | null = null;

const PhoneIcon = markRaw(Phone);
const MessageIcon = markRaw(Message);

const formData = ref({
  mobile: "",
  smsCode: "",
  rememberMe: AuthStorage.getRememberMe(),
});

const rules = {
  mobile: [
    { required: true, trigger: "blur", message: "请输入手机号" },
    { pattern: /^1[3-9]\d{9}$/, trigger: "blur", message: "请输入正确的手机号" },
  ],
  smsCode: [
    { required: true, trigger: "blur", message: "请输入短信验证码" },
    { pattern: /^\d{4,6}$/, trigger: "blur", message: "验证码为 4~6 位数字" },
  ],
};

function startCountdown() {
  countdown.value = 60;
  if (timer) clearInterval(timer);
  timer = setInterval(() => {
    countdown.value -= 1;
    if (countdown.value <= 0) {
      countdown.value = 0;
      if (timer) clearInterval(timer);
      timer = null;
    }
  }, 1000);
}

async function handleSendCode() {
  const valid = await formRef.value?.validateField("mobile").then(
    () => true,
    () => false
  );
  if (!valid) return;

  sending.value = true;
  try {
    const devCode = await AuthAPI.smsSendCode(formData.value.mobile);
    startCountdown();
    if (devCode) {
      ElMessage.info(`本地测试验证码：${devCode}`);
    } else {
      ElMessage.success("验证码已发送");
    }
  } catch {
    // 全局拦截器已弹出错误提示，避免未捕获 Promise 报错
  } finally {
    sending.value = false;
  }
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  loading.value = true;
  try {
    await userStore.loginBySms(
      formData.value.mobile,
      formData.value.smsCode,
      formData.value.rememberMe
    );
    const target = resolveSafeRedirect(route.query.redirect as string | undefined, "/");
    await router.push(target);
  } catch {
    // 全局拦截器已弹出错误提示，避免未捕获 Promise 报错
  } finally {
    loading.value = false;
  }
}

onUnmounted(() => {
  if (timer) clearInterval(timer);
});
</script>

<style lang="scss" scoped>
$primary: #3b3f9c;
$primary-hover: #303483;
$text-secondary: #475569;
$text-muted: #64748b;
$input-h: 44px;

.sms-login {
  width: 100%;

  :deep(.el-form-item) {
    margin-bottom: 18px;
  }

  &__code-row {
    display: flex;
    gap: 10px;
    width: 100%;
  }

  &__code-btn {
    flex-shrink: 0;
    width: 120px;
    height: $input-h !important;
    padding: 0;
    font-size: 13px;
    font-weight: 500;
    color: $primary;
    background: #fff;
    border-color: #dcdfe6;
    border-radius: 8px;
    transition:
      background-color 0.16s ease,
      border-color 0.16s ease;

    &:hover:not(:disabled) {
      color: $primary-hover;
      background: #f7f8fc;
      border-color: $primary;
    }

    &:disabled {
      color: #9ca3af;
      background: #f7f8fc;
      border-color: #edeff4;
    }
  }

  &__options {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: -2px 0 22px;
    font-size: 13px;
    color: $text-secondary;

    :deep(.el-checkbox) {
      height: auto;
    }
  }

  &__hint {
    font-size: 12px;
    color: $text-muted;
  }

  &__submit {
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
}

.dark .sms-login {
  &__code-btn {
    color: #a5a9ec;
    background: rgb(255 255 255 / 4%);
    border-color: rgb(139 144 224 / 28%);

    &:hover:not(:disabled) {
      color: #c7cbdf;
      background: rgb(139 144 224 / 10%);
      border-color: rgb(139 144 224 / 45%);
    }

    &:disabled {
      color: #64748b;
      background: rgb(255 255 255 / 4%);
      border-color: rgb(255 255 255 / 10%);
    }
  }

  &__hint {
    color: #64748b;
  }
}
</style>
