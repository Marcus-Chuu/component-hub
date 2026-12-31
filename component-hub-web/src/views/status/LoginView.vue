<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { isAxiosError } from 'axios'
import { IconBox, IconEye, IconEyeOff, IconLock, IconUser } from '@tabler/icons-vue'
import { authApi, type DepartmentItem } from '../../api/auth'
import { useUserStore } from '../../stores/user'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const registering = ref(false)
const loading = ref(false)
const error = ref('')
const success = ref('')
const departments = ref<DepartmentItem[]>([])
const departmentError = ref('')
const visible = reactive({ password: false, confirmPassword: false })
const form = reactive({ employeeNo: '', name: '', departmentId: undefined as number | undefined, password: '', confirmPassword: '' })
const passwords = computed(() => registering.value ? ['password', 'confirmPassword'] as const : ['password'] as const)

async function loadDepartments() {
  departmentError.value = ''
  try {
    departments.value = await authApi.departments()
    if (!departments.value.length) departmentError.value = '暂无可选部门，请联系管理员'
  } catch { departmentError.value = '部门加载失败' }
}

function switchMode() {
  registering.value = !registering.value
  error.value = success.value = user.notice = form.password = form.confirmPassword = ''
  visible.password = visible.confirmPassword = false
  if (registering.value && !departments.value.length) void loadDepartments()
}

/** 仅回到应用内已登记的页面，避免登录重定向环路。 */
async function enter() {
  const path = route.query.redirect
  if (typeof path === 'string' && /^\/(?![\/\\])/.test(path)) {
    const target = router.resolve(path)
    if (target.name && !['login', 'logout'].includes(String(target.name))) return router.replace(target.fullPath)
  }
  return router.replace('/components')
}

async function retry() {
  loading.value = true
  try {
    await user.restore()
    if (user.authenticated) await enter()
  } finally { loading.value = false }
}

async function submit() {
  if (loading.value) return
  error.value = user.notice = success.value = ''
  if (!form.employeeNo || !form.password) { error.value = '请输入工号和密码'; return }
  loading.value = true
  try {
    if (registering.value) {
      if (!form.name || !form.departmentId) { error.value = '请填写姓名并选择所属部门'; return }
      if (form.password !== form.confirmPassword) { error.value = '两次输入的密码不一致'; return }
      await authApi.register({ ...form, departmentId: form.departmentId })
      switchMode()
      success.value = '注册成功，请登录'
    } else {
      await user.login(form.employeeNo, form.password)
      await enter()
    }
  } catch (cause) {
    const response = isAxiosError(cause) ? cause.response : undefined
    error.value = response?.status === 401 && !registering.value
      ? '工号或密码错误' : response?.data?.message || '服务暂不可用，请稍后重试'
  } finally { loading.value = false }
}
</script>

<template>
  <main class="login-page">
    <section class="login-card" aria-labelledby="login-title">
      <div class="brand"><span class="brand-mark"><IconBox :size="23" /></span>组件中心</div>
      <h1 id="login-title">{{ user.restoreError ? '恢复登录' : registering ? '注册账号' : '账号登录' }}</h1>
      <p>{{ user.restoreError || (registering ? '注册后默认为普通用户，维护权限由管理员分配。' : '登录后查找、预览和管理团队组件') }}</p>
      <div v-if="user.restoreError" class="login-fields">
        <button class="primary-button" :disabled="loading" @click="retry">{{ loading ? '正在重试…' : '重试' }}</button>
        <button class="login-link" :disabled="loading" @click="user.logout()">重新登录</button>
      </div>
      <form v-else class="login-fields" autocomplete="off" @submit.prevent="submit" @input="error = user.notice = success = ''">
        <label>工号
          <span class="login-field"><IconUser :size="18" /><input v-model.trim="form.employeeNo" autocomplete="off" placeholder="请输入工号" /></span>
        </label>
        <template v-if="registering">
          <label>姓名<span class="login-field"><input v-model.trim="form.name" placeholder="请输入姓名" /></span></label>
          <label>所属部门<el-select v-model="form.departmentId" placeholder="请选择部门">
            <el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" />
          </el-select></label>
          <p v-if="departmentError" role="alert">{{ departmentError }} <button class="login-link" type="button" @click="loadDepartments">重试</button></p>
        </template>
        <div v-for="key in passwords" :key="key">
          <label :for="key">{{ key === 'password' ? '密码' : '确认密码' }}</label>
          <div class="login-field">
            <IconLock :size="18" />
            <input :id="key" v-model="form[key]" :type="visible[key] ? 'text' : 'password'" autocomplete="new-password"
              :placeholder="key === 'password' ? '请输入密码' : '请再次输入密码'" />
            <button type="button" :aria-label="(visible[key] ? '隐藏' : '显示') + (key === 'password' ? '密码' : '确认密码')" @click="visible[key] = !visible[key]">
              <IconEyeOff v-if="visible[key]" :size="18" /><IconEye v-else :size="18" />
            </button>
          </div>
        </div>
        <p v-if="error || user.notice" role="alert">{{ error || user.notice }}</p>
        <p v-if="success" role="status">{{ success }}</p>
        <button class="primary-button" :disabled="loading">{{ loading ? '提交中…' : registering ? '提交注册' : '登录' }}</button>
        <button type="button" class="login-link" :disabled="loading" @click="switchMode">{{ registering ? '已有账号？返回登录' : '没有账号？立即注册' }}</button>
      </form>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  min-height: 100dvh;
  display: grid;
  place-items: center;
  padding: 24px 16px;
  background-color: var(--surface-canvas);
  background-image: linear-gradient(#3855e809 1px, transparent 1px), linear-gradient(90deg, #3855e809 1px, transparent 1px);
  background-size: 32px 32px;
}
.login-card {
  width: min(100%, 412px);
  padding: 36px clamp(20px, 5vw, 40px) 30px;
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: 0 12px 40px #2235780c;
  text-align: center;
}
.brand { font-size: 19px; }
.brand-mark { width: 36px; height: 36px; border-radius: 10px; }
h1 { margin: 24px 0 4px; font-size: var(--size-title); color: var(--text-strong); }
p { color: var(--text-muted); font-size: var(--size-body); }
.login-fields { margin-top: 24px; display: grid; gap: 18px; text-align: left; }
label { font-size: var(--size-body); font-weight: 500; }
.login-field, :deep(.el-select__wrapper) { height: 44px; margin-top: 7px; border-radius: 8px; }
.login-field {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-inline: 12px;
  border: 1px solid var(--line-strong);
  color: var(--text-subtle);
}
.login-field:focus-within { border-color: var(--color-primary); box-shadow: 0 0 0 3px var(--color-primary-soft); }
input { flex: 1; width: 0; border: none; outline: 0; background: transparent; color: var(--text-strong); }
input::placeholder { color: var(--text-placeholder); }
.login-field button, .login-link { display: grid; place-items: center; cursor: pointer; border: none; background: transparent; padding: 0; }
.login-link { display: inline; color: var(--color-primary); font-size: var(--size-body); }
.primary-button { height: 44px; margin-top: 4px; border-radius: 8px; font-size: var(--size-reading); }
[role=alert] { color: var(--color-danger); }
[role=status] { color: var(--color-success); }
</style>
