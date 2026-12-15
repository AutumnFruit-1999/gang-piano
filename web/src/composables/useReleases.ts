import { useQuery, useMutation, useQueryClient } from '@tanstack/vue-query'
import { api } from '@/api'
import type { Release } from '@/api'

export function useReleases() {
  return useQuery({
    queryKey: ['releases'],
    queryFn: () => api.get<Release[]>('/releases'),
  })
}

export function useRelease(releaseId: () => number) {
  return useQuery({
    queryKey: ['release', releaseId],
    queryFn: () => api.get<Release & { snapshot?: Record<string, unknown> }>(`/releases/${releaseId()}`),
    enabled: () => releaseId() > 0,
  })
}

export function useBuildRelease() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (payload?: { notes?: string; full?: boolean }) => api.post('/releases/build', payload),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['releases'] }),
  })
}

export function useRollbackRelease() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (releaseId: number) => api.post(`/releases/${releaseId}/rollback`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['releases'] }),
  })
}
