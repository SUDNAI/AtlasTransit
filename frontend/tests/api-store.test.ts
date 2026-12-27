// @vitest-environment jsdom
import { beforeEach, afterEach, test, expect, vi } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { getStoredToken, setStoredToken, httpRequest, setApiMode } from '../src/api/client'
import { usePlaybackStore } from '../src/stores/playback'
import { usePortStore } from '../src/stores/port'
import { useToastStore } from '../src/stores/toast'

const request = vi.fn<typeof fetch>()
beforeEach(() => {
  setActivePinia(createPinia())
  setApiMode('real')
  vi.stubGlobal('fetch',request)
})
afterEach(() => {
  request.mockReset()
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
})

test('a public query does not forward the stored token', async () => {
  setStoredToken('local-test')
  request.mockResolvedValueOnce(Response.json({code:'OK',data:[]}))
  await httpRequest('/public',{auth:false})
  expect(request.mock.calls[0]![1]?.headers).not.toHaveProperty('Authorization')
})

test('401 clears a stale session and propagates the API error', async () => {
  setStoredToken('local-test')
  request.mockResolvedValueOnce(Response.json({code:'UNAUTHORIZED',message:'expired'},{status:401}))
  await expect(httpRequest('/private')).rejects.toMatchObject({status:401,code:'UNAUTHORIZED'})
  expect(request.mock.calls[0]![1]?.headers).toHaveProperty('Authorization','Bearer local-test')
  expect(getStoredToken()).toBeNull()
})

test('a rate limit retains Retry-After even without a JSON error body', async () => {
  request.mockResolvedValueOnce(new Response('slow down',{status:429,headers:{'Retry-After':'17'}}))
  await expect(httpRequest('/limited')).rejects.toMatchObject({status:429,code:'RATE_LIMITED',retryAfter:17})
})

test('a 200 HTML fallback cannot be mistaken for API success', async () => {
  request.mockResolvedValueOnce(new Response('<html>index</html>'))
  await expect(httpRequest('/missing')).rejects.toMatchObject({code:'INTERNAL_ERROR'})
})

test('Pinia sends the selected port, categories and zero-speed lower bound', async () => {
  const store = usePlaybackStore()
  usePortStore().setActivePort('USHOU')
  store.toggleCategory('CARGO')
  store.toggleCategory('TANKER')
  store.minSog = 0
  request.mockResolvedValueOnce(Response.json({code:'OK', data:{frames:[{},{}],vessels:{'123':{}}}}))
  await store.loadPlayback()
  const url = new URL(String(request.mock.calls[0]![0]), 'http://localhost')
  expect(url.pathname).toBe('/api/v1/ports/USHOU/playback')
  expect(url.searchParams.get('categories')).toBe('CARGO,TANKER')
  expect(url.searchParams.get('minSog')).toBe('0')
  expect(store.totalFrames).toBe(2)
  expect(store.loadedVesselCount).toBe(1)
  expect(store.loadingPlayback).toBe(false)
})

test('a failed request exits loading state and a successful retry clears the error', async () => {
  const store = usePlaybackStore()
  request.mockRejectedValueOnce(new Error('offline'))
  await store.loadPlayback()
  expect(store.loadingPlayback).toBe(false)
  expect(store.playbackError).toBe('offline')
  expect(useToastStore().items[0]).toMatchObject({kind:'error',text:'offline'})
  request.mockResolvedValueOnce(Response.json({code:'OK', data:{frames:[],vessels:{}}}))
  await store.loadPlayback()
  expect(store.playbackError).toBe('')
  expect(store.totalFrames).toBe(0)
})

test('zone data is cached per port and reused on return', async () => {
  const ports = usePortStore()
  for (const port of ['USLAX','USNYC','USLAX'] as const) {
    if (!ports.zonesByPort[port]) request.mockResolvedValueOnce(Response.json({code:'OK',data:{port}}))
    expect(await ports.fetchZones(port)).toEqual({port})
  }
  expect(request).toHaveBeenCalledTimes(2)
})
