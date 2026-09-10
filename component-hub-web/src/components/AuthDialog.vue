<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { IconLock, IconX } from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import { authApi, type DepartmentItem } from '../api/auth'
import { useUserStore } from '../stores/user'

const props = defineProps<{ initialMode?: 'login' | 'register' }>()
const emit = defineEmits<{ close: []; success: [] }>()
const user = useUserStore()
const mode = ref<'login' | 'register'>(props.initialMode ?? 'login')
const loading = ref(false)
const departments = ref<DepartmentItem[]>([])
const form = reactive({ employeeNo: 'FE0001', name: '', departmentId: undefined as number | undefined, password: 'ComponentHub#Dev2026', confirmPassword: '' })

async function submit() {
  loading.value = true
  try {
    if (mode.value === 'login') await user.login(form.employeeNo, form.password)
    else {
      if (!form.departmentId || form.password !== form.confirmPassword) throw new Error('请完整填写注册信息，并确认两次密码一致')
      await authApi.register({ employeeNo: form.employeeNo, name: form.name, departmentId: form.departmentId, password: form.password, confirmPassword: form.confirmPassword })
      ElMessage.success('注册成功，请登录'); mode.value = 'login'; return
    }
    ElMessage.success('登录成功'); emit('success')
  } catch (error: any) { ElMessage.error(error.response?.data?.message || error.message || '操作失败') }
  finally { loading.value = false }
}

onMounted(async () => { departments.value = await authApi.departments().catch(() => []) })
</script>

<template>
  <div class="auth-backdrop" @mousedown.self="emit('close')">
    <section class="auth-dialog" role="dialog" aria-modal="true">
      <button class="icon-close" type="button" @click="emit('close')"><IconX :size="19" /></button>
      <span class="auth-eyebrow"><IconLock :size="15" />安全访问</span>
      <h2>{{ mode === 'login' ? '账号登录' : '注册账号' }}</h2>
      <p>{{ mode === 'login' ? '登录后可维护授权范围内的组件资产。' : '注册账号默认为普通用户，维护权限由管理员授权。' }}</p>
      <form @submit.prevent="submit">
        <label v-if="mode === 'register'">所属部门<el-select v-model="form.departmentId" placeholder="请选择部门"><el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
        <label v-if="mode === 'register'">姓名<input v-model="form.name" placeholder="请输入姓名" /></label>
        <label>工号<input v-model="form.employeeNo" autocomplete="username" placeholder="请输入工号" /></label>
        <label>密码<input v-model="form.password" type="password" autocomplete="current-password" placeholder="请输入密码" /></label>
        <label v-if="mode === 'register'">确认密码<input v-model="form.confirmPassword" type="password" placeholder="请再次输入密码" /></label>
        <button class="primary-button auth-submit" :disabled="loading">{{ loading ? '提交中…' : mode === 'login' ? '登录' : '提交注册' }}</button>
      </form>
      <button class="auth-switch" type="button" @click="mode = mode === 'login' ? 'register' : 'login'">{{ mode === 'login' ? '没有账号？立即注册' : '已有账号？返回登录' }}</button>
    </section>
  </div>
</template>
