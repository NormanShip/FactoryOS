<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useData } from 'vitepress'

const props = defineProps<{ code: string }>()
const svgHtml = ref('')
const loadFailed = ref(false)
const { isDark } = useData()
const decodedCode = computed(() => decodeURIComponent(props.code))

const MERMAID_ESM_URL = 'https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.esm.min.mjs'

async function renderDiagram() {
  if (typeof window === 'undefined') return
  try {
    const mod = await import(/* @vite-ignore */ MERMAID_ESM_URL)
    const mermaid = mod.default
    mermaid.initialize({
      startOnLoad: false,
      theme: isDark.value ? 'dark' : 'neutral',
      securityLevel: 'strict'
    })
    const id = 'mermaid-' + Math.random().toString(36).slice(2, 10)
    const { svg } = await mermaid.render(id, decodedCode.value)
    svgHtml.value = svg
    loadFailed.value = false
  } catch {
    loadFailed.value = true
  }
}

onMounted(renderDiagram)
watch(() => [props.code, isDark.value], renderDiagram)
</script>

<template>
  <div v-if="svgHtml && !loadFailed" class="factoryos-mermaid" v-html="svgHtml"></div>
  <pre v-else class="factoryos-mermaid-fallback"><code>{{ decodedCode }}</code></pre>
</template>
