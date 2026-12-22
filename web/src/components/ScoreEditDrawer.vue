<script setup lang="ts">
import { ref, watch } from 'vue'
import {
  NDrawer,
  NDrawerContent,
  NForm,
  NFormItem,
  NInput,
  NInputNumber,
  NSelect,
  NButton,
  NSpace,
  NDivider,
  useMessage,
} from 'naive-ui'
import type { Score } from '@/api'
import { usePatchScore } from '@/composables/useScores'
import { scoreFormSchema, difficultyOptions } from '@/schemas/score'
import type { ScoreFormValues } from '@/schemas/score'

const props = defineProps<{
  show: boolean
  score: Score | null
}>()

const emit = defineEmits<{
  'update:show': [value: boolean]
}>()

const message = useMessage()

const form = ref<ScoreFormValues>({
  title: '',
  composer: '',
  arranger: '',
  difficulty: undefined,
  keySignature: '',
  timeSignature: '',
  bpm: undefined,
  durationSec: undefined,
  pitchLow: undefined,
  pitchHigh: undefined,
  copyright: '',
  sortWeight: undefined,
  tags: '',
})

const errors = ref<Record<string, string>>({})

watch(
  () => props.score,
  (s) => {
    if (!s) return
    form.value = {
      title: s.title,
      composer: s.composer ?? '',
      arranger: s.arranger ?? '',
      difficulty: s.difficulty ?? undefined,
      keySignature: s.keySignature ?? '',
      timeSignature: s.timeSignature ?? '',
      bpm: s.bpm ?? undefined,
      durationSec: s.durationSec ?? undefined,
      pitchLow: s.pitchLow ?? undefined,
      pitchHigh: s.pitchHigh ?? undefined,
      copyright: s.copyright ?? '',
      sortWeight: s.sortWeight ?? undefined,
      tags: s.tags?.join(', ') ?? '',
    }
    errors.value = {}
  },
  { immediate: true },
)

const scoreId = () => props.score?.id ?? ''
const { mutateAsync: patchScore, isPending } = usePatchScore(scoreId)

async function handleSave() {
  errors.value = {}
  const result = scoreFormSchema.safeParse(form.value)

  if (!result.success) {
    for (const issue of result.error.issues) {
      const key = String(issue.path[0])
      errors.value[key] = issue.message
    }
    return
  }

  const data = result.data
  const payload: Record<string, unknown> = {}
  if (data.title) payload.title = data.title
  if (data.composer !== undefined) payload.composer = data.composer
  if (data.arranger !== undefined) payload.arranger = data.arranger
  if (data.difficulty) payload.difficulty = data.difficulty
  if (data.keySignature !== undefined) payload.keySignature = data.keySignature
  if (data.timeSignature !== undefined) payload.timeSignature = data.timeSignature
  if (data.bpm !== undefined) payload.bpm = data.bpm
  if (data.durationSec !== undefined) payload.durationSec = data.durationSec
  if (data.pitchLow !== undefined) payload.pitchLow = data.pitchLow
  if (data.pitchHigh !== undefined) payload.pitchHigh = data.pitchHigh
  if (data.copyright !== undefined) payload.copyright = data.copyright
  if (data.sortWeight !== undefined) payload.sortWeight = data.sortWeight
  if (data.tags !== undefined) {
    payload.tags = data.tags
      .split(',')
      .map((t) => t.trim())
      .filter(Boolean)
  }

  try {
    await patchScore(payload)
    message.success('保存成功')
    emit('update:show', false)
  } catch (err) {
    message.error((err as Error).message || '保存失败')
  }
}
</script>

<template>
  <NDrawer :show="show" :width="480" @update:show="$emit('update:show', $event)">
    <NDrawerContent :title="`编辑：${score?.title ?? ''}`" closable>
      <NForm label-placement="left" label-width="80">
        <NFormItem label="标题" :validation-status="errors.title ? 'error' : undefined" :feedback="errors.title">
          <NInput v-model:value="form.title" placeholder="曲目标题" />
        </NFormItem>
        <NFormItem label="作曲">
          <NInput v-model:value="form.composer" placeholder="作曲者" />
        </NFormItem>
        <NFormItem label="编曲">
          <NInput v-model:value="form.arranger" placeholder="编曲者" />
        </NFormItem>
        <NFormItem label="难度">
          <NSelect
            v-model:value="form.difficulty"
            :options="[...difficultyOptions]"
            placeholder="选择难度"
            clearable
          />
        </NFormItem>

        <NDivider>演奏参数</NDivider>

        <NFormItem label="调号">
          <NInput v-model:value="form.keySignature" placeholder="如 C Major" />
        </NFormItem>
        <NFormItem label="拍号">
          <NInput v-model:value="form.timeSignature" placeholder="如 4/4" />
        </NFormItem>
        <NFormItem label="BPM" :validation-status="errors.bpm ? 'error' : undefined" :feedback="errors.bpm">
          <NInputNumber v-model:value="form.bpm" :min="20" :max="300" placeholder="BPM" style="width: 100%" />
        </NFormItem>
        <NFormItem label="时长(秒)">
          <NInputNumber v-model:value="form.durationSec" :min="0" placeholder="秒" style="width: 100%" />
        </NFormItem>

        <NDivider>其它</NDivider>

        <NFormItem label="版权">
          <NInput v-model:value="form.copyright" placeholder="版权信息" />
        </NFormItem>
        <NFormItem label="排序权重">
          <NInputNumber v-model:value="form.sortWeight" placeholder="数值越小越靠前" style="width: 100%" />
        </NFormItem>
        <NFormItem label="标签">
          <NInput v-model:value="form.tags" placeholder="以逗号分隔，如：古典, 练习曲" />
        </NFormItem>
      </NForm>

      <template #footer>
        <NSpace justify="end">
          <NButton @click="$emit('update:show', false)">取消</NButton>
          <NButton type="primary" :loading="isPending" @click="handleSave">保存</NButton>
        </NSpace>
      </template>
    </NDrawerContent>
  </NDrawer>
</template>
