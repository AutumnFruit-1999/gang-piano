<script setup lang="ts">
import { computed, h } from 'vue'
import { useQuery } from '@tanstack/vue-query'
import { NDataTable, NTag, NSpin } from 'naive-ui'
import type { DataTableColumns } from 'naive-ui'
import { api } from '@/api'
import type { Score } from '@/api'

const {
  data: scores,
  isLoading,
  error,
} = useQuery({
  queryKey: ['scores'],
  queryFn: () => api.get<Score[]>('/scores'),
})

const difficultyColor: Record<string, string> = {
  beginner: 'success',
  elementary: 'info',
  intermediate: 'warning',
  advanced: 'error',
}

const difficultyLabel: Record<string, string> = {
  beginner: '入门',
  elementary: '初级',
  intermediate: '中级',
  advanced: '高级',
}

const columns: DataTableColumns<Score> = [
  { title: '标题', key: 'title', ellipsis: { tooltip: true }, resizable: true },
  { title: '作曲', key: 'composer', width: 140, ellipsis: { tooltip: true } },
  {
    title: '难度',
    key: 'difficulty',
    width: 100,
    render: (row) =>
      h(
        NTag,
        { type: (difficultyColor[row.difficulty ?? ''] ?? 'default') as 'success' | 'info' | 'warning' | 'error', size: 'small' },
        () => difficultyLabel[row.difficulty ?? ''] ?? row.difficulty ?? '-',
      ),
  },
  { title: '状态', key: 'status', width: 100 },
]

const tableData = computed(() => scores.value ?? [])
</script>

<template>
  <div>
    <h2 style="margin-bottom: 1rem">曲目管理</h2>

    <NSpin :show="isLoading">
      <p v-if="error" style="color: var(--brand-primary)">
        {{ (error as Error).message }}
      </p>
      <NDataTable
        v-else
        :columns="columns"
        :data="tableData"
        :row-key="(row: Score) => row.id"
        virtual-scroll
        :max-height="600"
        striped
      />
    </NSpin>
  </div>
</template>
