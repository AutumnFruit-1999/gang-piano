<script setup lang="ts">
// @ts-nocheck W0: 旧代码豁免，W2-W5 重写时逐步移除
import { ref, onMounted } from 'vue'

const TOKEN_KEY = 'piano-admin-token'
const token = ref(localStorage.getItem(TOKEN_KEY) || '')
const username = ref('')
const account = ref('admin')
const password = ref('')
const tab = ref('scores')
const scores = ref([])
const jobs = ref([])
const releases = ref([])
const health = ref(null)
const notes = ref('')
const forceFull = ref(false)
const picked = ref([])
const error = ref('')
const busy = ref(false)
const offsets = ref({})
const bitrate = ref('128k')
const sizeInfo = ref(null)
const validations = ref({})
const previews = ref({})
const editing = ref(null)
const editForm = ref({})
const tracks = ['demo', 'accompaniment', 'metronome']
const trackLabel = { demo: '示范', accompaniment: '伴奏', metronome: '节拍器' }

async function api(path, options = {}) {
  const headers = { ...(options.headers || {}) }
  if (token.value) headers.Authorization = 'Bearer ' + token.value
  if (options.body && !(options.body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
  }
  const res = await fetch(path, { ...options, headers })
  if (res.status === 401) {
    token.value = ''
    localStorage.removeItem(TOKEN_KEY)
    throw new Error('登录已过期，请重新登录')
  }
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error(data.detail || ('请求失败 ' + res.status))
  return data
}

async function refreshAll() {
  const [s, j, r, h, estimate, settings] = await Promise.all([
    api('/api/scores'),
    api('/api/import/jobs'),
    api('/api/releases'),
    api('/library/health'),
    api('/api/releases/size-estimate'),
    api('/api/settings')
  ])
  scores.value = s
  jobs.value = j
  releases.value = r
  health.value = h
  sizeInfo.value = estimate
  bitrate.value = settings.audio_bitrate || '128k'
}

async function run(fn) {
  error.value = ''
  busy.value = true
  try {
    await fn()
    await refreshAll()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function login() {
  await run(async () => {
    const data = await api('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username: account.value, password: password.value })
    })
    token.value = data.token
    localStorage.setItem(TOKEN_KEY, data.token)
    username.value = data.username
    password.value = ''
  })
}

async function logout() {
  await run(async () => {
    await api('/api/auth/logout', { method: 'POST' })
    token.value = ''
    localStorage.removeItem(TOKEN_KEY)
  })
}

async function upload() {
  if (!picked.value.length) {
    error.value = '请先选择谱面文件'
    return
  }
  await run(async () => {
    if (picked.value.length === 1) {
      const form = new FormData()
      form.append('file', picked.value[0])
      await api('/api/import/upload', { method: 'POST', body: form })
    } else {
      const form = new FormData()
      for (const f of picked.value) form.append('files', f)
      await api('/api/import/upload-batch', { method: 'POST', body: form })
    }
    picked.value = []
  })
}

function confirmJob(id) {
  run(() => api(`/api/import/jobs/${id}/confirm`, { method: 'POST' }))
}
function deleteJob(id) {
  if (!confirm('确定删除这个导入任务吗？')) return
  run(() => api(`/api/import/jobs/${id}`, { method: 'DELETE' }))
}
function startEdit(s) {
  editing.value = s.id
  editForm.value = {
    title: s.title,
    composer: s.composer,
    arranger: s.arranger || '',
    difficulty: s.difficulty,
    keySignature: s.keySignature,
    timeSignature: s.timeSignature,
    bpm: s.bpm,
    tags: (s.tags || []).join(', '),
    copyright: s.copyright || ''
  }
}
function cancelEdit() { editing.value = null }
function saveEdit(id) {
  const f = editForm.value
  const tags = f.tags.split(/[,，]/).map(t => t.trim()).filter(Boolean)
  run(async () => {
    await api(`/api/scores/${id}`, {
      method: 'PATCH',
      body: JSON.stringify({
        title: f.title, composer: f.composer, arranger: f.arranger || null,
        difficulty: f.difficulty, keySignature: f.keySignature,
        timeSignature: f.timeSignature, bpm: Number(f.bpm), tags, copyright: f.copyright
      })
    })
    editing.value = null
  })
}
function publish(id) {
  run(() => api(`/api/scores/${id}/publish`, { method: 'POST' }))
}
function archive(id) {
  run(() => api(`/api/scores/${id}/archive`, { method: 'POST' }))
}
function removeScore(id) {
  if (!confirm('确定删除这首曲目？')) return
  run(() => api(`/api/scores/${id}`, { method: 'DELETE' }))
}

function streamUrl(id, track) {
  const t = encodeURIComponent(localStorage.getItem(TOKEN_KEY) || '')
  return `/api/scores/${id}/audio/${track}/stream?token=${t}`
}

function uploadTrack(score, track, event) {
  const file = event.target.files[0]
  if (!file) return
  const form = new FormData()
  form.append('track', track)
  form.append('offsetMs', String(score.audio?.offsetMs ?? 0))
  form.append('file', file)
  run(() => api(`/api/scores/${score.id}/audio`, { method: 'POST', body: form }))
  event.target.value = ''
}

function saveOffset(score) {
  const value = Number(offsets.value[score.id] ?? score.audio?.offsetMs ?? 0)
  if (!Number.isFinite(value)) {
    error.value = '延迟必须是整数毫秒'
    return
  }
  run(() => api(`/api/scores/${score.id}/audio`, {
    method: 'PATCH',
    body: JSON.stringify({ offsetMs: value, defaultTrack: score.audio?.defaultTrack || 'demo' })
  }))
}

function saveBitrate() {
  run(() => api('/api/settings', {
    method: 'PATCH',
    body: JSON.stringify({ audio_bitrate: bitrate.value })
  }))
}

async function validate(id) {
  await run(async () => {
    validations.value[id] = await api(`/api/scores/${id}/validate`, { method: 'POST' })
  })
}

async function preview(id) {
  await run(async () => {
    previews.value[id] = await api(`/api/scores/${id}/preview/timeline`)
  })
}
function resolveIssue(id) {
  run(() => api(`/api/validation/${id}`, {
    method: 'PATCH',
    body: JSON.stringify({ resolved: true })
  }))
}

async function exportBackup() {
  await run(async () => {
    const res = await fetch('/api/backup/export', {
      headers: { Authorization: 'Bearer ' + token.value }
    })
    if (!res.ok) throw new Error('备份导出失败')
    const blob = await res.blob()
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = 'piano-backup.zip'
    a.click()
    URL.revokeObjectURL(a.href)
  })
}

function importBackup(event) {
  const file = event.target.files[0]
  if (!file) return
  const form = new FormData()
  form.append('file', file)
  run(() => api('/api/backup/import', { method: 'POST', body: form }))
  event.target.value = ''
}

function build() {
  run(() => api('/api/releases/build', {
    method: 'POST',
    body: JSON.stringify({ notes: notes.value, full: forceFull.value })
  }))
}
function rollback(id) {
  if (!confirm('确定把 App 更新指向这个旧版本？')) return
  run(() => api(`/api/releases/${id}/rollback`, { method: 'POST' }))
}
async function download(id) {
  await run(async () => {
    const res = await fetch(`/api/releases/${id}/download`, {
      headers: { Authorization: 'Bearer ' + token.value }
    })
    if (!res.ok) throw new Error('下载失败')
    const blob = await res.blob()
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = res.headers.get('content-disposition')?.match(/filename="?([^";]+)/)?.[1] || 'library.zip'
    a.click()
    URL.revokeObjectURL(a.href)
  })
}

