<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  NModal,
  NCard,
  NForm,
  NFormItem,
  NInput,
  NButton,
  NSpace,
  useMessage,
} from 'naive-ui'
import { api } from '@/api'
import { useAuthStore } from '@/stores/auth'

const props = defineProps<{ show: boolean }>()
const emit = defineEmits<{ 'update:show': [value: boolean] }>()

const router = useRouter()
const auth = useAuthStore()
const message = useMessage()

const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const loading = ref(false)

watch(
  () => props.show,
  (visible) => {
    if (visible) {
      currentPassword.value = ''
      newPassword.value = ''
      confirmPassword.value = ''
    }
  },
)

function close() {
  if (!loading.value) emit('update:show', false)
}

async function handleSubmit() {
  if (!currentPassword.value) {
    message.warning('请输入当前密码')
    return
  }
  if (newPassword.value.length < 8) {
    message.warning('新密码至少 8 位')
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    message.warning('两次输入的新密码不一致')
    return
  }

  loading.value = true
  try {
    await api.post('/auth/change-password', {
      currentPassword: currentPassword.value,
      newPassword: newPassword.value,
    })
    message.success('密码已修改，请重新登录')
    emit('update:show', false)
    auth.clearSession()
    router.push('/login')
  } catch (err) {
    message.error((err as Error).message || '修改密码失败')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <NModal
    :show="show"
    :mask-closable="!loading"
    :close-on-esc="!loading"
    @update:show="close"
  >
    <NCard title="修改密码" :bordered="false" style="width: 420px; max-width: 90vw">
      <NForm @submit.prevent="handleSubmit">
        <NFormItem label="当前密码">
          <NInput
            v-model:value="currentPassword"
            type="password"
            show-password-on="click"
            placeholder="请输入当前密码"
          />
        </NFormItem>
        <NFormItem label="新密码">
          <NInput
            v-model:value="newPassword"
            type="password"
            show-password-on="click"
            placeholder="至少 8 位"
          />
        </NFormItem>
        <NFormItem label="确认新密码">
          <NInput
            v-model:value="confirmPassword"
            type="password"
            show-password-on="click"
            @keyup.enter="handleSubmit"
          />
        </NFormItem>
      </NForm>

      <template #footer>
        <NSpace justify="end">
          <NButton :disabled="loading" @click="close">取消</NButton>
          <NButton type="primary" :loading="loading" @click="handleSubmit">
            确认修改
          </NButton>
        </NSpace>
      </template>
    </NCard>
  </NModal>
</template>
