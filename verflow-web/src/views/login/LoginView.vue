<script setup lang="ts">
import { Lock, User, View, Hide } from '@element-plus/icons-vue'
import type { FormInstance, FormRules } from 'element-plus'
import { reactive, ref } from 'vue'
import { isAxiosError } from 'axios'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

/**
 * 多账号登录页：输入用户名与密码，由服务端按用户表校验。
 *
 * @author laosuye
 */
const router = useRouter()
const authStore = useAuthStore()

/** Element Plus 表单实例，用于触发表单校验。 */
const formRef = ref<FormInstance>()

/** 登录请求进行中的状态，防止用户重复提交。 */
const loading = ref(false)

/** 后端密码校验失败时展示的统一提示。 */
const errorMessage = ref('')

/** 控制密码输入框的明文/密文显示。 */
const passwordVisible = ref(false)

/** 登录表单数据；密码仅用于本次请求，不写入浏览器存储。 */
const form = reactive({ username: '', password: '' })

const rules: FormRules<typeof form> = {
  username: [{ required: true, message: '请输入登录账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }],
}

/** 校验表单并提交用户名与密码，成功后进入首页看板。 */
async function submit(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await authStore.login(form.username, form.password)
    await router.replace({ name: 'dashboard' })
  } catch (error) {
    errorMessage.value = isAxiosError(error) && error.response?.status === 401
      ? '用户名或密码错误，请重新输入'
      : '登录服务暂不可用，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="login-page">
    <section class="login-panel" aria-labelledby="login-title">
      <div class="login-brand">
        <span class="brand-mark">VF</span>
        <div>
          <p>VERFLOW</p>
          <h1 id="login-title">进入发布平台</h1>
        </div>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
        <el-form-item label="登录账号" prop="username">
          <el-input
            v-model="form.username"
            placeholder="请输入登录账号"
            size="large"
            autocomplete="username"
            @keyup.enter="submit"
          >
            <template #prefix>
              <el-icon><User /></el-icon>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item label="登录密码" prop="password" :error="errorMessage">
          <el-input
            v-model="form.password"
            :type="passwordVisible ? 'text' : 'password'"
            placeholder="请输入访问密码"
            size="large"
            autocomplete="off"
            @keyup.enter="submit"
          >
            <template #prefix>
              <el-icon><Lock /></el-icon>
            </template>
            <template #suffix>
              <el-button
                :icon="passwordVisible ? Hide : View"
                text
                aria-label="切换密码可见状态"
                @click="passwordVisible = !passwordVisible"
              />
            </template>
          </el-input>
        </el-form-item>
        <el-button class="login-button" type="primary" size="large" :loading="loading" @click="submit">
          进入系统
        </el-button>
      </el-form>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  display: grid;
  min-height: 100vh;
  place-items: center;
  padding: 24px;
  background: #f5f7fb;
}

.login-panel {
  width: min(100%, 400px);
  padding: 36px;
  border: 1px solid #e9edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 12px 32px rgb(27 39 58 / 8%);
  transform: translateY(-32px);
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 32px;
}

.brand-mark {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  border-radius: 8px;
  color: #ffffff;
  background: #2563eb;
  font-size: 15px;
  font-weight: 700;
}

.login-brand p,
.login-brand h1 {
  margin: 0;
}

.login-brand p {
  color: #3b82f6;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 1px;
}

.login-brand h1 {
  margin-top: 4px;
  color: #172033;
  font-size: 22px;
}

.login-button {
  width: 100%;
  margin-top: 8px;
}
</style>
