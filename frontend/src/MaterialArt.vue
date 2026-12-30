<script setup>
import { Package, PaintBucket, Armchair, Warehouse, Table2, Drill, Box } from '@lucide/vue'
defineProps({ code: String })
const icons = { SCREW: Drill, PAINT: PaintBucket, SHELF: Warehouse, DESK: Table2, PACKING: Package, STOOL: Armchair }
</script>

<template>
  <span class="material-art" :data-code="code">
    <svg v-if="['WOOD-BOARD','WOOD','STEEL'].includes(code)" viewBox="0 0 40 40" aria-hidden="true">
      <g v-for="n in 3" :key="n" :transform="'translate(0 '+(19-6*n)+')'">
        <path d="M3 14 24 4l13 6-21 10Z" fill="currentColor" opacity=".67"/>
        <path d="m3 14 13 6v5L3 19z" fill="currentColor"/>
        <path d="M16 20 37 10v5L16 25z" fill="currentColor" style="filter:brightness(.77)"/>
        <path d="M7 16 28 6m-17 12L32 8" stroke="#ffffff88"/>
      </g>
    </svg>
    <component v-else :is="icons[code] ?? Box" :size="21" stroke-width="1.8"/>
  </span>
</template>
