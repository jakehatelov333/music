<script setup lang="ts">
import { nextTick, ref, shallowRef, type Component } from 'vue'

// Keep the conversation renderer and its subscriptions out of the initial page.
// Once opened, retain the widget so closing it preserves the current dialogue.
const widgetComponent = shallowRef<Component | null>(null)
const widget = ref<{ open: () => Promise<void> } | null>(null)
const loading = ref(false)
const loadError = ref('')

const open = async () => {
  if (loading.value) return
  loading.value = true
  loadError.value = ''
  try {
    const module = await import('./AiWidget.vue')
    widgetComponent.value = module.default
    await nextTick()
    await widget.value?.open()
  } catch {
    widgetComponent.value = null
    loadError.value = 'AI 助手加载失败，请点击重试'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <component v-if="widgetComponent" :is="widgetComponent" ref="widget" />
  <template v-else>
    <button
      aria-label="打开 AI 助手"
      :aria-busy="loading"
      :disabled="loading"
      :title="loadError || (loading ? '正在加载 AI 助手' : '打开 AI 助手')"
      class="fixed right-4 bottom-24 z-40 rounded-full w-12 h-12 bg-primary text-white shadow-lg flex items-center justify-center hover:opacity-90 disabled:opacity-60"
      @click="open"
    >
      <icon-tabler:loader-2 v-if="loading" class="animate-spin" />
      <icon-tabler:message-2 v-else />
    </button>
    <p v-if="loadError" role="alert" class="fixed right-4 bottom-40 z-40 rounded bg-themeBgColor p-2 text-sm">
      {{ loadError }}
    </p>
  </template>
</template>
