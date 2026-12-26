import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, type JobEventSubscription } from '../api'
import type {
  AsyncJobItem,
  BookmarkItem,
  CreateBookmarkRequest,
  CreateGeofenceRequest,
  ExportJobRequest,
  GeofenceItem,
  GeofenceScanJobRequest,
  LandRecomputeJobRequest,
  PortCallRecomputeJobRequest,
  PortCode,
} from '../types/api'
import { useAuthStore } from './auth'
import { useToastStore } from './toast'

export const useWorkspaceStore = defineStore('workspace', () => {
  const geofences = ref<GeofenceItem[]>([])
  const bookmarks = ref<BookmarkItem[]>([])
  const jobs = ref<AsyncJobItem[]>([])
  const jobMessages = ref<Record<string, string>>({})
  const jobHeartbeats = ref<Record<string, string>>({})

  const loadingGeofences = ref(false)
  const loadingBookmarks = ref(false)
  const loadingJobs = ref(false)

  const subscriptions = new Map<string, JobEventSubscription>()

  const activeJobsCount = computed(() =>
    jobs.value.filter((j) => j.status === 'PENDING' || j.status === 'RUNNING').length,
  )

  function clearAll(): void {
    for (const sub of subscriptions.values()) {
      sub.close()
    }
    subscriptions.clear()
    geofences.value = []
    bookmarks.value = []
    jobs.value = []
    jobMessages.value = {}
    jobHeartbeats.value = {}
  }

  async function loadAll(): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) return
    await Promise.all([fetchGeofences(), fetchBookmarks(), fetchJobs()])
  }

  async function fetchGeofences(portCode?: PortCode): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) return
    loadingGeofences.value = true
    try {
      geofences.value = await api.listGeofences(portCode)
    } finally {
      loadingGeofences.value = false
    }
  }

  async function createGeofence(body: CreateGeofenceRequest): Promise<GeofenceItem> {
    const created = await api.createGeofence(body)
    geofences.value = [created, ...geofences.value]
    useToastStore().push(`电子围栏「${created.name}」已保存`, 'success')
    return created
  }

  async function deleteGeofence(id: number): Promise<void> {
    await api.deleteGeofence(id)
    geofences.value = geofences.value.filter((g) => g.id !== id)
    useToastStore().push('已删除电子围栏', 'info')
  }

  async function fetchBookmarks(): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) return
    loadingBookmarks.value = true
    try {
      bookmarks.value = await api.listBookmarks()
    } finally {
      loadingBookmarks.value = false
    }
  }

  async function createBookmark(body: CreateBookmarkRequest): Promise<BookmarkItem> {
    const created = await api.createBookmark(body)
    bookmarks.value = [created, ...bookmarks.value]
    useToastStore().push(`书签「${created.title}」已收藏`, 'success')
    return created
  }

  async function deleteBookmark(id: number): Promise<void> {
    await api.deleteBookmark(id)
    bookmarks.value = bookmarks.value.filter((b) => b.id !== id)
    useToastStore().push('已移除书签', 'info')
  }

  async function fetchJobs(page = 1, size = 20): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) return
    loadingJobs.value = true
    try {
      const res = await api.listJobs(page, size)
      jobs.value = res.items
      for (const job of res.items) {
        if (job.status === 'PENDING' || job.status === 'RUNNING') {
          ensureSubscribed(job.jobId)
        }
      }
    } finally {
      loadingJobs.value = false
    }
  }

  function ensureSubscribed(jobId: string): void {
    if (subscriptions.has(jobId)) return
    const sub = api.subscribeJobEvents(jobId, {
      onProgress: (ev) => {
        updateJobState(jobId, { status: ev.status, progressPct: ev.progressPct })
        if (ev.message) {
          jobMessages.value = { ...jobMessages.value, [jobId]: ev.message }
        }
      },
      onHeartbeat: (hb) => {
        jobHeartbeats.value = { ...jobHeartbeats.value, [jobId]: hb.ts }
      },
      onCompleted: (ev) => {
        updateJobState(jobId, {
          status: 'COMPLETED',
          progressPct: 100,
          resultSummary: ev.resultSummary,
          finishedAt: new Date().toISOString().replace('.000Z', 'Z'),
        })
        jobMessages.value = { ...jobMessages.value, [jobId]: '任务处理完成' }
        subscriptions.delete(jobId)
        useToastStore().push('异步任务已完成，可查看摘要或下载产物', 'success')
      },
      onFailed: (ev) => {
        updateJobState(jobId, {
          status: 'FAILED',
          progressPct: ev.progressPct,
          errorMessage: ev.errorMessage,
          finishedAt: new Date().toISOString().replace('.000Z', 'Z'),
        })
        subscriptions.delete(jobId)
        useToastStore().push(`任务失败：${ev.errorMessage}`, 'error')
      },
      onError: () => {
        subscriptions.delete(jobId)
      },
    })
    subscriptions.set(jobId, sub)
  }

  function updateJobState(jobId: string, patch: Partial<AsyncJobItem>): void {
    const idx = jobs.value.findIndex((j) => j.jobId === jobId)
    if (idx >= 0) {
      jobs.value[idx] = { ...jobs.value[idx]!, ...patch }
    }
  }

  async function submitGeofenceScan(body: GeofenceScanJobRequest): Promise<AsyncJobItem> {
    const created = await api.submitGeofenceScan(body)
    const item: AsyncJobItem = {
      jobId: created.jobId,
      jobType: created.jobType,
      status: created.status,
      progressPct: created.progressPct,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt: created.createdAt,
      finishedAt: null,
    }
    jobs.value = [item, ...jobs.value.filter((j) => j.jobId !== item.jobId)]
    jobMessages.value = { ...jobMessages.value, [item.jobId]: '任务已入队，等待 SSE 调度...' }
    ensureSubscribed(item.jobId)
    useToastStore().push('已提交电子围栏空间扫描任务', 'info')
    return item
  }

  async function submitExport(body: ExportJobRequest): Promise<AsyncJobItem> {
    const created = await api.submitExport(body)
    const item: AsyncJobItem = {
      jobId: created.jobId,
      jobType: created.jobType,
      status: created.status,
      progressPct: created.progressPct,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt: created.createdAt,
      finishedAt: null,
    }
    jobs.value = [item, ...jobs.value.filter((j) => j.jobId !== item.jobId)]
    jobMessages.value = { ...jobMessages.value, [item.jobId]: '正在调度异步数据导出...' }
    ensureSubscribed(item.jobId)
    useToastStore().push('已提交数据导出任务', 'info')
    return item
  }

  async function submitPortCallRecompute(body: PortCallRecomputeJobRequest): Promise<AsyncJobItem> {
    const created = await api.submitPortCallRecompute(body)
    const item: AsyncJobItem = {
      jobId: created.jobId,
      jobType: created.jobType,
      status: created.status,
      progressPct: created.progressPct,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt: created.createdAt,
      finishedAt: null,
    }
    jobs.value = [item, ...jobs.value.filter((j) => j.jobId !== item.jobId)]
    jobMessages.value = { ...jobMessages.value, [item.jobId]: '正在抢占重算分布式锁...' }
    ensureSubscribed(item.jobId)
    useToastStore().push('已提交 Port Call 状态机重算任务', 'info')
    return item
  }

  async function submitLandRecompute(body: LandRecomputeJobRequest): Promise<AsyncJobItem> {
    const created = await api.submitLandRecompute(body)
    const item: AsyncJobItem = {
      jobId: created.jobId,
      jobType: created.jobType,
      status: created.status,
      progressPct: created.progressPct,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt: created.createdAt,
      finishedAt: null,
    }
    jobs.value = [item, ...jobs.value.filter((j) => j.jobId !== item.jobId)]
    jobMessages.value = { ...jobMessages.value, [item.jobId]: '正在抢占陆路重算分布式锁...' }
    ensureSubscribed(item.jobId)
    useToastStore().push('已提交陆路集疏运日级指标重算任务', 'info')
    return item
  }

  async function downloadArtifact(jobId: string): Promise<void> {
    try {
      await api.downloadJobArtifact(jobId)
      useToastStore().push('已触发产物文件下载', 'success')
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '产物下载失败', 'error')
    }
  }

  return {
    geofences,
    bookmarks,
    jobs,
    jobMessages,
    jobHeartbeats,
    loadingGeofences,
    loadingBookmarks,
    loadingJobs,
    activeJobsCount,
    clearAll,
    loadAll,
    fetchGeofences,
    createGeofence,
    deleteGeofence,
    fetchBookmarks,
    createBookmark,
    deleteBookmark,
    fetchJobs,
    submitGeofenceScan,
    submitExport,
    submitPortCallRecompute,
    submitLandRecompute,
    downloadArtifact,
  }
})
