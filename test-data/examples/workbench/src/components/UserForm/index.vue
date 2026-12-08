<script setup lang="ts">
import { reactive, watch } from 'vue'
import { ElButton, ElForm, ElFormItem, ElInput, ElOption, ElSelect } from 'element-plus'
import type { UserInput } from '@/types/user'

const props = withDefaults(defineProps<{ initialValue?: Partial<UserInput>; submitting?: boolean }>(), { initialValue: () => ({}), submitting: false })
const emit = defineEmits<{ submit: [user: UserInput]; cancel: [] }>()
const defaults: UserInput = { name: '', email: '', department: '前端平台部', role: '普通成员', status: 'pending' }
const form = reactive<UserInput>({ ...defaults, ...props.initialValue })
const errors = reactive({ name: '', email: '', department: '' })
function clearErrors() { Object.assign(errors, { name: '', email: '', department: '' }) }
watch(() => props.initialValue, (value) => { Object.assign(form, defaults, value); clearErrors() }, { deep: true })
watch(() => form.name, () => { errors.name = '' })
watch(() => form.email, () => { errors.email = '' })
watch(() => form.department, () => { errors.department = '' })
async function validate() {
  errors.name = form.name.trim() ? '' : '请输入姓名'
  errors.email = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) ? '' : '请输入有效邮箱'
  errors.department = form.department ? '' : '请选择部门'
  return !Object.values(errors).some(Boolean)
}
function reset() { Object.assign(form, defaults, props.initialValue); clearErrors() }
async function submit() { if (!props.submitting && await validate()) emit('submit', { ...form, name: form.name.trim(), email: form.email.trim() }) }
defineExpose({ validate, reset })
</script>

<template>
  <ElForm :model="form" label-position="top" class="user-form" :disabled="submitting" @submit.prevent="submit">
    <ElFormItem label="姓名" prop="name" required :error="errors.name"><ElInput v-model="form.name" placeholder="例如：陈晨" maxlength="40" /></ElFormItem>
    <ElFormItem label="邮箱" prop="email" required :error="errors.email"><ElInput v-model="form.email" placeholder="name@example.com" /></ElFormItem>
    <ElFormItem label="部门" prop="department" required :error="errors.department"><ElSelect v-model="form.department"><ElOption v-for="department in ['前端平台部', '数据平台部', '业务平台部']" :key="department" :label="department" :value="department" /></ElSelect></ElFormItem>
    <ElFormItem label="角色"><ElSelect v-model="form.role"><ElOption v-for="role in ['普通成员', '维护者', '管理员']" :key="role" :label="role" :value="role" /></ElSelect></ElFormItem>
    <ElFormItem label="状态"><ElSelect v-model="form.status"><ElOption label="待审核" value="pending" /><ElOption label="已启用" value="active" /><ElOption label="已停用" value="disabled" /></ElSelect></ElFormItem>
    <slot name="help"><p class="help">仅在当前页面内存中创建虚构成员，刷新页面后恢复。</p></slot>
    <div class="form-actions"><ElButton @click="emit('cancel')">取消</ElButton><ElButton type="primary" native-type="submit" :loading="submitting">保存成员</ElButton></div>
  </ElForm>
</template>

<style scoped>
.user-form { max-width: 480px; padding: 22px; border: 1px solid #e1e6ef; border-radius: 12px; background: white; }
.el-select { width: 100%; }
.help { color: #7d8b9f; font-size: 12px; line-height: 1.7; }
.form-actions { display: flex; justify-content: flex-end; margin-top: 18px; }
</style>
