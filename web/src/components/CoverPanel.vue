<script setup lang="ts">
import { ref } from 'vue'
import { NCard, NButton, NUpload, NSpace, NProgress, useMessage } from 'naive-ui'
import type { UploadFileInfo } from 'naive-ui'
import type { Score } from '@/api'
import { api } from '@/api'
import { useQueryClient } from '@tanstack/vue-query'

const props = defineProps<{
  score: Score
}>()

const message = useMessage()
const qc = useQueryClient()

const fileList = ref<UploadFileInfo[]>([])
const uploading = ref(false)
const uploadProgress = ref(0)

// 上传成功后用返回值刷新本地状态，避免等列表重拉才看到新封面
const coverPath = ref<string | null>(props.score.coverPath)
const previewVersion = ref(0)
const imgError = ref(false)

// 预览走后台接口（草稿也能看）；带版本参数防浏览器缓存旧图
function coverUrl() {
  return `/api/scores/${props.score.id}/cover?v=${previewVersion.value}`
}

async function handleUpload() {
  if (!fileList.value.length) {
    message.warning('请先选择封面图片')
    return
  }
  const raw = fileList.value[0]?.file
  if (!raw) return

  uploadProgress.value = 0
  uploading.value = true
  try {
    const form = new FormData()
    form.append('kind', 'cover')
    form.append('file', raw)
    const updated = await api.uploadWithProgress<Score>(
      `/scores/${props.score.id}/files`,
      form,
      (percent) => {
        uploadProgress.value = percent
      },
    )
    coverPath.value = updated.coverPath
    previewVersion.value = Date.now()
    imgError.value = false
    message.success('封面上传成功，App 端刷新曲库即可看到')
    fileList.value = []
    uploadProgress.value = 100
    qc.invalidateQueries({ queryKey: ['scores'] })
  } catch (err) {
    message.error((err as Error).message || '封面上传失败')
    uploadProgress.value = 0
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <NCard title="封面管理" size="small">
    <!-- 当前封面 -->
    <div style="margin-bottom: 1rem">
      <p style="font-size: 0.875rem; color: var(--color-text-secondary); margin-bottom: 0.5rem">
        当前封面
      </p>
      <img
        v-if="coverPath && !imgError"
        :src="coverUrl()"
        :alt="score.title"
        style="width: 180px; height: 180px; object-fit: cover; border-radius: 8px"
        @error="imgError = true"
      />
      <div
        v-else
        style="
          width: 180px;
          height: 180px;
          border-radius: 8px;
          background: var(--color-bg-secondary, #f2f2f2);
          display: flex;
          align-items: center;
          justify-content: center;
          color: var(--color-text-secondary);
          font-size: 0.875rem;
        "
      >
        {{ coverPath ? '封面加载失败' : '暂无封面（App 显示占位图）' }}
      </div>
      <p v-if="coverPath" style="font-size: 0.75rem; color: var(--color-text-secondary); margin-top: 0.5rem">
        {{ coverPath }}
      </p>
    </div>

    <!-- 上传 -->
    <NSpace vertical>
      <NUpload
        v-model:file-list="fileList"
        :max="1"
        accept="image/png,image/jpeg,image/webp,image/gif"
        :default-upload="false"
      >
        <NButton>选择封面图片</NButton>
      </NUpload>
      <NProgress v-if="uploading" :percentage="uploadProgress" type="line" />
      <NButton type="primary" :loading="uploading" :disabled="!fileList.length" @click="handleUpload">
        {{ coverPath ? '更换封面' : '上传封面' }}
      </NButton>
      <p style="font-size: 0.75rem; color: var(--color-text-secondary)">
        支持 png / jpg / webp / gif，建议正方形图片，App 端会居中裁剪显示。
      </p>
    </NSpace>
  </NCard>
</template>
