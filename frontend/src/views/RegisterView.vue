<script setup lang="ts">
import { reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { registerAccount } from '../session'

const router = useRouter()
const form = reactive({
  displayName: '',
  username: '',
  department: '',
  password: '',
  confirmPassword: '',
})
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  if (form.password !== form.confirmPassword) {
    error.value = '两次输入的密码不一致'
    return
  }
  loading.value = true
  try {
    await registerAccount({
      displayName: form.displayName.trim(),
      username: form.username.trim(),
      department: form.department.trim() || undefined,
      password: form.password,
    })
    await router.replace('/')
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '注册失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="auth-page">
    <section class="auth-card">
      <RouterLink to="/login" class="auth-logo">
        <span class="brand-mark">AR</span>
        <span>校园活动资源</span>
      </RouterLink>

      <h1>注册账号</h1>
      <form class="login-form" @submit.prevent="submit">
        <div class="field">
          <label for="displayName">姓名</label>
          <input id="displayName" v-model="form.displayName" autocomplete="name" />
        </div>
        <div class="field">
          <label for="registerUsername">账号</label>
          <input
            id="registerUsername"
            v-model="form.username"
            autocomplete="username"
            placeholder="4-32 位字母、数字或 ._-"
          />
        </div>
        <div class="field">
          <label for="department">院系或部门</label>
          <input id="department" v-model="form.department" />
        </div>
        <div class="field">
          <label for="registerPassword">密码</label>
          <input
            id="registerPassword"
            v-model="form.password"
            type="password"
            autocomplete="new-password"
            placeholder="至少 8 位"
          />
        </div>
        <div class="field">
          <label for="confirmPassword">确认密码</label>
          <input
            id="confirmPassword"
            v-model="form.confirmPassword"
            type="password"
            autocomplete="new-password"
          />
        </div>
        <div v-if="error" class="alert error">{{ error }}</div>
        <button class="button login-submit" :disabled="loading">
          {{ loading ? '注册中…' : '注册并登录' }}
        </button>
      </form>

      <p class="auth-switch">
        已有账号？
        <RouterLink to="/login">登录</RouterLink>
      </p>
    </section>
  </main>
</template>
