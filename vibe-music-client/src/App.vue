<script setup lang="ts">
import { defineAsyncComponent } from 'vue'
import zhCn from 'element-plus/dist/locale/zh-cn.mjs'
import { useRoute } from 'vue-router'

const route = useRoute()
const DefaultLayout = defineAsyncComponent(() => import('@/layout/index.vue'))
</script>

<template>
  <el-config-provider :locale="zhCn">
    <router-view v-if="route.meta.standalone" />
    <DefaultLayout v-else />
  </el-config-provider>
</template>
