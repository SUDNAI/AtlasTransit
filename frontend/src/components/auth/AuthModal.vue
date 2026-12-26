<script setup lang="ts">
import { X } from 'lucide-vue-next'
import { reactive, ref, watch } from 'vue'
import { useAuthStore } from '../../stores/auth'
import { useWorkspaceStore } from '../../stores/workspace'

const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()

const formError = ref('')
const loginForm = reactive({
  account: '',
  password: '',
})
const registerForm = reactive({
  username: '',
  email: '',
  password: '',
})

watch(
  () => authStore.modalOpen,
  (open) => {
    if (open) {
      formError.value = ''
    }
  },
)

function fillDemoAccount(): void {
  authStore.modalTab = 'login'
  loginForm.account = 'port_analyst'
  loginForm.password = 'Password123!'
  formError.value = ''
}

async function handleSubmit(): Promise<void> {
  formError.value = ''
  try {
    if (authStore.modalTab === 'login') {
      if (!loginForm.account.trim() || !loginForm.password) {
        formError.value = '请输入用户名或邮箱及密码'
        return
      }
      await authStore.login({
        account: loginForm.account.trim(),
        password: loginForm.password,
      })
    } else {
      if (registerForm.username.trim().length < 3) {
        formError.value = '用户名至少需要 3 个字符'
        return
      }
      if (registerForm.password.length < 8) {
        formError.value = '密码长度至少为 8 位'
        return
      }
      await authStore.register({
        username: registerForm.username.trim(),
        email: registerForm.email.trim(),
        password: registerForm.password,
      })
    }
    await workspaceStore.loadAll()
  } catch (err) {
    formError.value = authStore.formatError(err)
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="authStore.modalOpen" class="modal-backdrop" @click.self="authStore.closeModal">
      <div class="modal-panel panel" role="dialog" aria-modal="true" aria-labelledby="auth-modal-title">
        <div class="modal-head">
          <h2 id="auth-modal-title">工作台身份认证</h2>
          <button type="button" class="btn btn-icon btn-sm" aria-label="关闭弹窗" @click="authStore.closeModal">
            <X :size="15" />
          </button>
        </div>

        <div class="tab-bar" role="tablist">
          <button
            type="button"
            role="tab"
            :aria-selected="authStore.modalTab === 'login'"
            class="tab-btn"
            :class="{ active: authStore.modalTab === 'login' }"
            @click="authStore.modalTab = 'login'; formError = ''"
          >
            账号登录
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="authStore.modalTab === 'register'"
            class="tab-btn"
            :class="{ active: authStore.modalTab === 'register' }"
            @click="authStore.modalTab = 'register'; formError = ''"
          >
            注册新账号
          </button>
        </div>

        <form class="auth-form" @submit.prevent="handleSubmit">
          <template v-if="authStore.modalTab === 'login'">
            <label class="field-label">
              <span>用户名或邮箱</span>
              <input
                v-model="loginForm.account"
                type="text"
                class="field-input"
                placeholder="port_analyst 或 analyst@atlastransit.dev"
                autocomplete="username"
              />
            </label>
            <label class="field-label">
              <span>密码</span>
              <input
                v-model="loginForm.password"
                type="password"
                class="field-input"
                placeholder="输入登录密码"
                autocomplete="current-password"
              />
            </label>
          </template>

          <template v-else>
            <label class="field-label">
              <span>用户名（3–32 位字母/数字/下划线）</span>
              <input
                v-model="registerForm.username"
                type="text"
                class="field-input"
                placeholder="如 harbor_ops"
                autocomplete="username"
              />
            </label>
            <label class="field-label">
              <span>邮箱</span>
              <input
                v-model="registerForm.email"
                type="email"
                class="field-input"
                placeholder="ops@atlastransit.dev"
                autocomplete="email"
              />
            </label>
            <label class="field-label">
              <span>密码（8–64 位）</span>
              <input
                v-model="registerForm.password"
                type="password"
                class="field-input"
                placeholder="至少 8 位字符"
                autocomplete="new-password"
              />
            </label>
          </template>

          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>

          <div v-if="authStore.apiMode === 'mock' && authStore.modalTab === 'login'" class="demo-hint">
            <span>Mock 演示账号：<code class="mono">port_analyst</code> / <code class="mono">Password123!</code></span>
            <button type="button" class="link-btn" @click="fillDemoAccount">一键填入</button>
          </div>

          <div class="form-actions">
            <button type="button" class="btn" @click="authStore.closeModal">取消</button>
            <button type="submit" class="btn btn-primary" :disabled="authStore.loading">
              {{ authStore.loading ? '提交中...' : authStore.modalTab === 'login' ? '登录并进入工作台' : '注册并登录' }}
            </button>
          </div>
        </form>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.modal-backdrop {
  position: fixed;
  inset: 0;
  background: rgba(15, 35, 52, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
  z-index: 100;
}

.modal-panel {
  width: 100%;
  max-width: 420px;
  padding: 18px 20px;
  box-shadow: var(--shadow-floating);
}

.modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.modal-head h2 {
  font-size: 16px;
  font-weight: 600;
}

.tab-bar {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px;
  background: var(--surface-subtle);
  padding: 3px;
  border-radius: var(--radius-sm);
  margin-bottom: 16px;
}

.tab-btn {
  height: 30px;
  border: none;
  border-radius: 3px;
  background: transparent;
  color: var(--ink-secondary);
  font-size: 13px;
  font-weight: 500;
}

.tab-btn.active {
  background: var(--surface-panel);
  color: var(--ink-primary);
  box-shadow: 0 1px 2px rgba(15, 35, 52, 0.08);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.field-label {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ink-secondary);
}

.form-error {
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  background: var(--status-danger-bg);
  border: 1px solid #F0BABA;
  color: var(--status-danger);
  font-size: 12.5px;
}

.demo-hint {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  background: var(--surface-subtle);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-sm);
  font-size: 12px;
  color: var(--ink-secondary);
}

.link-btn {
  border: none;
  background: transparent;
  color: var(--accent-primary);
  font-weight: 600;
  font-size: 12px;
  padding: 0;
}

.link-btn:hover {
  text-decoration: underline;
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 4px;
}
</style>
