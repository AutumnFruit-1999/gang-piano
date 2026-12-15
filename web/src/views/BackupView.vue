<script setup lang="ts">
import { ref } from 'vue'
import {
  NCard,
  NButton,
  NUpload,
  NSpace,
  NAlert,
  useMessage,
} from 'naive-ui'
import type { UploadFileInfo } from 'naive-ui'
import { api } from '@/api'
import ConfirmDialog from '@/components/ConfirmDialog.vue'

const message = useMessage()

// ─── 导出 ───
const exporting = ref(false)

async function handleExport() {
  exporting.value = true
  try {
    const base = import.meta.env.VITE_API_BASE || ''
    const token = localStorage.getItem('piano-admin-token')
    const res = await fetch(`${base}/api/backup/export`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
    if (!res.ok) throw new Error(`导出失败: HTTP ${res.status}`)
    const blob = await res.blob()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `piano-backup-${new Date().toISOString().slice(0, 10)}.zip`
    a.click()
    URL.revokeObjectURL(url)
    message.success('备份导出成功')
  } catch (err) {
    message.error((err as Error).message || '导出失败')
  } finally {
    exporting.value = false
  }
}

// ─── 导入 ───
const fileList = ref<UploadFileInfo[]>([])
const importDialogShow = ref(false)
const importing = ref(false)
const CONFIRM_WORD = '确认覆盖'

function openImportConfirm() {
  if (!fileList.value.length) {
    message.warning('请先选择备份文件')
    return
  }
  importDialogShow.value = true
}

async function confirmImport() {
  const raw = fileList.value[0]?.file
  if (!raw) return

  importing.value = true
  try {
    const form = new FormData()
    form.append('file', raw)
    const result = await api.upload<{ ok: boolean; scoreCount: number }>('/backup/import', form)
    message.success(`备份恢复成功，共 ${result.scoreCount} 首曲目`)
    fileList.value = []
    importDialogShow.value = false
  } catch (err) {
    message.error((err as Error).message || '恢复失败')
  } finally {
    importing.value = false
  }
}
</script>

<template>
  <div>
    <h2 style="margin-bottom: 1rem">备份管理</h2>

    <!-- 导出 -->
    <NCard title="导出备份" size="small" style="margin-bottom: 1.5rem">
      <p style="margin-bottom: 0.75rem; color: var(--color-text-secondary)">
        导出整个曲库数据库、曲目文件、manifest 和已发布包为 ZIP 文件。
      </p>
      <NButton type="primary" :loading="exporting" @click="handleExport"> 导出备份 </NButton>
    </NCard>

    <!-- 导入 -->
    <NCard title="从备份恢复" size="small">
      <NAlert type="warning" title="危险操作" style="margin-bottom: 1rem">
        从备份恢复将 <strong>覆盖整个曲库</strong>，包括数据库、曲目文件和发布包。此操作不可撤销。
      </NAlert>

      <NSpace vertical>
        <NUpload v-model:file-list="fileList" :max="1" accept=".zip" :default-upload="false">
          <NButton>选择备份文件 (.zip)</NButton>
        </NUpload>
        <NButton type="error" :disabled="!fileList.length" @click="openImportConfirm"> 从备份恢复 </NButton>
      </NSpace>
    </NCard>

    <!-- 恢复确认 — 需输入确认词 -->
    <ConfirmDialog
      v-model:show="importDialogShow"
      title="确认从备份恢复"
      :message="`此操作将覆盖整个曲库数据库和所有文件。\n\n当前曲库将被完全替换为备份中的数据。\n此操作不可撤销。`"
      :confirm-word="CONFIRM_WORD"
      :confirm-word-hint="`请输入「${CONFIRM_WORD}」以确认此破坏性操作`"
      confirm-text="确认恢复"
      :loading="importing"
      @confirm="confirmImport"
    />
  </div>
</template>
