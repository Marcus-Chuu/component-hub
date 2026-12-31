<script setup lang="ts">
import { computed, nextTick, reactive, ref } from 'vue'
import { isAxiosError } from 'axios'
import { IconEye, IconEyeOff, IconLock } from '@tabler/icons-vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '../../api/auth'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const user = useUserStore()
const saving = ref(false)
const error = ref('')
const formElement = ref<HTMLFormElement>()
const form = reactive({ currentPassword: '', password: '', confirmPassword: '' })
type Field = keyof typeof form
const fields = [
  { key: 'currentPassword', label: '当前密码', autocomplete: 'current-password', placeholder: '请输入当前密码' },
  { key: 'password', label: '新密码', autocomplete: 'new-password', placeholder: '请输入新密码' },
  { key: 'confirmPassword', label: '确认新密码', autocomplete: 'new-password', placeholder: '请再次输入新密码' },
] as const
const visible = reactive<Record<Field, boolean>>({ currentPassword: false, password: false, confirmPassword: false })
const touched = reactive({ ...visible })
const submitted = ref(false)
const serverErrors = reactive<Partial<Record<Field, string>>>({})
const serverFields: Partial<Record<string, Field>> = {
  PASSWORD_CURRENT: 'currentPassword', REGISTER_PASSWORD: 'confirmPassword', USER_PASSWORD: 'password',
}
const requiredChange = computed(() => Boolean(user.profile?.passwordChangeRequired))
const complete = computed(() => Object.values(form).every(value => value.trim().length > 0))

/** 与后端长度、编码和旧密码校验保持一致；输入过程中只展示已经离开过的字段错误。 */
const validation = computed<Record<Field, string>>(() => ({
  currentPassword: form.currentPassword.trim() ? '' : '请输入当前密码',
  password: !form.password.trim() ? '请输入新密码'
    : form.password.length < 8 || form.password.length > 64 ? '新密码需为 8～64 个字符'
    : new TextEncoder().encode(form.password).length > 72 ? '密码内容过长，请减少中文或特殊字符'
    : form.password === form.currentPassword ? '新密码不能与当前密码相同' : '',
  confirmPassword: !form.confirmPassword.trim() ? '请再次输入新密码'
    : form.password !== form.confirmPassword ? '两次输入的密码不一致' : '',
}))
const fieldErrors = computed(() => Object.fromEntries(fields.map(({ key }) =>
  [key, serverErrors[key] || (submitted.value || touched[key] ? validation.value[key] : '')],
)) as Record<Field, string>)

function edited(field: Field) {
  error.value = ''
  delete serverErrors[field]
  if (field === 'password') delete serverErrors.confirmPassword
  if (field === 'currentPassword') delete serverErrors.password
}

async function focusError() {
  await nextTick()
  formElement.value?.querySelector<HTMLInputElement>('[aria-invalid="true"]')?.focus()
}

/** 清除当前账号和表单内容后打开登录窗口，也用于强制改密时主动退出。 */
async function openLogin() {
  user.logout()
  for (const { key } of fields) form[key] = ''
  submitted.value = false
  await router.replace('/login')
}

async function submit() {
  if (saving.value) return
  error.value = ''
  submitted.value = true
  for (const { key } of fields) delete serverErrors[key]
  if (Object.values(validation.value).some(Boolean)) {
    await focusError()
    return
  }
  saving.value = true
  try {
    await authApi.changePassword({ ...form })
    ElMessage.success('密码已修改，请使用新密码重新登录')
    await openLogin()
  } catch (cause: unknown) {
    const response = isAxiosError<{ code?: string; message?: string }>(cause) ? cause.response?.data : undefined
    const field = serverFields[response?.code || '']
    if (field) serverErrors[field] = response?.message || '请检查输入内容'
    else error.value = response?.message || '密码修改失败，请稍后重试'
  }
  finally { saving.value = false }
  if (Object.values(serverErrors).some(Boolean)) await focusError()
}
</script>

