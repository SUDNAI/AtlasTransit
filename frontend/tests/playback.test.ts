// @vitest-environment jsdom
import { mount } from '@vue/test-utils'
import { afterEach, expect, test, vi } from 'vitest'
import { usePlaybackInterpolation } from '../src/composables/usePlaybackInterpolation'
import Timeline from '../src/components/playback/PlaybackTimeline.vue'

const start = Date.parse('2024-07-01T12:00:00Z')
const props = { isPlaying:false, speedMultiplier:5 as const, currentEpochMs:start, startEpochMs:start,
  endEpochMs:start+600000, currentFrameIndex:0, totalFrames:3, bucketSeconds:300,
  timezone:'America/Los_Angeles', stats:{activeCount:2,movingCount:1,anchoredCount:1} }
const cleanups: (() => void)[] = []
afterEach(() => { for (const fn of cleanups.splice(0)) fn() })

function timeline() {
  const w = mount(Timeline, { props })
  cleanups.push(() => w.unmount())
  return w
}

test('timeline disables playback without a second frame', async () => {
  const w = timeline()
  await w.setProps({ totalFrames:1 })
  expect(w.get('.play-btn').attributes()).toHaveProperty('disabled')
  expect(w.get('input').attributes()).toHaveProperty('disabled')
  await w.setProps({ totalFrames:0 })
  expect(w.get('[aria-label="下一时间桶"]').attributes()).toHaveProperty('disabled')
  expect(w.text()).toContain('帧 0/0')
})

test('scrubbing and stepping emit absolute UTC and signed deltas', async () => {
  const w = timeline()
  await w.get('input').setValue('250')
  expect(w.emitted('seekEpoch')).toEqual([[start+150000]])
  await w.get('[aria-label="上一时间桶"]').trigger('click')
  await w.get('[aria-label="下一时间桶"]').trigger('click')
  expect(w.emitted('step')).toEqual([[-1],[1]])
})

test('timeline switches play state and maps speed buttons to numbers', async () => {
  const w = timeline()
  await w.get('.play-btn').trigger('click')
  expect(w.emitted('togglePlay')).toHaveLength(1)
  await w.setProps({ isPlaying:true })
  expect(w.get('.play-btn').text()).toBe('暂停')
  await w.findAll('.speed-btn').at(-1)!.trigger('click')
  expect(w.emitted('setSpeed')).toEqual([[15]])
})

function replay() {
  const draw = vi.fn()
  let vm!: ReturnType<typeof usePlaybackInterpolation>
  const w = mount({ setup() { vm = usePlaybackInterpolation(draw); return () => null } })
  cleanups.push(() => w.unmount())
  vm.setDataset({ portCode:'USLAX', start:'2024-07-01T12:00:00Z', end:'2024-07-01T12:10:00Z',
    bucketSeconds:300, pointSchema:['mmsi','lon','lat','sog','cog','heading','navStatus'], vessels:{}, frames:[
    { ts:'2024-07-01T12:00:00Z', points:[[101,-118,33,2,350,null,0],[102,-117,34,0,null,null,1]] },
    { ts:'2024-07-01T12:05:00Z', points:[[103,-111,35,1,90,null,0],[101,-116,34,4,10,null,0]] },
  ] })
  return { vm, draw }
}

test('interpolation follows vessel identity and crosses north via the short arc', () => {
  const {vm,draw} = replay()
  vm.seekToEpoch(start+150000)
  const [moving,still] = draw.mock.lastCall!
  expect(moving.features).toHaveLength(1)
  expect(moving.features[0].properties).toMatchObject({mmsi:101,rotation:0,sog:3})
  expect(moving.features[0].geometry.coordinates).toEqual([-117,33.5])
  expect(still.features[0].properties.mmsi).toBe(102)
  expect(vm.progressRatio.value).toBe(0.5)
})

test('selection moves a stationary symbol without counting it as moving', () => {
  const {vm,draw} = replay()
  vm.setSelectedMmsi(102)
  expect(draw.mock.lastCall![0].features).toHaveLength(2)
  expect(draw.mock.lastCall![1].features).toHaveLength(0)
  expect(vm.stats.value).toEqual({activeCount:2, movingCount:1, anchoredCount:1})
})

test('seeking clamps at both ends and clearing removes all layers', () => {
  const {vm,draw} = replay()
  vm.seekToFrame(99)
  expect(vm.currentEpochMs.value).toBe(start+300000)
  vm.seekToEpoch(start-1000)
  expect(vm.currentFrameIndex.value).toBe(0)
  vm.setDataset(null)
  expect(vm.stats.value.activeCount).toBe(0)
  for (const layer of draw.mock.lastCall!) expect(layer.features).toHaveLength(0)
})
