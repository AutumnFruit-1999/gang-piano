<script setup lang="ts">
import { ref, computed, h, watch } from 'vue'
import {
  NDataTable,
  NTag,
  NSpin,
  NInput,
  NSelect,
  NButton,
  NSpace,
  NDropdown,
  NModal,
  NPagination,
  useMessage,
} from 'naive-ui'
import type { DataTableColumns } from 'naive-ui'
import type { Score } from '@/api'
import {
  useScores,
  useDeleteScore,
  usePublishScore,
  useArchiveScore,
  useCreateScore,
} from '@/composables/useScores'
import { difficultyOptions } from '@/schemas/score'
import ScoreEditDrawer from '@/components/ScoreEditDrawer.vue'
import AudioPanel from '@/components/AudioPanel.vue'
import CoverPanel from '@/components/CoverPanel.vue'
import ConfirmDialog from '@/components/ConfirmDialog.vue'

const message = useMessage()

// ─── 服务端分页与筛选 ───
const currentPage = ref(1)
const pageSize = ref(50)
const searchText = ref('')
const filterDifficulty = ref<string | null>(null)
const filterStatus = ref<string | null>(null)

// 搜索防抖
const debouncedSearch = ref('')
let debounceTimer: ReturnType<typeof setTimeout> | null = null
watch(searchText, (val) => {
  if (debounceTimer) clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => {
    debouncedSearch.value = val
    currentPage.value = 1
  }, 300)
})

watch([filterDifficulty, filterStatus], () => {
  currentPage.value = 1
})

const {
  data: result,
  isLoading,
  error,
} = useScores(() => ({
  page: currentPage.value,
  pageSize: pageSize.value,
  search: debouncedSearch.value || undefined,
  difficulty: filterDifficulty.value || undefined,
  status: filterStatus.value || undefined,
}))

const scores = computed(() => result.value?.items ?? [])
const totalCount = computed(() => result.value?.total ?? 0)

const statusOptions = [
  { label: '全部状态', value: '' },
  { label: '草稿', value: 'draft' },
  { label: '已发布', value: 'published' },
  { label: '已归档', value: 'archived' },
]

const diffFilterOptions = [
  { label: '全部难度', value: '' },
  ...difficultyOptions.map((d) => ({ label: d.label, value: d.value })),
]

// ─── 难度标签 ───
const difficultyColor: Record<string, 'success' | 'info' | 'warning' | 'error'> = {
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

const statusLabel: Record<string, string> = {
  draft: '草稿',
  published: '已发布',
  archived: '已归档',
}

// ─── Mutations ───
const { mutateAsync: deleteScore } = useDeleteScore()
const { mutateAsync: publishScore } = usePublishScore()
const { mutateAsync: archiveScore } = useArchiveScore()
const { mutateAsync: createScore, isPending: creating } = useCreateScore()

// ─── 编辑 ───
const editDrawerShow = ref(false)
const editingScore = ref<Score | null>(null)

// ─── 音频面板 ───
const audioPanelShow = ref(false)
const audioScore = ref<Score | null>(null)

// ─── 封面面板 ───
const coverPanelShow = ref(false)
const coverScore = ref<Score | null>(null)

// ─── 删除确认 ───
const deleteDialogShow = ref(false)
const deletingScore = ref<Score | null>(null)
const deleting = ref(false)

function openEdit(score: Score) {
  editingScore.value = score
  editDrawerShow.value = true
}

function openAudio(score: Score) {
  audioScore.value = score
  audioPanelShow.value = true
}

function openCover(score: Score) {
  coverScore.value = score
  coverPanelShow.value = true
}

function openDelete(score: Score) {
  deletingScore.value = score
  deleteDialogShow.value = true
}

async function confirmDelete() {
  if (!deletingScore.value) return
  deleting.value = true
  try {
    await deleteScore(deletingScore.value.id)
    message.success(`已删除「${deletingScore.value.title}」`)
    deleteDialogShow.value = false
  } catch (err) {
    message.error((err as Error).message || '删除失败')
  } finally {
    deleting.value = false
  }
}

async function handlePublish(score: Score) {
  try {
    await publishScore(score.id)
    message.success(`「${score.title}」已发布`)
  } catch (err) {
    message.error((err as Error).message || '发布失败')
  }
}

async function handleArchive(score: Score) {
  try {
    await archiveScore(score.id)
    message.success(`「${score.title}」已归档`)
  } catch (err) {
    message.error((err as Error).message || '归档失败')
  }
}

async function handleCreate() {
  const title = `新曲目 ${Date.now()}`
  try {
    await createScore({ title })
    message.success('新曲目已创建')
  } catch (err) {
    message.error((err as Error).message || '创建失败')
  }
}

function handleAction(key: string, score: Score) {
  switch (key) {
    case 'edit':
      openEdit(score)
      break
    case 'audio':
      openAudio(score)
      break
    case 'cover':
      openCover(score)
      break
    case 'publish':
      handlePublish(score)
      break
    case 'archive':
      handleArchive(score)
      break
    case 'delete':
      openDelete(score)
      break
  }
}

const actionOptions = (row: Score) => [
  { label: '编辑', key: 'edit' },
  { label: '音频管理', key: 'audio' },
  { label: '封面管理', key: 'cover' },
  ...(row.status === 'draft' ? [{ label: '发布', key: 'publish' }] : []),
  ...(row.status === 'published' ? [{ label: '归档', key: 'archive' }] : []),
  { label: '删除', key: 'delete' },
]

// ─── 表格列 ───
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
        {
          type: difficultyColor[row.difficulty ?? ''] ?? 'default',
          size: 'small',
        },
        () => difficultyLabel[row.difficulty ?? ''] ?? row.difficulty ?? '-',
      ),
  },
  {
    title: '状态',
    key: 'status',
    width: 100,
    render: (row) =>
      h(
        NTag,
        {
          type: row.status === 'published' ? 'success' : row.status === 'archived' ? 'default' : 'info',
          size: 'small',
        },
        () => statusLabel[row.status] ?? row.status,
      ),
  },
  { title: 'BPM', key: 'bpm', width: 80 },
  {
    title: '操作',
    key: 'actions',
    width: 80,
    render: (row) =>
      h(
        NDropdown,
        {
          trigger: 'click',
          options: actionOptions(row),
          onSelect: (key: string) => handleAction(key, row),
        },
        () => h(NButton, { size: 'small', quaternary: true }, () => '···'),
      ),
  },
]
</script>

