<script setup lang="ts">
import { ref, h } from 'vue'
import {
  NCard,
  NDataTable,
  NButton,
  NTag,
  NSpace,
  NSpin,
  NEmpty,
  NInput,
  NSwitch,
  useMessage,
} from 'naive-ui'
import type { DataTableColumns } from 'naive-ui'
import type { Release } from '@/api'
import { useReleases, useBuildRelease, useRollbackRelease } from '@/composables/useReleases'
import ConfirmDialog from '@/components/ConfirmDialog.vue'

const message = useMessage()

const { data: releases, isLoading, error } = useReleases()
const { mutateAsync: buildRelease, isPending: building } = useBuildRelease()
const { mutateAsync: rollbackRelease } = useRollbackRelease()

// 构建表单
const buildNotes = ref('')
const buildFull = ref(false)

// 回滚确认
const rollbackDialogShow = ref(false)
const rollbackTarget = ref<Release | null>(null)
const rollbacking = ref(false)

async function handleBuild() {
  try {
    await buildRelease({ notes: buildNotes.value || undefined, full: buildFull.value || undefined })
    message.success('版本构建成功')
    buildNotes.value = ''
    buildFull.value = false
  } catch (err) {
    message.error((err as Error).message || '构建失败')
  }
}

function openRollback(release: Release) {
  rollbackTarget.value = release
  rollbackDialogShow.value = true
}

async function confirmRollback() {
  if (!rollbackTarget.value) return
  rollbacking.value = true
  try {
    await rollbackRelease(rollbackTarget.value.id)
    message.success(`已回滚到 v${rollbackTarget.value.versionName}`)
    rollbackDialogShow.value = false
  } catch (err) {
    message.error((err as Error).message || '回滚失败')
  } finally {
    rollbacking.value = false
  }
}

function downloadUrl(releaseId: number) {
  const base = import.meta.env.VITE_API_BASE || ''
  return `${base}/api/releases/${releaseId}/download`
}

const columns: DataTableColumns<Release> = [
  {
    title: '版本',
    key: 'versionName',
    width: 100,
    render: (row) =>
      h(NSpace, { align: 'center', size: 'small' }, () => [
        h('span', null, `v${row.versionName}`),
        row.isCurrent ? h(NTag, { type: 'success', size: 'small' }, () => '当前') : null,
      ]),
  },
  { title: '版本号', key: 'versionCode', width: 90 },
  {
    title: '类型',
    key: 'type',
    width: 100,
    render: (row) =>
      h(NTag, { type: row.type === 'full' ? 'info' : 'warning', size: 'small' }, () => (row.type === 'full' ? '全量' : '增量')),
  },
  { title: '差异摘要', key: 'diffSummary', width: 160, ellipsis: { tooltip: true } },
  { title: '说明', key: 'notes', ellipsis: { tooltip: true } },
  { title: '创建时间', key: 'createdAt', width: 180 },
  {
    title: '操作',
    key: 'actions',
    width: 160,
    render: (row) =>
      h(NSpace, null, () => [
        h(NButton, { size: 'small', tag: 'a', href: downloadUrl(row.id), target: '_blank' }, () => '下载'),
        !row.isCurrent
          ? h(NButton, { size: 'small', type: 'warning', onClick: () => openRollback(row) }, () => '回滚')
          : null,
      ]),
  },
]
</script>

<template>
  <div>
    <h2 style="margin-bottom: 1rem">发布管理</h2>

    <!-- 构建 -->
    <NCard title="构建新版本" size="small" style="margin-bottom: 1.5rem">
      <NSpace vertical>
        <NInput v-model:value="buildNotes" type="textarea" placeholder="版本说明（可选）" :rows="2" />
        <NSpace align="center">
          <NSwitch v-model:value="buildFull" />
          <span style="font-size: 0.875rem">强制全量包</span>
        </NSpace>
        <NButton type="primary" :loading="building" @click="handleBuild">
          构建并发布
        </NButton>
      </NSpace>
    </NCard>

    <!-- 版本列表 -->
    <NSpin :show="isLoading">
      <p v-if="error" style="color: var(--brand-primary)">{{ (error as Error).message }}</p>
      <NEmpty v-else-if="!releases?.length" description="暂无发布版本" />
      <NDataTable v-else :columns="columns" :data="releases ?? []" :row-key="(row: Release) => row.id" striped />
    </NSpin>

    <!-- 回滚确认 -->
    <ConfirmDialog
      v-model:show="rollbackDialogShow"
      title="回滚版本"
      :message="`确定要回滚到 v${rollbackTarget?.versionName ?? ''} (版本号 ${rollbackTarget?.versionCode ?? ''}) 吗？\n回滚后当前版本将变为此版本，客户端将获取此版本的曲库。`"
      :confirm-word="`v${rollbackTarget?.versionName ?? ''}`"
      confirm-word-hint="请输入版本号以确认回滚"
      confirm-text="确认回滚"
      :loading="rollbacking"
      @confirm="confirmRollback"
    />
  </div>
</template>
