<script setup lang="ts">
import { Compass, Trash2 } from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import { useWorkspaceStore } from '../../stores/workspace'
import type { BookmarkItem } from '../../types/api'
import { PORT_COLORS } from '../../utils/format'

const workspaceStore = useWorkspaceStore()
const router = useRouter()

function restoreBookmark(bm: BookmarkItem): void {
  const query: Record<string, string> = {
    port: bm.portCode,
  }
  if (bm.mmsi) query.mmsi = String(bm.mmsi)
  if (bm.payload.start) query.start = bm.payload.start
  if (bm.payload.end) query.end = bm.payload.end
  if (bm.payload.bucketSeconds) query.bucketSeconds = String(bm.payload.bucketSeconds)

  void router.push({ path: '/playback', query })
}
</script>

<template>
  <div class="bm-wrap">
    <div v-if="workspaceStore.loadingBookmarks && !workspaceStore.bookmarks.length" class="list-pad">
      <div class="skeleton-line" style="height: 68px"></div>
    </div>

    <div v-else-if="!workspaceStore.bookmarks.length" class="empty-box">
      暂无书签收藏。可在历史回放工作台点击“存书签”保存视角，或在船舶抽屉收藏重点船舶。
    </div>

    <div v-else class="item-list">
      <article v-for="bm in workspaceStore.bookmarks" :key="bm.id" class="item-row">
        <div class="item-head">
          <div class="item-title-wrap">
            <span class="port-dot" :style="{ backgroundColor: PORT_COLORS[bm.portCode] }"></span>
            <span class="item-title">{{ bm.title }}</span>
          </div>
          <span class="badge-pill" :class="bm.bookmarkType === 'PLAYBACK_VIEW' ? 'badge-info' : 'badge-neutral'">
            {{ bm.bookmarkType === 'PLAYBACK_VIEW' ? '回放视角' : '关注船舶' }}
          </span>
        </div>

        <div class="bm-meta mono">
          <span>{{ bm.portCode }}</span>
          <span v-if="bm.mmsi">· MMSI {{ bm.mmsi }}</span>
          <span v-if="bm.payload.start">· {{ bm.payload.start.slice(0, 16).replace('T', ' ') }}Z</span>
        </div>

        <div class="item-foot">
          <button type="button" class="btn btn-sm" @click="restoreBookmark(bm)">
            <Compass :size="12" />
            <span>一键恢复回放</span>
          </button>
          <button
            type="button"
            class="btn btn-danger btn-icon btn-sm"
            title="删除书签"
            aria-label="删除书签"
            @click="workspaceStore.deleteBookmark(bm.id)"
          >
            <Trash2 :size="12" />
          </button>
        </div>
      </article>
    </div>
  </div>
</template>

<style scoped>
.list-pad {
  padding: 14px;
}

.empty-box {
  padding: 30px 16px;
  text-align: center;
  font-size: 12.5px;
  color: var(--ink-muted);
}

.item-list {
  display: flex;
  flex-direction: column;
}

.item-row {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.item-row:last-child {
  border-bottom: none;
}

.item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.item-title-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.port-dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  flex-shrink: 0;
}

.item-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-primary);
}

.bm-meta {
  font-size: 11.5px;
  color: var(--ink-muted);
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.item-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 2px;
}
</style>
