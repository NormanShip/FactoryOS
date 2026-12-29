import DefaultTheme from 'vitepress/theme'
import { defineAsyncComponent } from 'vue'
import type { Theme } from 'vitepress'
import MermaidDiagram from './MermaidDiagram.vue'
import './custom.css'

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    app.component('MermaidDiagram', MermaidDiagram)
    app.component('InventoryLab', defineAsyncComponent(() => import('./InventoryLab.vue')))
    app.component('ReservationLab', defineAsyncComponent(() => import('./ReservationLab.vue')))
    app.component('TransferLab', defineAsyncComponent(() => import('./TransferLab.vue')))
    app.component('BusinessMap', defineAsyncComponent(() => import('./BusinessMap.vue')))
    app.component('HistoryComparison', defineAsyncComponent(() => import('./HistoryComparison.vue')))
  }
} satisfies Theme
