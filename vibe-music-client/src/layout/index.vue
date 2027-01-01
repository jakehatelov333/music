<script setup lang="ts">
import Header from './components/header/index.vue'
import Aside from './components/aside/index.vue'
import Main from './components/main/index.vue'
import Footer from './components/footer/index.vue'
// import BG from './components/bg/index.vue'
import { AudioPlayer } from '@/hooks/useAudioPlayer'
import AiLauncher from '@/components/Common/AiLauncher.vue'

provide('audioPlayer', AudioPlayer())
</script>
<template>
  <!-- <BG /> -->
  <div class="app-shell absolute w-full flex min-h-0 flex-col">
    <div
      class="w-full flex min-h-0 flex-1 flex-col overflow-hidden bg-themeBgColor backdrop-blur-lg"
    >
      <Header />
      <div class="flex min-h-0 min-w-0 flex-1 overflow-hidden">
        <Aside />
        <Main />
      </div>
      <Footer />
      <AiLauncher />
    </div>
  </div>
</template>

<style scoped>
.app-shell {
  height: 100vh;
  height: 100dvh;
  min-height: 0;
  overflow: hidden;
}
</style>
