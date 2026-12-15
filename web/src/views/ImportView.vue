<script setup lang="ts">
import { ref, h } from 'vue'
import {
  NCard,
  NDataTable,
  NButton,
  NUpload,
  NSpace,
  NTag,
  NSpin,
  NEmpty,
  useMessage,
} from 'naive-ui'
import type { DataTableColumns, UploadFileInfo } from 'naive-ui'
import type { ImportJob } from '@/api'
import { useImportJobs, useImportUpload, useConfirmJob, useDeleteJob } from '@/composables/useImport'
import ConfirmDialog from '@/components/ConfirmDialog.vue'

const message = useMessage()

const { data: jobs, isLoading, error } = useImportJobs()
const { mutateAsync: uploadFile, isPending: uploading } = useImportUpload()
const { mutateAsync: confirmJob } = useConfirmJob()
const { mutateAsync: deleteJob } = useDeleteJob()

const fileList = ref<UploadFileInfo[]>([])

// 删除确认
const deleteDialogShow = ref(false)
const deletingJob = ref<ImportJob | null>(null)
const deleting = ref(false)

async function handleUpload() {
  if (!fileList.value.length) {
    message.warning('请先选择文件')
    return
  }
  const raw = fileList.value[0]?.file
  if (!raw) return

  try {
    const result = await uploadFile(raw)
    if (result && typeof result === 'object' && 'status' in result) {
      const job = result as ImportJob
      if (job.status === 'parsed') {
        message.success(`${job.filename} 解析成功`)
      } else {
        message.error(`${job.filename} 解析失败: ${job.error}`)
      }
    }
    fileList.value = []
  } catch (err) {
    message.error((err as Error).message || '上传失败')
  }
}

async function handleConfirm(job: ImportJob) {
  try {
    await confirmJob(job.id)
    message.success(`「${job.filename}」已确认导入`)
  } catch (err) {
    message.error((err as Error).message || '确认失败')
  }
}

function openDelete(job: ImportJob) {
  deletingJob.value = job
  deleteDialogShow.value = true
}

async function handleDelete() {
  if (!deletingJob.value) return
  deleting.value = true
  try {
    await deleteJob(deletingJob.value.id)
    message.success('已删除')
    deleteDialogShow.value = false
  } catch (err) {
    message.error((err as Error).message || '删除失败')
  } finally {
    deleting.value = false
  }
}

const statusType: Record<string, 'success' | 'error' | 'info' | 'warning' | 'default'> = {
  parsed: 'success',
  failed: 'error',
  confirmed: 'info',
}

const statusLabel: Record<string, string> = {
  parsed: '已解析',
  failed: '失败',
  confirmed: '已确认',
}

const columns: DataTableColumns<ImportJob> = [
  { title: '文件名', key: 'filename', ellipsis: { tooltip: true } },
  {
    title: '状态',
    key: 'status',
    width: 100,
    render: (row) =>
      h(NTag, { type: statusType[row.status] ?? 'default', size: 'small' }, () => statusLabel[row.status] ?? row.status),
  },
  {
    title: '错误信息',
    key: 'error',
    ellipsis: { tooltip: true },
    render: (row) => (row.error ? h('span', { style: 'color: var(--brand-primary)' }, row.error) : '-'),
  },
  { title: '创建时间', key: 'createdAt', width: 180 },
  {
    title: '操作',
    key: 'actions',
    width: 160,
    render: (row) =>
      h(NSpace, null, () => [
        row.status === 'parsed'
          ? h(NButton, { size: 'small', type: 'primary', onClick: () => handleConfirm(row) }, () => '确认导入')
          : null,
        h(NButton, { size: 'small', quaternary: true, onClick: () => openDelete(row) }, () => '删除'),
      ]),
  },
]
</script>

<template>
  <div>
    <h2 style="margin-bottom: 1rem">导入管理</h2>

    <!-- 上传区域 -->
    <NCard title="上传谱面" size="small" style="margin-bottom: 1.5rem">
      <NSpace align="center">
        <NUpload
          v-model:file-list="fileList"
          :max="1"
          accept=".musicxml,.xml,.mid,.midi"
          :default-upload="false"
        >
          <NButton>选择文件</NButton>
        </NUpload>
        <NButton type="primary" :loading="uploading" :disabled="!fileList.length" @click="handleUpload">
          上传并解析
        </NButton>
      </NSpace>
      <p style="font-size: 0.75rem; color: var(--color-text-secondary); margin-top: 0.5rem">
        支持 .musicxml .xml .mid .midi 格式
      </p>
    </NCard>

    <!-- 任务列表 -->
    <NSpin :show="isLoading">
      <p v-if="error" style="color: var(--brand-primary)">{{ (error as Error).message }}</p>
      <NEmpty v-else-if="!jobs?.length" description="暂无导入记录" />
      <NDataTable v-else :columns="columns" :data="jobs ?? []" :row-key="(row: ImportJob) => row.id" striped />
    </NSpin>

    <!-- 删除确认 -->
    <ConfirmDialog
      v-model:show="deleteDialogShow"
      title="删除导入记录"
      :message="`确定要删除「${deletingJob?.filename ?? ''}」的导入记录吗？`"
      confirm-text="删除"
      :loading="deleting"
      @confirm="handleDelete"
    />
  </div>
</template>