<template>
  <div>
    <NSpace justify="space-between" align="center" style="margin-bottom: 1rem">
      <h2>曲目管理</h2>
      <NButton type="primary" :loading="creating" @click="handleCreate">+ 新建曲目</NButton>
    </NSpace>

    <!-- 搜索 & 筛选（服务端） -->
    <NSpace style="margin-bottom: 1rem">
      <NInput v-model:value="searchText" placeholder="搜索标题/作曲" clearable style="width: 240px" />
      <NSelect
        v-model:value="filterDifficulty"
        :options="diffFilterOptions"
        placeholder="难度"
        clearable
        style="width: 140px"
      />
      <NSelect
        v-model:value="filterStatus"
        :options="statusOptions"
        placeholder="状态"
        clearable
        style="width: 140px"
      />
    </NSpace>

    <NSpin :show="isLoading">
      <p v-if="error" style="color: var(--brand-primary)">
        {{ (error as Error).message }}
      </p>
      <NDataTable
        v-else
        :columns="columns"
        :data="scores"
        :row-key="(row: Score) => row.id"
        virtual-scroll
        :max-height="600"
        striped
      />
    </NSpin>

    <!-- 分页 -->
    <NSpace v-if="totalCount > 0" justify="end" style="margin-top: 1rem">
      <NPagination
        v-model:page="currentPage"
        v-model:page-size="pageSize"
        :item-count="totalCount"
        :page-sizes="[20, 50, 100]"
        show-size-picker
      />
    </NSpace>

    <!-- 编辑抽屉 -->
    <ScoreEditDrawer v-model:show="editDrawerShow" :score="editingScore" />

    <!-- 音频管理弹窗 -->
    <NModal v-model:show="audioPanelShow" preset="card" title="音频管理" style="width: 560px; max-width: 90vw">
      <AudioPanel v-if="audioScore" :score="audioScore" />
    </NModal>

    <!-- 封面管理弹窗 -->
    <NModal v-model:show="coverPanelShow" preset="card" title="封面管理" style="width: 560px; max-width: 90vw">
      <CoverPanel v-if="coverScore" :score="coverScore" />
    </NModal>

    <!-- 删除确认 -->
    <ConfirmDialog
      v-model:show="deleteDialogShow"
      title="删除曲目"
      :message="`确定要删除「${deletingScore?.title ?? ''}」吗？\n此操作不可撤销，所有关联的文件和音频也将被删除。`"
      :confirm-word="deletingScore?.title ?? ''"
      confirm-text="删除"
      :loading="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