onMounted(() => {
  if (token.value) {
    refreshAll().catch((e) => { error.value = e.message })
  }
})
</script>

<template>
  <div v-if="!token" style="max-width:400px;margin:12vh auto">
    <div class="card">
      <h2>钢琴曲库后台</h2>
      <p class="muted">单管理员登录，默认账号 admin / admin123</p>
      <div class="row">
        <input v-model="account" placeholder="账号" style="flex:1" />
        <input v-model="password" type="password" placeholder="密码" style="flex:1" @keyup.enter="login" />
      </div>
      <div style="margin-top:14px">
        <button :disabled="busy" @click="login">登录</button>
      </div>
      <p v-if="error" class="error">{{ error }}</p>
    </div>
  </div>

  <div v-else style="max-width:960px;margin:0 auto;padding:20px">
    <div class="spread">
      <div>
        <h2 style="margin:0">钢琴曲库后台</h2>
        <p class="muted">
          当前版本 {{ health?.versionCode ?? '-' }} · 曲库 ID {{ health?.libraryId || '-' }} · {{ username }}
        </p>
      </div>
      <button class="secondary" :disabled="busy" @click="logout">退出</button>
    </div>

    <div class="row" style="margin:12px 0">
      <button :class="tab === 'scores' ? '' : 'secondary'" @click="tab = 'scores'">曲目</button>
      <button :class="tab === 'import' ? '' : 'secondary'" @click="tab = 'import'">导入</button>
      <button :class="tab === 'release' ? '' : 'secondary'" @click="tab = 'release'">发布</button>
    </div>

    <p v-if="error" class="error">{{ error }}</p>

    <div v-if="tab === 'scores'">
      <div v-if="!scores.length" class="card muted">还没有曲目，去「导入」上传一份 MusicXML。</div>
      <div v-for="s in scores" :key="s.id" class="card">
        <div class="spread">
          <div>
            <strong>{{ s.title }}</strong>
            <span class="muted"> · {{ s.composer }}</span>
          </div>
          <span class="muted">{{ s.status }}</span>
        </div>

        <!-- 编辑表单 -->
        <div v-if="editing === s.id" style="margin:12px 0;padding:12px;background:#f8f9fa;border-radius:8px">
          <div style="display:grid;grid-template-columns:80px 1fr;gap:8px;align-items:center">
            <label>标题</label>
            <input v-model="editForm.title" />
            <label>作曲</label>
            <input v-model="editForm.composer" />
            <label>编曲</label>
            <input v-model="editForm.arranger" placeholder="可选" />
            <label>难度</label>
            <select v-model="editForm.difficulty">
              <option value="beginner">入门</option>
              <option value="intermediate">中级</option>
              <option value="advanced">高级</option>
            </select>
            <label>调性</label>
            <input v-model="editForm.keySignature" />
            <label>拍号</label>
            <input v-model="editForm.timeSignature" />
            <label>BPM</label>
            <input v-model="editForm.bpm" type="number" />
            <label>标签</label>
            <input v-model="editForm.tags" placeholder="用逗号分隔，如：古典, 入门, 双手" />
            <label>版权</label>
            <input v-model="editForm.copyright" />
          </div>
          <div class="row" style="margin-top:10px">
            <button :disabled="busy" @click="saveEdit(s.id)">保存</button>
            <button class="secondary" @click="cancelEdit">取消</button>
          </div>
        </div>

        <p v-else class="muted">
          {{ s.bpm }} BPM · {{ s.durationSec }} 秒 · 音符 {{ s.pitchLow }}–{{ s.pitchHigh }} ·
          指法 {{ s.hasFingering ? '有' : '无' }} / 踏板 {{ s.hasPedal ? '有' : '无' }}
          <span v-if="s.tags?.length"> · 标签：{{ s.tags.join(', ') }}</span>
        </p>
        <div class="row">
          <button :disabled="busy" @click="publish(s.id)">发布</button>
          <button class="secondary" :disabled="busy" @click="startEdit(s)">编辑</button>
          <button class="secondary" :disabled="busy" @click="archive(s.id)">归档</button>
          <button class="secondary" :disabled="busy" @click="validate(s.id)">校验</button>
          <button class="secondary" :disabled="busy" @click="preview(s.id)">预览</button>
          <button class="danger" :disabled="busy" @click="removeScore(s.id)">删除</button>
        </div>

        <div v-if="validations[s.id]" style="margin-top:10px">
          <p v-if="!validations[s.id].length" class="ok">校验通过，没有待处理问题。</p>
          <div v-for="issue in validations[s.id]" :key="issue.id" class="row">
            <span :class="issue.level === 'error' ? 'error' : 'muted'">{{ issue.message }}</span>
            <button class="secondary" :disabled="busy" @click="resolveIssue(issue.id)">标记已解决</button>
          </div>
        </div>
        <p v-if="previews[s.id]" class="muted">
          时间轴：{{ previews[s.id].notes.length }} 个音符 · {{ previews[s.id].measures.length }} 小节 ·
          {{ previews[s.id].durationSec }} 秒
        </p>

        <details style="margin-top:12px">
          <summary style="cursor:pointer;color:#2563eb">音频管理（上传自动转 AAC/M4A）</summary>
          <div v-for="track in tracks" :key="track" style="margin-top:10px;border-top:1px solid #eee;padding-top:10px">
            <div class="row">
              <strong style="min-width:64px">{{ trackLabel[track] }}</strong>
              <input type="file" accept="audio/*" :disabled="busy" @change="e => uploadTrack(s, track, e)" />
              <span v-if="s.audio?.[track]" class="ok">
                已上传 · {{ s.audio.durationSec ? s.audio.durationSec + ' 秒' : '' }} · {{ s.audio.bitrate || '' }}
              </span>
              <span v-else class="muted">未上传</span>
            </div>
            <audio v-if="s.audio?.[track]" controls preload="none" :src="streamUrl(s.id, track)" style="width:100%;margin-top:8px" />
          </div>
          <div class="row" style="margin-top:12px">
            <span class="muted">音频延迟（毫秒）</span>
            <input
              type="number"
              style="width:110px"
              :value="s.audio?.offsetMs ?? 0"
              @input="e => offsets[s.id] = e.target.value"
            />
            <button class="secondary" :disabled="busy" @click="saveOffset(s)">保存对齐</button>
          </div>
        </details>
      </div>
    </div>

    <div v-else-if="tab === 'import'">
      <div class="card">
        <div class="row">
          <input type="file" accept=".musicxml,.xml,.mid,.midi" multiple @change="e => picked = [...e.target.files]" />
          <button :disabled="busy || !picked.length" @click="upload">上传并解析</button>
        </div>
        <p class="muted">支持 .musicxml / .xml / .mid / .midi，可多选。解析结果先落到导入任务，确认后才生成曲目。</p>
      </div>
      <div v-for="j in jobs" :key="j.id" class="card">
        <div class="spread">
          <strong>{{ j.filename }}</strong>
          <span :class="j.status === 'failed' ? 'error' : 'ok'">{{ j.status }}</span>
        </div>
        <p v-if="j.error" class="error">{{ j.error }}</p>
        <p v-else-if="j.parsed" class="muted">
          {{ j.parsed.title }} · {{ j.parsed.notes }} 个音符 · {{ j.parsed.measures }} 小节 ·
          {{ j.parsed.duration_sec }} 秒
        </p>
        <div class="row" style="gap: 8px;">
          <button v-if="j.status === 'parsed'" :disabled="busy" @click="confirmJob(j.id)">确认为曲目</button>
          <button class="secondary" :disabled="busy" @click="deleteJob(j.id)">删除</button>
        </div>
      </div>
    </div>

    <div v-else>
      <div class="card">
        <div class="row">
          <span class="muted">音频码率</span>
          <input v-model="bitrate" style="width:100px" />
          <button class="secondary" :disabled="busy" @click="saveBitrate">保存码率</button>
          <span class="muted">
            当前包 {{ sizeInfo ? (sizeInfo.totalBytes / 1048576).toFixed(2) : '-' }} MB ·
            音频占比 {{ sizeInfo ? Math.round(sizeInfo.audioRatio * 100) : 0 }}% ·
            预警阈值 {{ sizeInfo?.warnThresholdMb ?? '-' }} MB
          </span>
          <span v-if="sizeInfo?.overThreshold" class="error">超过体积预警，建议降低码率</span>
        </div>
      </div>
      <div class="card">
        <div class="row">
          <input v-model="notes" placeholder="本次发布说明" style="flex:1" />
          <label class="muted" style="display:flex;align-items:center;gap:6px">
            <input v-model="forceFull" type="checkbox" style="width:auto" />
            强制全量
          </label>
          <button :disabled="busy" @click="build">构建曲库包</button>
        </div>
        <p class="muted">首次构建 full 包，之后构建累积 patch 包并更新 manifest。曲库出现不一致时勾「强制全量」重发。</p>
      </div>
      <div class="card">
        <div class="row">
          <button class="secondary" :disabled="busy" @click="exportBackup">导出备份</button>
          <input type="file" accept=".zip" :disabled="busy" @change="importBackup" />
          <span class="muted">备份含数据库、曲目文件、manifest 与已发布包。</span>
        </div>
      </div>
      <div v-for="r in releases" :key="r.id" class="card">
        <div class="spread">
          <strong>v{{ r.versionCode }} · {{ r.type }}</strong>
          <span v-if="r.active" class="ok">当前生效</span>
          <span class="muted">{{ r.createdAt }}</span>
        </div>
        <p class="muted">{{ r.package }} · {{ r.notes || '无说明' }}</p>
        <div class="row">
          <button class="secondary" :disabled="busy" @click="download(r.id)">下载</button>
          <button class="secondary" :disabled="busy" @click="rollback(r.id)">回滚到此版本</button>
        </div>
      </div>
    </div>
  </div>
</template>