<template>
  <section class="password-page" aria-labelledby="password-title">
    <div class="password-card">
      <header class="password-heading">
        <span class="password-icon" aria-hidden="true"><IconLock :size="22" /></span>
        <h1 id="password-title">{{ requiredChange ? '修改初始密码' : '修改密码' }}</h1>
        <p>修改密码后需要重新登录。</p>
      </header>
      <p v-if="requiredChange" class="password-notice">请先修改初始密码，完成后即可使用系统功能。</p>
      <form ref="formElement" novalidate :aria-busy="saving" @submit.prevent="submit">
        <div v-for="field in fields" :key="field.key" class="password-field">
          <label :for="field.key">{{ field.label }}</label>
          <div class="password-input" :class="{ 'has-error': fieldErrors[field.key] }">
            <input
              :id="field.key"
              v-model="form[field.key]"
              :name="field.key"
              :type="visible[field.key] ? 'text' : 'password'"
              :autocomplete="field.autocomplete"
              :placeholder="field.placeholder"
              :disabled="saving"
              :aria-invalid="Boolean(fieldErrors[field.key])"
              :aria-describedby="[field.key === 'password' ? 'password-hint' : '', fieldErrors[field.key] ? `${field.key}-error` : ''].filter(Boolean).join(' ') || undefined"
              required
              @input="edited(field.key)"
              @blur="touched[field.key] = true"
            />
            <button
              class="password-toggle" type="button" :disabled="saving"
              :aria-label="`${visible[field.key] ? '隐藏' : '显示'}${field.label}`"
              :aria-pressed="visible[field.key]" :aria-controls="field.key"
              @click="visible[field.key] = !visible[field.key]"
            ><component :is="visible[field.key] ? IconEyeOff : IconEye" :size="18" aria-hidden="true" /></button>
          </div>
          <p v-if="field.key === 'password'" id="password-hint" class="password-hint">8～64 个字符，不能与当前密码相同。</p>
          <p v-if="fieldErrors[field.key]" :id="`${field.key}-error`" class="password-error" role="alert">{{ fieldErrors[field.key] }}</p>
        </div>
        <p v-if="error" class="password-error password-form-error" role="alert">{{ error }}</p>
        <div class="password-actions">
          <button class="primary-button" type="submit" :disabled="saving || !complete">{{ saving ? '正在保存…' : '确认修改' }}</button>
          <button v-if="requiredChange" class="password-secondary" type="button" :disabled="saving" @click="openLogin">退出登录</button>
          <button v-else class="password-secondary" type="button" :disabled="saving" @click="router.replace('/')">取消</button>
        </div>
      </form>
    </div>
  </section>
</template>

<style scoped>
.password-page { width: min(calc(100% - 32px), 480px); margin: 48px auto; }
.password-card { padding: 28px; border: 1px solid var(--line); border-radius: var(--radius-md); background: var(--surface); box-shadow: var(--shadow-sm); }
.password-heading { text-align: center; }
.password-icon { width: 44px; height: 44px; display: inline-flex; align-items: center; justify-content: center; border-radius: 12px; color: var(--color-primary); background: var(--color-primary-soft); }
.password-heading h1 { margin-top: 12px; color: var(--text-strong); font-size: var(--size-title); line-height: 1.4; }
.password-heading p { margin-top: 8px; color: var(--text-muted); }
.password-notice { margin-top: 20px; padding: 10px 12px; border-radius: var(--radius-sm); color: var(--color-primary); background: var(--surface-blue); font-size: var(--size-caption); }
form { display: grid; gap: 22px; margin-top: 24px; }
.password-field label { display: block; margin-bottom: 8px; color: var(--text-strong); font-weight: 500; }
.password-input { display: flex; border: 1px solid var(--line-strong); border-radius: var(--radius-sm); transition: border-color .15s; }
.password-input:focus-within { border-color: var(--color-primary); outline: 3px solid var(--color-primary-soft); }
.password-input.has-error { border-color: var(--color-danger); }
.password-input input { width: 100%; min-width: 0; min-height: 44px; padding: 10px 12px; border: 0; border-radius: inherit; outline: none; background: transparent; color: var(--text-main); }
.password-input input::placeholder { color: var(--text-muted); }
.password-input:has(input:disabled) { background: var(--surface-subtle); }
.password-toggle { width: 44px; flex-shrink: 0; display: inline-flex; align-items: center; justify-content: center; border: 0; border-radius: 6px; background: transparent; color: var(--text-muted); cursor: pointer; }
.password-toggle:hover:not(:disabled) { color: var(--color-primary); background: var(--surface-blue); }
.password-hint, .password-error { margin-top: 6px; font-size: var(--size-caption); line-height: 1.6; }
.password-hint { color: var(--text-muted); }
.password-error { color: var(--color-danger); }
.password-form-error { margin: 0; padding: 10px 12px; border-radius: var(--radius-sm); background: var(--color-danger-soft); }
.password-actions { display: grid; gap: 10px; }
.password-actions > button { min-height: 44px; }
.password-secondary { border: 0; border-radius: var(--radius-sm); background: transparent; color: var(--text-muted); cursor: pointer; }
.password-secondary:hover:not(:disabled) { color: var(--text-main); background: var(--surface-subtle); }
button:focus-visible { outline: 2px solid var(--color-primary); outline-offset: 3px; }
button:disabled { cursor: not-allowed; }
@media (max-width: 520px) {
  .password-page { margin-block: 24px; }
  .password-card { padding: 24px 20px; }
}
@media (prefers-reduced-motion: reduce) { .password-input { transition: none; } }
</style>
