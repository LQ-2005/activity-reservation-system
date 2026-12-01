<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
</script>

<template>
  <div class="shell">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark">AR</span>
        <div>
          <strong>活动资源协同</strong>
          <small>Assignment III 开发骨架</small>
        </div>
      </div>

      <nav>
        <RouterLink to="/activities">活动与确认</RouterLink>
        <RouterLink to="/approvals">审批工作区</RouterLink>
        <RouterLink to="/agent">Agent 草稿</RouterLink>
        <a href="http://localhost:8080/swagger-ui.html" target="_blank">API 文档</a>
      </nav>

      <p class="sidebar-note">
        当前数据来自 Mock 校园资源，仅用于验证设计边界。
      </p>
    </aside>

    <main>
      <RouterView />
    </main>
  </div>
</template>

