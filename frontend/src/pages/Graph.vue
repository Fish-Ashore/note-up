<script setup>
/**
 * 关系图谱页（路由 name: graph，路径 /graph）
 *
 * 职责：把 GET /graph 返回的公开笔记与双链关系渲染成可交互的力导向图谱。
 * 交互：搜索高亮、分类/标签筛选、隐藏孤立节点、点击节点查看详情、拖拽节点、
 *       滚轮缩放/拖动画布、双击打开笔记、定位选中节点与适配视图。
 * URL 状态：query.focus 记录当前选中的节点 slug，便于从笔记详情页直接定位与分享。
 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client'
import GardenSelect from '../components/GardenSelect.vue'
import GraphCanvas from '../components/GraphCanvas.vue'
import { categoryColor, uniqueLinkCount } from '../utils/graph'
import { tagUrl } from '../utils/format'

const UNCATEGORIZED = '__uncategorized__'

const route = useRoute()
const router = useRouter()

const graph = ref({ nodes: [], links: [] })
const loading = ref(true)
const error = ref('')
const canvasRef = ref(null)

const selectedSlug = ref(String(route.query.focus || ''))
const query = ref('')
const categoryFilter = ref('')
const tagFilter = ref('')
const hideOrphans = ref(false)

const hasUncategorized = computed(() => graph.value.nodes.some((node) => !node.category))
const categories = computed(() =>
  [...new Set(graph.value.nodes.map((node) => node.category).filter(Boolean))].sort((a, b) =>
    a.localeCompare(b, 'zh-Hans-CN')
  )
)
const tags = computed(() =>
  [...new Set(graph.value.nodes.flatMap((node) => node.tags || []))].sort((a, b) =>
    a.localeCompare(b, 'zh-Hans-CN')
  )
)
const categoryOptions = computed(() => [
  { value: '', label: '全部分类' },
  ...categories.value.map((name) => ({ value: name, label: name })),
  ...(hasUncategorized.value ? [{ value: UNCATEGORIZED, label: '未分类' }] : [])
])
const tagOptions = computed(() => [
  { value: '', label: '全部标签' },
  ...tags.value.map((name) => ({ value: name, label: `#${name}` }))
])

const baseNodes = computed(() =>
  graph.value.nodes.filter((node) => {
    if (categoryFilter.value === UNCATEGORIZED) {
      if (node.category) {
        return false
      }
    } else if (categoryFilter.value && node.category !== categoryFilter.value) {
      return false
    }
    if (tagFilter.value && !(node.tags || []).includes(tagFilter.value)) {
      return false
    }
    return true
  })
)
const baseIds = computed(() => new Set(baseNodes.value.map((node) => node.slug)))
const linksAmongBase = computed(() =>
  graph.value.links.filter(
    (link) => baseIds.value.has(link.source) && baseIds.value.has(link.target)
  )
)
const connectedIds = computed(() => {
  const ids = new Set()
  for (const link of linksAmongBase.value) {
    ids.add(link.source)
    ids.add(link.target)
  }
  return ids
})
const filteredNodes = computed(() =>
  hideOrphans.value
    ? baseNodes.value.filter((node) => connectedIds.value.has(node.slug))
    : baseNodes.value
)
const filteredIds = computed(() => new Set(filteredNodes.value.map((node) => node.slug)))
const filteredLinks = computed(() =>
  linksAmongBase.value.filter(
    (link) => filteredIds.value.has(link.source) && filteredIds.value.has(link.target)
  )
)

const keyword = computed(() => query.value.trim().toLowerCase())
const matchedIds = computed(() => {
  if (!keyword.value) {
    return []
  }
  return filteredNodes.value
    .filter((node) => {
      const haystack = [node.title, node.slug, node.category, ...(node.tags || [])]
      return haystack.some((item) => String(item || '').toLowerCase().includes(keyword.value))
    })
    .map((node) => node.slug)
})

const selectedNode = computed(
  () => graph.value.nodes.find((node) => node.slug === selectedSlug.value) || null
)
const nodeBySlug = computed(() => new Map(graph.value.nodes.map((node) => [node.slug, node])))
const selectedRelations = computed(() => {
  const slug = selectedSlug.value
  if (!slug) {
    return []
  }
  const map = new Map()
  const touch = (id) => {
    if (!map.has(id)) {
      map.set(id, { slug: id, out: false, in: false, weight: 0 })
    }
    return map.get(id)
  }
  for (const link of graph.value.links) {
    if (link.source === slug && link.target !== slug) {
      const item = touch(link.target)
      item.out = true
      item.weight += link.weight || 1
    }
    if (link.target === slug && link.source !== slug) {
      const item = touch(link.source)
      item.in = true
      item.weight += link.weight || 1
    }
  }
  return [...map.values()]
    .map((item) => ({
      ...item,
      node: nodeBySlug.value.get(item.slug),
      direction: item.out && item.in ? '双向互链' : item.out ? '引用' : '被引用'
    }))
    .filter((item) => item.node)
    .sort((a, b) => b.weight - a.weight || a.node.title.localeCompare(b.node.title, 'zh-Hans-CN'))
})

const connectionCount = computed(() => uniqueLinkCount(graph.value.links))
const orphanCount = computed(() => graph.value.nodes.filter((node) => !node.degree).length)
const topNodes = computed(() =>
  [...graph.value.nodes]
    .sort((a, b) => (b.degree || 0) - (a.degree || 0) || a.title.localeCompare(b.title, 'zh-Hans-CN'))
    .slice(0, 5)
)
const categoryLegend = computed(() => {
  const counts = new Map()
  for (const node of graph.value.nodes) {
    const key = node.category || UNCATEGORIZED
    counts.set(key, (counts.get(key) || 0) + 1)
  }
  return [...counts.entries()]
    .map(([key, count]) => ({
      key,
      name: key === UNCATEGORIZED ? '未分类' : key,
      count,
      color: categoryColor(key === UNCATEGORIZED ? null : key)
    }))
    .sort((a, b) => b.count - a.count || a.name.localeCompare(b.name, 'zh-Hans-CN'))
})

async function loadGraph() {
  loading.value = true
  error.value = ''
  try {
    const data = await api.get('/graph')
    graph.value = {
      nodes: Array.isArray(data?.nodes) ? data.nodes : [],
      links: Array.isArray(data?.links) ? data.links : []
    }
    if (selectedSlug.value && !nodeBySlug.value.has(selectedSlug.value)) {
      selectedSlug.value = ''
      syncFocusQuery()
    }
    if (selectedSlug.value) {
      nextTick(() => canvasRef.value?.focusNode(selectedSlug.value))
    }
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

function syncFocusQuery() {
  const nextQuery = { ...route.query }
  if (selectedSlug.value) {
    nextQuery.focus = selectedSlug.value
  } else {
    delete nextQuery.focus
  }
  if (String(nextQuery.focus || '') === String(route.query.focus || '')) {
    return
  }
  router.replace({ name: 'graph', query: nextQuery })
}

function selectNode(node) {
  if (!node) {
    return
  }
  selectedSlug.value = String(node.slug ?? node.id)
  syncFocusQuery()
}

function clearSelection() {
  if (!selectedSlug.value) {
    return
  }
  selectedSlug.value = ''
  syncFocusQuery()
}

function locateNode(node) {
  if (!node) {
    return
  }
  selectNode(node)
  nextTick(() => canvasRef.value?.focusNode(String(node.slug ?? node.id)))
}

function openNode(node) {
  if (!node) {
    return
  }
  router.push({ name: 'note', params: { slug: String(node.slug ?? node.id) } })
}

function locateFirstMatch() {
  const first = matchedIds.value[0]
  const node = first ? nodeBySlug.value.get(first) : null
  if (node) {
    locateNode(node)
  }
}

function toggleCategoryFromLegend(key) {
  categoryFilter.value = categoryFilter.value === key ? '' : key
}

function setCategoryFilter(value) {
  if (value) {
    categoryFilter.value = value
  }
}

function resetFilters() {
  query.value = ''
  categoryFilter.value = ''
  tagFilter.value = ''
  hideOrphans.value = false
}

watch(
  () => route.query.focus,
  (value) => {
    const slug = String(value || '')
    if (slug === selectedSlug.value) {
      return
    }
    if (slug && graph.value.nodes.length && !nodeBySlug.value.has(slug)) {
      selectedSlug.value = ''
      syncFocusQuery()
      return
    }
    selectedSlug.value = slug
    if (slug) {
      nextTick(() => canvasRef.value?.focusNode(slug))
    }
  }
)

watch(filteredIds, (ids) => {
  if (selectedSlug.value && !ids.has(selectedSlug.value)) {
    selectedSlug.value = ''
    syncFocusQuery()
  }
})

onMounted(loadGraph)
</script>

<template>
  <div class="page graph-page">
    <section class="graph-head">
      <div>
        <p class="eyebrow">
          <span class="eyebrow-dot" aria-hidden="true"></span>
          知识图谱 / Knowledge Graph
        </p>
        <h1>关系图谱</h1>
        <p class="graph-lead">
          沿着双链在笔记之间漫游。拖拽节点整理布局，滚轮缩放或拖动空白处平移，点击节点查看它的连接。
        </p>
      </div>
      <div class="graph-stats">
        <div class="graph-stat">
          <strong>{{ graph.nodes.length }}</strong>
          <span>篇笔记</span>
        </div>
        <div class="graph-stat">
          <strong>{{ connectionCount }}</strong>
          <span>条关联</span>
        </div>
        <div class="graph-stat">
          <strong>{{ orphanCount }}</strong>
          <span>个孤岛</span>
        </div>
      </div>
    </section>

    <p v-if="error" class="alert alert-error">{{ error }}</p>

    <div v-if="loading" class="graph-loading">
      <div class="skeleton graph-skeleton"></div>
      <div class="skeleton graph-skeleton-side"></div>
    </div>

    <div v-else-if="graph.nodes.length === 0" class="empty-state">
      <h2>图谱还是空的</h2>
      <p>发布至少一篇带双链的笔记后，这里会生长出关系网络。</p>
      <RouterLink class="btn btn-primary" to="/">回到首页</RouterLink>
    </div>

    <div v-else class="graph-workspace">
      <section class="graph-panel">
        <div class="graph-toolbar">
          <div class="graph-search">
            <input
              v-model="query"
              type="search"
              placeholder="搜索节点标题、分类或标签…"
              aria-label="搜索图谱节点"
              @keydown.enter.prevent="locateFirstMatch"
            />
            <span v-if="keyword" class="graph-search-count">
              {{ matchedIds.length }} 个匹配
            </span>
          </div>
          <GardenSelect v-model="categoryFilter" :options="categoryOptions" label="按分类筛选" />
          <GardenSelect v-model="tagFilter" :options="tagOptions" label="按标签筛选" />
          <label class="graph-check">
            <input v-model="hideOrphans" type="checkbox" />
            <span>隐藏孤岛</span>
          </label>
          <button
            v-if="query || categoryFilter || tagFilter || hideOrphans"
            type="button"
            class="btn btn-ghost btn-sm"
            @click="resetFilters"
          >
            重置
          </button>
        </div>

        <div class="graph-stage">
          <GraphCanvas
            ref="canvasRef"
            :nodes="filteredNodes"
            :links="filteredLinks"
            :selected-id="selectedSlug"
            :match-ids="matchedIds"
            @select="selectNode"
            @open="openNode"
            @background="clearSelection"
          />

          <div class="graph-zoom" role="group" aria-label="图谱缩放控制">
            <button type="button" title="放大" aria-label="放大" @click="canvasRef?.zoomIn()">+</button>
            <button type="button" title="缩小" aria-label="缩小" @click="canvasRef?.zoomOut()">−</button>
            <button
              type="button"
              title="适配视图"
              aria-label="适配视图"
              @click="canvasRef?.fitView()"
            >
              ⤢
            </button>
          </div>

          <div v-if="filteredNodes.length === 0" class="graph-overlay">
            <p>当前筛选条件下没有节点。</p>
            <button type="button" class="btn btn-ghost btn-sm" @click="resetFilters">
              清除筛选
            </button>
          </div>
          <div v-else-if="keyword && matchedIds.length === 0" class="graph-search-hint">
            没有找到匹配 “{{ query.trim() }}” 的节点
          </div>
        </div>

        <div v-if="categoryLegend.length" class="graph-legend">
          <button
            v-for="item in categoryLegend"
            :key="item.key"
            type="button"
            class="graph-legend-item"
            :class="{ active: categoryFilter === item.key }"
            :title="`只看${item.name}`"
            @click="toggleCategoryFromLegend(item.key)"
          >
            <span class="graph-legend-dot" :style="{ background: item.color }"></span>
            <span>{{ item.name }}</span>
            <em>{{ item.count }}</em>
          </button>
        </div>
      </section>

      <aside class="graph-side">
        <section v-if="selectedNode" class="graph-side-card">
          <div class="graph-side-head">
            <p class="graph-side-label">当前节点</p>
            <button type="button" class="link-button" @click="clearSelection">取消选择</button>
          </div>
          <h2>{{ selectedNode.title }}</h2>
          <div class="graph-side-meta">
            <button
              v-if="selectedNode.category"
              type="button"
              class="badge graph-category-badge"
              :style="{ borderColor: categoryColor(selectedNode.category) }"
              @click="setCategoryFilter(selectedNode.category)"
            >
              {{ selectedNode.category }}
            </button>
            <span class="muted small">{{ selectedNode.degree }} 个关联</span>
          </div>
          <div v-if="selectedNode.tags?.length" class="tag-row">
            <RouterLink
              v-for="item in selectedNode.tags"
              :key="item"
              class="tag"
              :to="tagUrl(item)"
            >
              #{{ item }}
            </RouterLink>
          </div>

          <div class="graph-side-actions">
            <RouterLink
              class="btn btn-primary btn-sm"
              :to="{ name: 'note', params: { slug: selectedNode.slug } }"
            >
              打开笔记
            </RouterLink>
            <button
              type="button"
              class="btn btn-ghost btn-sm"
              @click="locateNode(selectedNode)"
            >
              定位节点
            </button>
          </div>

          <dl class="graph-degree-list">
            <div>
              <dt>引用</dt>
              <dd>{{ selectedNode.outDegree }}</dd>
            </div>
            <div>
              <dt>被引用</dt>
              <dd>{{ selectedNode.inDegree }}</dd>
            </div>
            <div>
              <dt>关联笔记</dt>
              <dd>{{ selectedRelations.length }}</dd>
            </div>
          </dl>

          <div v-if="selectedRelations.length" class="graph-related">
            <h3>直接关联</h3>
            <ul>
              <li v-for="item in selectedRelations" :key="item.slug">
                <button type="button" class="graph-related-btn" @click="locateNode(item.node)">
                  <span class="graph-related-title">{{ item.node.title }}</span>
                  <span class="graph-related-dir">{{ item.direction }}</span>
                </button>
              </li>
            </ul>
          </div>
          <p v-else class="muted small graph-side-empty">这篇笔记还没有与其他公开笔记建立双链。</p>
        </section>

        <template v-else>
          <section class="graph-side-card">
            <p class="graph-side-label">图谱概览</p>
            <h2>从一篇笔记开始</h2>
            <p class="muted small">
              点击画布中的节点，或从下面的枢纽笔记进入；双击节点可直接打开原文。
            </p>
            <div v-if="topNodes.length" class="graph-hubs">
              <h3>枢纽笔记</h3>
              <ul>
                <li v-for="node in topNodes" :key="node.slug">
                  <button type="button" class="graph-hub-btn" @click="locateNode(node)">
                    <span
                      class="graph-legend-dot"
                      :style="{ background: categoryColor(node.category) }"
                    ></span>
                    <span class="graph-hub-title">{{ node.title }}</span>
                    <em>{{ node.degree }}</em>
                  </button>
                </li>
              </ul>
            </div>
          </section>

          <section class="graph-side-card graph-guide">
            <p class="graph-side-label">操作提示</p>
            <ul>
              <li><span>拖拽节点</span>重新摆放局部布局</li>
              <li><span>拖动空白</span>平移整个画布</li>
              <li><span>滚轮 / + −</span>缩放图谱</li>
              <li><span>双击节点</span>打开笔记详情</li>
              <li><span>搜索回车</span>定位首个匹配节点</li>
            </ul>
          </section>
        </template>
      </aside>
    </div>
  </div>
</template>
