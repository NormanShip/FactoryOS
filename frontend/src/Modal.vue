<script setup>
import { ref, onMounted } from 'vue'
import { X } from '@lucide/vue'
const props = defineProps({ title: String, busy: Boolean })
const emit = defineEmits(['close'])
const dialog = ref(null)
function close() { if (!props.busy) emit('close') }
onMounted(() => dialog.value.showModal())
</script>

<template>
  <dialog ref="dialog" :aria-label="title" @cancel.prevent="close" @click.self="close">
    <div class="dialog-inner">
      <div class="row spread"><h2>{{ title }}</h2>
        <button class="icon" :disabled="busy" aria-label="关闭" @click="close"><X/></button>
      </div>
      <slot/>
    </div>
  </dialog>
</template>
