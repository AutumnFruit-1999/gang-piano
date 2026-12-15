import { useQuery, useMutation, useQueryClient } from '@tanstack/vue-query'
import { api } from '@/api'
import type { ImportJob } from '@/api'

export function useImportJobs() {
  return useQuery({
    queryKey: ['import-jobs'],
    queryFn: () => api.get<ImportJob[]>('/import/jobs'),
  })
}

export function useImportUpload() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return api.upload<ImportJob>('/import/upload', form)
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: ['import-jobs'] }),
  })
}

export function useImportBatchUpload() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (files: File[]) => {
      const form = new FormData()
      for (const f of files) form.append('files', f)
      return api.upload<ImportJob[]>('/import/batch', form)
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: ['import-jobs'] }),
  })
}

export function useConfirmJob() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (jobId: string) => api.post(`/import/jobs/${jobId}/confirm`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['import-jobs'] })
      qc.invalidateQueries({ queryKey: ['scores'] })
    },
  })
}

export function useDeleteJob() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (jobId: string) => api.delete(`/import/jobs/${jobId}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['import-jobs'] }),
  })
}
