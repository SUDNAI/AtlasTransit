// @vitest-environment jsdom
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import Trend from '../src/components/analytics/CongestionTrendChart.vue'
import SeaLand from '../src/components/analytics/SeaLandCorrelationChart.vue'
import type { PortSeaLandAnalyticsResponse } from '../src/types/api'

const chart = vi.hoisted(() => ({
  setOption:vi.fn(), clear:vi.fn(), resize:vi.fn(), dispose:vi.fn(),
}))
vi.mock('echarts', () => ({ init: () => chart }))
beforeEach(() => {
  setActivePinia(createPinia())
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

function day(metricDate: string, congestionIndex: number) {
  return { metricDate, congestionIndex, activeVessels:10, anchoredVessels:0, berthedVessels:1,
    arrivals:2, departures:3, avgAnchorageWaitMin:0, typeBreakdown:{} }
}

test('single-day data is visible as bars, including when only Houston reports', async () => {
  const view = mount(Trend, { props:{ loading:false, seriesByPort:{
    USHOU:{portCode:'USHOU',series:[day('2024-07-01',71)]},
  } } })
  await flushPromises()
  const config = chart.setOption.mock.lastCall![0]
  expect(config.series[2]).toMatchObject({type:'bar',data:[71]})
  expect(config.series[0].data).toEqual([null])
  expect(config.dataZoom).toEqual([])
  view.unmount()
})

test('multi-day ports share a sorted time axis and gaps stay null', async () => {
  const view = mount(Trend, {props:{loading:false,seriesByPort:{
    USLAX:{portCode:'USLAX',series:[day('2024-07-02',0)]},
    USNYC:{portCode:'USNYC',series:[day('2024-07-01',4.8)]},
  }}})
  await flushPromises()
  const config = chart.setOption.mock.lastCall![0]
  expect(config.xAxis.data).toEqual(['2024-07-01','2024-07-02'])
  expect(config.series[0]).toMatchObject({type:'line',data:[null,0]})
  expect(config.series[1].data).toEqual([4.8,null])
  expect(config.dataZoom).toHaveLength(1)
  view.unmount()
})

test('loading, empty, insufficient series and a genuine zero correlation have distinct labels', async () => {
  const view = mount(SeaLand, {props:{focalPort:'USLAX',loading:true,overview:null,portData:null}})
  const badge = () => view.get('.lag-badge').text()
  expect(badge()).toContain('加载')
  await view.setProps({loading:false})
  expect(badge()).toContain('暂无')
  const portData:PortSeaLandAnalyticsResponse = {
    portCode:'USLAX',startDate:'2024-07-01',endDate:'2024-07-01',
    lagCorrelation:{bestCorrelation:null,bestLagDays:null,lags:[]},
    modeSplit:{railSharePct:0,roadSharePct:100},topCorridors:[],topHubs:[],
    series:[{metricDate:'2024-07-01',seaCongestionIndex:2,landCongestionIndex:3,
      berthedVessels:4,highwayCongestionIndex:3,railUtilizationPct:0,avgGateQueueMin:2,
      peakGateQueueMin:3,railModeSharePct:0,totalFreightVolume:13}],
  }
  await view.setProps({portData})
  await flushPromises()
  expect(badge()).toContain('无法估算')
  expect(chart.setOption.mock.lastCall![0].series[0].showSymbol).toBe(true)
  await view.setProps({portData:{...portData,lagCorrelation:{bestCorrelation:0,bestLagDays:0,lags:[]}}})
  expect(badge()).toContain('r = 0.000')
  view.unmount()
})
