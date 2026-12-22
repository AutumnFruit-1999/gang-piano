<script setup lang="ts">
import { ref, computed } from 'vue'
import {
  NCard,
  NButton,
  NUpload,
  NSelect,
  NSpace,
  NProgress,
  NTag,
  useMessage,
} from 'naive-ui'
import type { UploadFileInfo } from 'naive-ui'
import type { Score } from '@/api'
import { api } from '@/api'
import { useScore } from '@/composables/useScores'
import { useQueryClient } from '@tanstack/vue-query'

const props = defineProps<{
  score: Score
}>()

const message = useMessage()
const { data: refreshedScore } = useScore(() => props.score.id)


const trackOptions = [
  { label: '示范 (demo)', value: 'demo' },
  { label: '伴奏 (accompaniment)', value: 'accompaniment' },
  { label: '节拍器 (metronome)', value: 'metronome' },
]

const selectedTrack = ref<string>('demo')
const fileList = ref<UploadFileInfo[]>([])
const uploadProgress = ref(0)

const qc = useQueryClient()
const uploading = ref(false)

const audioInfo = computed(() => {
  const audio = (refreshedScore.value ?? props.score).audio as Record<string, unknown> | null
  if (!audio) return {}
  return audio
})

const existingTracks = computed(() => {
  const tracks: { name: string; path: string }[] = []
  for (const t of ['demo', 'accompaniment', 'metronome']) {
    const path = audioInfo.value[t]
    if (path && typeof path === 'string') {
      tracks.push({ name: t, path })
    }
  }
  return tracks
})

function audioStreamUrl(track: string) {
  const base = import.meta.env.VITE_API_BASE || ''
  // Cookie 认证：<audio> 同源请求自动带 HttpOnly Cookie，不再暴露 token 到 URL
  return `${base}/api/scores/${props.score.id}/audio/${track}/stream`
}

async function handleUpload() {
  if (!fileList.value.length) {
    message.warning('请先选择音频文件')
    return
  }
  const raw = fileList.value[0]?.file
  if (!raw) return

  uploadProgress.value = 0
  uploading.value = true
  try {
    const form = new FormData()
    form.append('track', selectedTrack.value)
    form.append('file', raw)
    await api.uploadWithProgress(
      `/scores/${props.score.id}/audio`,
      form,
      (percent) => {
        uploadProgress.value = percent
      },
    )
    message.success(`${selectedTrack.value} 音轨上传成功`)
    fileList.value = []
    uploadProgress.value = 100
    await Promise.all([qc.invalidateQueries({ queryKey: ['scores'] }), qc.invalidateQueries({ queryKey: ['score', props.score.id] })])
  } catch (err) {
    message.error((err as Error).message || '上传失败')
    uploadProgress.value = 0
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <NCard title="音频管理" size="small">
    <!-- 已有音轨 -->
    <div v-if="existingTracks.length" style="margin-bottom: 1rem">
      <p style="font-size: 0.875rem; color: var(--color-text-secondary); margin-bottom: 0.5rem">
        已有音轨
      </p>
      <div v-for="t in existingTracks" :key="t.name" style="margin-bottom: 0.75rem">
        <NSpace align="center">
          <NTag size="small" :type="t.name === 'demo' ? 'success' : t.name === 'accompaniment' ? 'info' : 'warning'">
            {{ t.name }}
          </NTag>
          <audio controls preload="none" :src="audioStreamUrl(t.name)" style="height: 32px" />
        </NSpace>
      </div>
    </div>
    <p v-else style="color: var(--color-text-secondary); margin-bottom: 1rem">暂无音轨</p>

    <!-- 上传 -->
    <NSpace vertical>
      <NSelect v-model:value="selectedTrack" :options="trackOptions" placeholder="选择音轨" style="width: 220px" />
      <NUpload
        v-model:file-list="fileList"
        :max="1"
        accept="audio/*"
        :default-upload="false"
      >
        <NButton>选择音频文件</NButton>
      </NUpload>
      <NProgress v-if="uploading" :percentage="uploadProgress" type="line" />
      <NButton type="primary" :loading="uploading" :disabled="!fileList.length" @click="handleUpload">
        上传音频
      </NButton>
    </NSpace>
  </NCard>
</template>
