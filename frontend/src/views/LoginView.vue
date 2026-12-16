<script setup lang="ts">
import { reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { loginWithPassword } from '../session'

const router = useRouter()
const route = useRoute()
const form = reactive({ username: '', password: '' })
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  loading.value = true
  try {
    await loginWithPassword(form.username.trim(), form.password)
    const redirect = typeof route.query.redirect === 'string'
      && route.query.redirect.startsWith('/')
      ? route.query.redirect
      : '/'
    await router.replace(redirect)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '登录失败'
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

      <h1>登录</h1>
      <form class="login-form" @submit.prevent="submit">
        <div class="field">
          <label for="username">账号</label>
          <input id="username" v-model="form.username" autocomplete="username" autofocus />
        </div>
        <div class="field">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="form.password"
            type="password"
            autocomplete="current-password"
          />
        </div>
        <div v-if="error" class="alert error">{{ error }}</div>
        <button class="button login-submit" :disabled="loading">
          {{ loading ? '登录中…' : '登录' }}
        </button>
      </form>

      <p class="auth-switch">
        还没有账号？
        <RouterLink to="/register">注册</RouterLink>
      </p>
    </section>
  </main>
</template>
