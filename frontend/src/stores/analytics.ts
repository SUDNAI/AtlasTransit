import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api } from '../api'
import type {
  AnalyticsOverviewResponse,
  PageResult,
  PortCallItem,
  PortCode,
  PortDailyMetricsResponse,
  PortSeaLandAnalyticsResponse,
  SeaLandOverviewResponse,
  StayType,
  VesselCategory,
} from '../types/api'
import { useToastStore } from './toast'

export const useAnalyticsStore = defineStore('analytics', () => {
  const startDate = ref('2024-06-01')
  const endDate = ref('2024-08-31')
  const focalPort = ref<PortCode>('USLAX')

  const overview = ref<AnalyticsOverviewResponse | null>(null)
  const dailySeriesByPort = ref<Partial<Record<PortCode, PortDailyMetricsResponse>>>({})
  const portCalls = ref<PageResult<PortCallItem> | null>(null)
  const seaLandOverview = ref<SeaLandOverviewResponse | null>(null)
  const portSeaLand = ref<PortSeaLandAnalyticsResponse | null>(null)
  const loadingSeaLand = ref(false)

  const stayTypeFilter = ref<StayType | ''>('')
  const categoryFilter = ref<VesselCategory | ''>('')
  const sortBy = ref<'enteredAt' | 'anchorageWaitMin' | 'berthStayMin'>('enteredAt')
  const sortDir = ref<'asc' | 'desc'>('desc')
  const page = ref(1)
  const size = ref(15)

  const loadingOverview = ref(false)
  const loadingCalls = ref(false)
  const error = ref('')

  async function fetchAll(): Promise<void> {
    loadingOverview.value = true
    error.value = ''
    try {
      const [ov, laxDaily, nycDaily, houDaily] = await Promise.all([
        api.getAnalyticsOverview(startDate.value, endDate.value),
        api.getPortDailyMetrics('USLAX', startDate.value, endDate.value),
        api.getPortDailyMetrics('USNYC', startDate.value, endDate.value),
        api.getPortDailyMetrics('USHOU', startDate.value, endDate.value),
      ])
      overview.value = ov
      dailySeriesByPort.value = {
        USLAX: laxDaily,
        USNYC: nycDaily,
        USHOU: houDaily,
      }
      await Promise.all([fetchPortCalls(), fetchSeaLand()])
    } catch (err) {
      const msg = err instanceof Error ? err.message : '港口拥堵分析数据加载失败'
      error.value = msg
      useToastStore().push(msg, 'error')
    } finally {
      loadingOverview.value = false
    }
  }

  async function fetchPortCalls(): Promise<void> {
    loadingCalls.value = true
    try {
      portCalls.value = await api.getPortCalls({
        portCode: focalPort.value,
        start: `${startDate.value}T00:00:00Z`,
        end: `${endDate.value}T23:59:59Z`,
        stayType: stayTypeFilter.value || undefined,
        category: categoryFilter.value || undefined,
        sortBy: sortBy.value,
        sortDir: sortDir.value,
        page: page.value,
        size: size.value,
      })
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '停泊明细查询失败', 'error')
    } finally {
      loadingCalls.value = false
    }
  }

  async function fetchSeaLand(): Promise<void> {
    loadingSeaLand.value = true
    try {
      const [slOv, slPort] = await Promise.all([
        api.getSeaLandOverview(startDate.value, endDate.value),
        api.getPortSeaLandAnalytics(focalPort.value, startDate.value, endDate.value),
      ])
      seaLandOverview.value = slOv
      portSeaLand.value = slPort
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '海陆联动分析数据加载失败', 'error')
    } finally {
      loadingSeaLand.value = false
    }
  }

  async function setFocalPort(portCode: PortCode): Promise<void> {
    focalPort.value = portCode
    page.value = 1
    await Promise.all([fetchPortCalls(), fetchSeaLand()])
  }

  return {
    startDate,
    endDate,
    focalPort,
    overview,
    dailySeriesByPort,
    portCalls,
    seaLandOverview,
    portSeaLand,
    loadingSeaLand,
    stayTypeFilter,
    categoryFilter,
    sortBy,
    sortDir,
    page,
    size,
    loadingOverview,
    loadingCalls,
    error,
    fetchAll,
    fetchPortCalls,
    fetchSeaLand,
    setFocalPort,
  }
})
