<script setup lang="ts">
import { Bookmark, LogOut, Pentagon, RefreshCw, ShieldCheck } from 'lucide-vue-next'
import { onMounted, reactive, ref } from 'vue'
import AsyncJobsPanel from '../components/workspace/AsyncJobsPanel.vue'
import BookmarksPanel from '../components/workspace/BookmarksPanel.vue'
import GeofencesPanel from '../components/workspace/GeofencesPanel.vue'
import { useAuthStore } from '../stores/auth'
import { useWorkspaceStore } from '../stores/workspace'

const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()

const rightTab = ref<'geofences' | 'bookmarks'>('geofences')
const inlineTab = ref<'login' | 'register'>('login')
const inlineError = ref('')

const loginForm = reactive({ account: '', password: '' })
const registerForm = reactive({ username: '', email: '', password: '' })

async function quickDemoLogin(): Promise<void> {
  inlineError.value = ''
  try {
    await authStore.login({ account: 'port_analyst', password: 'Password123!' })
    await workspaceStore.loadAll()
  } catch (err) {
    inlineError.value = authStore.formatError(err)
  }
}

async function handleInlineAuth(): Promise<void> {
  inlineError.value = ''
  try {
    if (inlineTab.value === 'login') {
      await authStore.login({
        account: loginForm.account.trim(),
        password: loginForm.password,
      })
    } else {
      await authStore.register({
        username: registerForm.username.trim(),
        email: registerForm.email.trim(),
        password: registerForm.password,
      })
    }
    await workspaceStore.loadAll()
  } catch (err) {
    inlineError.value = authStore.formatError(err)
  }
}

async function handleLogout(): Promise<void> {
  await authStore.logout()
  workspaceStore.clearAll()
}

onMounted(() => {
  if (authStore.isAuthenticated) {
    void workspaceStore.loadAll()
  }
})
</script>

<template>
  <div class="workspace-page">
    <!-- Guest Sign-In Gate -->
    <section v-if="!authStore.isAuthenticated" class="guest-gate">
      <div class="panel gate-panel">
        <div class="gate-info">
          <div class="gate-badge">
            <ShieldCheck :size="16" />
            <span>JWT 会话鉴权 · 个人空间隔离</span>
          </div>
          <h1>登录个人分析工作台</h1>
          <p class="gate-desc">
            登录后可保存自定义监测区域、收藏重点船只与回放视角，并提交和实时查看后台分析与数据导出任务。
          </p>
          <ul class="capability-list">
            <li>自定义监测区域管理（保存后可直接统计区域内船只与陆路拥堵）</li>
            <li>后台任务实时进度跟踪（支持导出 CSV / GeoJSON 表格与矢量文件）</li>
            <li>回放视角书签一键还原（港口、时段、采样间隔与聚焦目标）</li>
          </ul>
          <div v-if="authStore.apiMode === 'mock'" class="demo-box">
            <div>
              <strong>Mock 演示分析师账号</strong>
              <p class="mono">port_analyst / Password123!</p>
            </div>
            <button type="button" class="btn btn-primary btn-sm" @click="quickDemoLogin">
              一键登录体验
            </button>
          </div>
        </div>

        <div class="gate-form-col">
          <div class="tab-bar" role="tablist">
            <button
              type="button"
              class="tab-btn"
              :class="{ active: inlineTab === 'login' }"
              @click="inlineTab = 'login'; inlineError = ''"
            >
              登录
            </button>
            <button
              type="button"
              class="tab-btn"
              :class="{ active: inlineTab === 'register' }"
              @click="inlineTab = 'register'; inlineError = ''"
            >
              注册
            </button>
          </div>

          <form class="gate-form" @submit.prevent="handleInlineAuth">
            <template v-if="inlineTab === 'login'">
              <label class="field-col">
                <span>用户名或邮箱</span>
                <input v-model="loginForm.account" type="text" class="field-input" placeholder="port_analyst" />
              </label>
              <label class="field-col">
                <span>密码</span>
                <input v-model="loginForm.password" type="password" class="field-input" placeholder="••••••••" />
              </label>
            </template>
            <template v-else>
              <label class="field-col">
                <span>用户名</span>
                <input v-model="registerForm.username" type="text" class="field-input" placeholder="harbor_analyst" />
              </label>
              <label class="field-col">
                <span>邮箱</span>
                <input v-model="registerForm.email" type="email" class="field-input" placeholder="analyst@atlastransit.dev" />
              </label>
              <label class="field-col">
                <span>密码（≥8位）</span>
                <input v-model="registerForm.password" type="password" class="field-input" placeholder="至少 8 位" />
              </label>
            </template>

            <p v-if="inlineError" class="error-text" role="alert">{{ inlineError }}</p>

            <button type="submit" class="btn btn-primary" :disabled="authStore.loading">
              {{ authStore.loading ? '认证中...' : inlineTab === 'login' ? '登录工作台' : '注册并进入' }}
            </button>
          </form>
        </div>
      </div>
    </section>

    <!-- Authenticated Workspace -->
    <template v-else>
      <header class="ws-header">
        <div>
          <h1>异步任务与个人工作台</h1>
          <p class="ws-sub">
            当前账号：<strong class="mono">{{ authStore.user?.username }}</strong>（{{ authStore.user?.email }} · {{ authStore.user?.role }}）
          </p>
        </div>
        <div class="ws-actions">
          <button type="button" class="btn btn-sm" @click="workspaceStore.loadAll()">
            <RefreshCw :size="13" />
            <span>刷新全部状态</span>
          </button>
          <button type="button" class="btn btn-sm" @click="handleLogout">
            <LogOut :size="13" />
            <span>退出登录</span>
          </button>
        </div>
      </header>

      <div class="ws-grid">
        <AsyncJobsPanel />

        <section class="panel right-panel">
          <div class="right-tabs" role="tablist">
            <button
              type="button"
              class="r-tab"
              :class="{ active: rightTab === 'geofences' }"
              @click="rightTab = 'geofences'"
            >
              <Pentagon :size="14" />
              <span>电子围栏 ({{ workspaceStore.geofences.length }})</span>
            </button>
            <button
              type="button"
              class="r-tab"
              :class="{ active: rightTab === 'bookmarks' }"
              @click="rightTab = 'bookmarks'"
            >
              <Bookmark :size="14" />
              <span>回放书签 ({{ workspaceStore.bookmarks.length }})</span>
            </button>
          </div>

          <GeofencesPanel v-if="rightTab === 'geofences'" />
          <BookmarksPanel v-else />
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.workspace-page {
  max-width: 1440px;
  width: 100%;
  margin: 0 auto;
  padding: 20px 24px 36px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.guest-gate {
  display: flex;
  justify-content: center;
  padding-top: 24px;
}

.gate-panel {
  width: 100%;
  max-width: 920px;
  display: grid;
  grid-template-columns: 1.25fr 1fr;
  overflow: hidden;
}

.gate-info {
  padding: 28px 28px;
  border-right: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.gate-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--accent-primary);
  font-size: 12.5px;
  font-weight: 600;
}

