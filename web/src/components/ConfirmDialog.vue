<script setup lang="ts">
import { ref, computed } from 'vue'
import { NModal, NCard, NButton, NInput, NSpace } from 'naive-ui'

export interface ConfirmDialogProps {
  /** 对话框标题 */
  title: string
  /** 危险操作描述，支持多行 */
  message: string
  /** 确认按钮文字 */
  confirmText?: string
  /** 需要用户输入的确认词（如删除目标名称），为空则无需输入 */
  confirmWord?: string
  /** 确认词提示文案 */
  confirmWordHint?: string
  /** 是否显示 */
  show: boolean
  /** 是否为危险操作（红色确认按钮） */
  danger?: boolean
  /** 加载中状态 */
  loading?: boolean
}

const props = withDefaults(defineProps<ConfirmDialogProps>(), {
  confirmText: '确认',
  confirmWord: '',
  confirmWordHint: '',
  danger: true,
  loading: false,
})

const emit = defineEmits<{
  'update:show': [value: boolean]
  confirm: []
  cancel: []
}>()

const inputValue = ref('')

const canConfirm = computed(() => {
  if (!props.confirmWord) return true
  return inputValue.value === props.confirmWord
})

function handleConfirm() {
  if (!canConfirm.value) return
  emit('confirm')
}

function handleClose() {
  inputValue.value = ''
  emit('update:show', false)
  emit('cancel')
}
</script>

<template>
  <NModal :show="show" :mask-closable="false" @update:show="handleClose">
    <NCard
      :title="title"
      :bordered="false"
      style="width: 460px; max-width: 90vw"
      role="dialog"
      :aria-modal="true"
    >
      <p style="white-space: pre-wrap; margin-bottom: 1rem">{{ message }}</p>

      <div v-if="confirmWord" style="margin-bottom: 1rem">
        <p style="font-size: 0.875rem; color: var(--color-text-secondary); margin-bottom: 0.5rem">
          {{ confirmWordHint || `请输入「${confirmWord}」以确认操作` }}
        </p>
        <NInput
          v-model:value="inputValue"
          :placeholder="confirmWord"
          @keyup.enter="handleConfirm"
        />
      </div>

      <template #footer>
        <NSpace justify="end">
          <NButton :disabled="loading" @click="handleClose">取消</NButton>
          <NButton
            :type="danger ? 'error' : 'primary'"
            :disabled="!canConfirm"
            :loading="loading"
            @click="handleConfirm"
          >
            {{ confirmText }}
          </NButton>
        </NSpace>
      </template>
    </NCard>
  </NModal>
</template>
