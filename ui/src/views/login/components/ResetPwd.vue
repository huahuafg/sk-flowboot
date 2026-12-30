<template>
  <div class="reset-pwd">
    <div class="reset-pwd__heading">
      <h2 class="reset-pwd__title">{{ t("login.resetPassword") }}</h2>
      <p class="reset-pwd__desc">输入您的系统用户名，发起密码重置申请</p>
    </div>

    <el-form ref="formRef" :model="model" :rules="rules" size="large">
      <el-form-item prop="username">
        <el-input
          v-model.trim="model.username"
          :placeholder="t('login.username')"
          autocomplete="username"
          @keyup.enter="submit"
        >
          <template #prefix>
            <el-icon><User /></el-icon>
          </template>
        </el-input>
      </el-form-item>

      <el-button type="primary" size="large" class="reset-pwd__submit" @click="submit">
        {{ t("login.resetPassword") }}
      </el-button>
    </el-form>

    <div class="reset-pwd__footer">
      <span>{{ t("login.thinkOfPasswd") }}</span>
      <a class="reset-pwd__link" @click="toLogin">{{ t("login.login") }}</a>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useI18n } from "vue-i18n";
import { User } from "@element-plus/icons-vue";
import type { FormInstance } from "element-plus";

const { t } = useI18n();

const emit = defineEmits<{ (e: "update:modelValue", mode: "login"): void }>();
const toLogin = () => emit("update:modelValue", "login");

const model = ref({
  username: "",
});

const rules = computed(() => ({
  username: [
    {
      required: true,
      trigger: "blur",
      message: t("login.message.username.required"),
    },
  ],
}));

const formRef = ref<FormInstance>();

const submit = async () => {
  const valid = await formRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;
  ElMessage.info("密码自助重置功能开发中，请联系管理员协助重置");
};
</script>

<style lang="scss" scoped>
$primary: #3b3f9c;
$primary-hover: #303483;
$text-primary: #111827;
$text-muted: #6b7280;

.reset-pwd {
  width: 100%;

  &__heading {
    margin-bottom: 24px;
  }

  &__title {
    margin: 0 0 8px;
    font-size: 26px;
    font-weight: 700;
    line-height: 1.2;
    color: $text-primary;
  }

  &__desc {
    margin: 0;
    font-size: 13px;
    color: $text-muted;
  }

  &__submit {
    width: 100%;
    height: 46px !important;
    margin-top: 4px;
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

  &__footer {
    display: flex;
    gap: 8px;
    align-items: center;
    justify-content: center;
    margin-top: 22px;
    font-size: 13px;
    color: $text-muted;
  }

  &__link {
    font-weight: 500;
    color: $primary;
    cursor: pointer;

    &:hover {
      opacity: 0.8;
    }
  }
}

.dark .reset-pwd {
  &__title {
    color: #f1f5f9;
  }

  &__link {
    color: #a5a9ec;
  }
}
</style>
