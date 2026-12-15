import { useQuery, useMutation, useQueryClient } from '@tanstack/vue-query'
import { api } from '@/api'
import type { Score, CreateScoreRequest, PatchScoreRequest } from '@/api'

export function useScores() {
  return useQuery({
    queryKey: ['scores'],
    queryFn: () => api.get<Score[]>('/scores'),
  })
}

export function useScore(scoreId: () => string) {
  return useQuery({
    queryKey: ['score', scoreId],
    queryFn: () => api.get<Score>(`/scores/${scoreId()}`),
    enabled: () => !!scoreId(),
  })
}

export function useCreateScore() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (payload: CreateScoreRequest) => api.post<Score>('/scores', payload),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['scores'] }),
  })
}

export function usePatchScore(scoreId: () => string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (payload: PatchScoreRequest) => api.patch<Score>(`/scores/${scoreId()}`, payload),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['scores'] })
      qc.invalidateQueries({ queryKey: ['score', scoreId] })
    },
  })
}

export function useDeleteScore() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (scoreId: string) => api.delete(`/scores/${scoreId}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['scores'] }),
  })
}

export function usePublishScore() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (scoreId: string) => api.post(`/scores/${scoreId}/publish`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['scores'] })
    },
  })
}

export function useArchiveScore() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (scoreId: string) => api.post(`/scores/${scoreId}/archive`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['scores'] })
    },
  })
}

export function useUploadAudio(scoreId: () => string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (data: { track: string; file: File; offsetMs?: number }) => {
      const form = new FormData()
      form.append('track', data.track)
      form.append('file', data.file)
      if (data.offsetMs !== undefined) {
        form.append('offsetMs', String(data.offsetMs))
      }
      return api.upload(`/scores/${scoreId()}/audio`, form)
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['scores'] })
      qc.invalidateQueries({ queryKey: ['score', scoreId] })
    },
  })
}
