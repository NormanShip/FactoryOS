<script setup>
import { onMounted, ref } from 'vue'
import { LayoutGrid, RefreshCw, ChevronDown, Sun, Moon, BookOpen, Terminal, LogOut, LockKeyhole, HardHat, CircleAlert } from '@lucide/vue'
import { useWorkshop, tour } from './useWorkshop.js'
import { roles, modes } from './stock.js'
import Inventory from './Inventory.vue'
import logo from './logo.svg'

const { state, refresh, frames, step, seek, auth, token, error, busy, updated, logout } = useWorkshop()
const dark = ref(window.matchMedia('(prefers-color-scheme: dark)').matches)
const menu = ref(null)
const steps = ['已批准','预留原料','领料','质检通过','完工']
onMounted(refresh)
</script>

<template>
  <div class="app" :class="{ dark }" @click="!menu?.contains($event.target) && menu?.removeAttribute('open')" @keydown.esc="menu?.removeAttribute('open')">
    <header class="top">
      <div class="wrap row">
        <a class="brand row" href="#stock"><img :src="logo" alt="">FactoryOS</a>
        <nav class="row"><a class="row current" href="#stock"><LayoutGrid/>库存总览</a></nav>
        <div class="row tools">
          <button class="icon" :title="dark ? '浅色模式' : '深色模式'" @click="dark = !dark"><Sun v-if="dark"/><Moon v-else/></button>
          <details ref="menu" class="account">
            <summary class="row"><span class="avatar"><HardHat/></span>
              <span>{{ tour ? '教学回放' : state?.sample ? '教学工厂' : modes[state?.mode] ?? '工厂服务' }}</span><ChevronDown/></summary>
            <div class="popover panel">
              <p v-if="state">{{ tour ? '静态快照 · 只读' : roles[state.role] + ' · ' + modes[state.mode] }}</p>
              <a href="./worksheet.html"><BookOpen/>命令工作单</a>
              <a v-if="!tour && state?.role === 'LOCAL_TEACHING'" href="./terminal.html"><Terminal/>单步命令</a>
              <button v-if="state?.mode === 'governed-mysql'" @click="logout"><LogOut/>退出当前身份</button>
            </div>
          </details>
        </div>
      </div>
    </header>
    <main class="wrap">
      <form v-if="auth" class="panel auth" @submit.prevent="refresh">
        <LockKeyhole class="accent"/><h1>连接治理工厂</h1>
        <p>输入服务端签发的令牌。凭据只在当前页面使用。</p>
        <input v-model.trim="token" aria-label="访问令牌" type="password" required autocomplete="off" placeholder="访问令牌">
        <button class="btn primary" :disabled="busy">连接工厂</button>
      </form>
      <div v-if="error" role="alert" class="notice row"><CircleAlert/>{{ error }}
        <button v-if="!auth" class="link" :disabled="busy" @click="refresh">重新连接</button>
      </div>
      <div v-if="busy && !state && !auth" class="empty">正在读取工厂数据…</div>
      <template v-if="state">
        <div v-if="tour" class="tour row">
          <strong>任务 T-104</strong>
          <button v-for="(name,i) in steps" :key="name" :aria-pressed="step===i" @click="seek(i)">{{ i+1 }}　{{ name }}</button>
        </div>
        <div class="title row spread">
          <div><h1>库存总览</h1>
            <div class="subtitle">{{ state.snapshot.warehouses.length }} 个仓库　·　{{ state.snapshot.materials.length }} 种物料　·　{{ tour ? '东仓生产 12 件木凳 · 只读回放' : '更新于 ' + updated }}</div>
          </div>
          <div class="row buttons">
            <button v-if="!tour" class="btn" :disabled="busy" @click="refresh"><RefreshCw :class="{ spin: busy }"/>刷新</button>
          </div>
        </div>
        <Inventory :snapshot="state.snapshot"/>
      </template>
    </main>
  </div>
</template>
