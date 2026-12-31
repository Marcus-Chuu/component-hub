import { ref, watchEffect } from 'vue'

const themeKey = 'component-hub-theme'
export const dark = ref(localStorage.getItem(themeKey) === 'dark')

watchEffect(() => document.documentElement.classList.toggle('dark', dark.value))

export function toggleTheme() {
  dark.value = !dark.value
  localStorage.setItem(themeKey, dark.value ? 'dark' : 'light')
}