.gate-info h1 {
  font-size: 21px;
  font-weight: 700;
  color: var(--ink-primary);
}

.gate-desc {
  font-size: 13.5px;
  color: var(--ink-secondary);
  line-height: 1.6;
}

.capability-list {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: var(--ink-secondary);
}

.demo-box {
  margin-top: auto;
  padding: 12px 14px;
  background: var(--surface-subtle);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-sm);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.demo-box strong {
  font-size: 12.5px;
  color: var(--ink-primary);
}

.demo-box p {
  font-size: 12px;
  color: var(--ink-secondary);
  margin-top: 2px;
}

.gate-form-col {
  padding: 28px 24px;
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.tab-bar {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px;
  background: var(--surface-subtle);
  padding: 3px;
  border-radius: var(--radius-sm);
}

.tab-btn {
  height: 30px;
  border: none;
  border-radius: 3px;
  background: transparent;
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-secondary);
}

.tab-btn.active {
  background: var(--surface-panel);
  color: var(--ink-primary);
  box-shadow: 0 1px 2px rgba(15, 35, 52, 0.08);
}

.gate-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.field-col {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ink-secondary);
}

.error-text {
  padding: 8px 10px;
  background: var(--status-danger-bg);
  border: 1px solid #F0BABA;
  border-radius: var(--radius-sm);
  color: var(--status-danger);
  font-size: 12.5px;
}

.ws-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.ws-header h1 {
  font-size: 20px;
  font-weight: 700;
  color: var(--ink-primary);
}

.ws-sub {
  margin-top: 3px;
  font-size: 13px;
  color: var(--ink-secondary);
}

.ws-actions {
  display: flex;
  gap: 8px;
}

.ws-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.right-panel {
  overflow: hidden;
}

.right-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  border-bottom: 1px solid var(--border-hairline);
}

.r-tab {
  height: 44px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: var(--surface-subtle);
  color: var(--ink-secondary);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}

.r-tab:last-child {
  border-right: none;
}

.r-tab.active {
  background: var(--surface-panel);
  color: var(--accent-primary);
  box-shadow: inset 0 -2px 0 var(--accent-primary);
}

@media (max-width: 980px) {
  .gate-panel {
    grid-template-columns: 1fr;
  }
  .gate-info {
    border-right: none;
    border-bottom: 1px solid var(--border-hairline);
  }
  .ws-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .workspace-page {
    padding: 14px 12px 28px;
  }
}
</style>
