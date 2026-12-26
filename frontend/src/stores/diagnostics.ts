import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api } from '../api'
import type {
  BottleneckDiagnosticsResponse,
  CausalDiagnosticsResponse,
  FaultSimulationRequest,
  FaultSimulationResponse,
  IncidentDiagnosticsResponse,
  PortCode,
} from '../types/api'
import { useToastStore } from './toast'

export type DiagnosticsTab = 'causal' | 'bottlenecks' | 'resilience'

export const useDiagnosticsStore = defineStore('diagnostics', () => {
  const focalPort = ref<PortCode>('USLAX')
  const startDate = ref('2024-06-01')
  const endDate = ref('2024-08-31')
  const activeTab = ref<DiagnosticsTab>('causal')

  const causalData = ref<CausalDiagnosticsResponse | null>(null)
  const bottleneckData = ref<BottleneckDiagnosticsResponse | null>(null)
  const incidentData = ref<IncidentDiagnosticsResponse | null>(null)
  const simulationResult = ref<FaultSimulationResponse | null>(null)

  const loadingCausal = ref(false)
  const loadingBottlenecks = ref(false)
  const loadingIncidents = ref(false)
  const runningSimulation = ref(false)
  const error = ref('')

  async function fetchAll(): Promise<void> {
    error.value = ''
    loadingCausal.value = true
    loadingBottlenecks.value = true
    loadingIncidents.value = true
    try {
      const [causal, bottlenecks, incidents] = await Promise.all([
        api.getCausalDiagnostics(focalPort.value, startDate.value, endDate.value),
        api.getBottleneckDiagnostics(focalPort.value, startDate.value, endDate.value),
        api.getIncidentDiagnostics(focalPort.value, startDate.value, endDate.value),
      ])
      causalData.value = causal
      bottleneckData.value = bottlenecks
      incidentData.value = incidents
    } catch (err) {
      const msg = err instanceof Error ? err.message : '诊断中心数据加载失败'
      error.value = msg
      useToastStore().push(msg, 'error')
    } finally {
      loadingCausal.value = false
      loadingBottlenecks.value = false
      loadingIncidents.value = false
    }
  }

  async function runSimulation(req: Omit<FaultSimulationRequest, 'portCode' | 'startDate' | 'endDate'>): Promise<void> {
    runningSimulation.value = true
    error.value = ''
    try {
      simulationResult.value = await api.runFaultSimulation({
        ...req,
        portCode: focalPort.value,
        startDate: startDate.value,
        endDate: endDate.value,
      })
    } catch (err) {
      const msg = err instanceof Error ? err.message : '故障推演计算失败'
      error.value = msg
      useToastStore().push(msg, 'error')
    } finally {
      runningSimulation.value = false
    }
  }

  function setFocalPort(code: PortCode): void {
    if (focalPort.value === code) return
    focalPort.value = code
    simulationResult.value = null
    void fetchAll()
  }

  return {
    focalPort,
    startDate,
    endDate,
    activeTab,
    causalData,
    bottleneckData,
    incidentData,
    simulationResult,
    loadingCausal,
    loadingBottlenecks,
    loadingIncidents,
    runningSimulation,
    error,
    fetchAll,
    runSimulation,
    setFocalPort,
  }
})
