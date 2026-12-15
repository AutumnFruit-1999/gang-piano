<script setup lang="ts">
import { useQuery } from '@tanstack/vue-query'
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
</script>

<template>
  <div>
    <h2>曲目管理</h2>
    <p v-if="isLoading">加载中...</p>
    <p v-else-if="error" class="error">{{ (error as Error).message }}</p>
    <table v-else-if="scores?.length">
      <thead>
        <tr>
          <th>标题</th>
          <th>作曲</th>
          <th>难度</th>
          <th>状态</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="s in scores" :key="s.id">
          <td>{{ s.title }}</td>
          <td>{{ s.composer }}</td>
          <td>{{ s.difficulty }}</td>
          <td>{{ s.status }}</td>
        </tr>
      </tbody>
    </table>
    <p v-else>暂无曲目</p>
  </div>
</template>

<style scoped>
.error {
  color: #c20c0c;
}

table {
  width: 100%;
  border-collapse: collapse;
}

th,
td {
  padding: 0.5rem;
  text-align: left;
  border-bottom: 1px solid #eee;
}

th {
  font-weight: 600;
  background: #fafafa;
}
</style>
