<script setup>
/**
 * 可复用的关系图谱画布：基于 d3-force 的力导向布局 + 手写 SVG 交互。
 *
 * 能力：缩放/平移、节点拖拽、悬停邻域高亮、选中/搜索高亮、适配视图；
 * 通过 compact 模式与 height 属性复用于首页迷你图谱、详情页局部图谱与完整图谱页。
 * 事件：select(node)、open(node)、background()。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  forceCenter,
  forceCollide,
  forceLink,
  forceManyBody,
  forceSimulation,
  forceX,
  forceY
} from 'd3-force'
import { buildAdjacency, categoryColor, endpointId, truncateLabel } from '../utils/graph'

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  links: { type: Array, default: () => [] },
  selectedId: { type: String, default: '' },
  centerId: { type: String, default: '' },
  matchIds: { type: Array, default: () => [] },
  compact: { type: Boolean, default: false },
  // 嵌入页的局部图谱：保持紧凑视觉，但使用比迷你图谱更舒展的布局间距
  medium: { type: Boolean, default: false },
  interactive: { type: Boolean, default: true },
  singleClickOpens: { type: Boolean, default: false },
  labelMode: { type: String, default: 'all' }, // all | top | none
  height: { type: String, default: '' }
})

const emit = defineEmits(['select', 'open', 'background'])

const root = ref(null)
const svg = ref(null)
const size = reactive({
  width: props.compact ? 260 : 900,
  height: props.compact ? 132 : 560
})
const transform = reactive({ x: 0, y: 0, k: 1 })
const frame = ref(0)
const graphVersion = ref(0)
const hoverId = ref('')
const dragging = ref(false)
const panning = ref(false)

let simulation = null
let simNodes = []
let simLinks = []
let dragState = null
let panState = null
let resizeObserver = null
let userMoved = false
const positionCache = new Map()

const adjacency = computed(() => buildAdjacency(props.links))
const activeId = computed(() => hoverId.value || props.selectedId || '')
const matchSet = computed(() => new Set(props.matchIds || []))
const maxDegree = computed(() => {
  let max = 1
  for (const node of props.nodes || []) {
    max = Math.max(max, Number(node.degree) || 0)
  }
  return max
})

function nodeRadius(node) {
  const degree = Number(node.degree) || 0
  if (props.compact) {
    return 3.3 + Math.min(5, Math.sqrt(degree) * 1.55)
  }
  if (props.medium) {
    return 4.2 + Math.min(7, Math.sqrt(degree) * 2.05)
  }
  return 5.5 + Math.min(11.5, Math.sqrt(degree) * 3.1)
}

function centerStrength(node) {
  if (node.id === props.centerId) {
    return 0.32
  }
  if (props.compact) {
    return 0.1
  }
  return props.medium ? 0.03 : 0.045
}

function topNodeIds() {
  return new Set(
    [...simNodes]
      .sort((a, b) => (Number(b.degree) || 0) - (Number(a.degree) || 0))
      .slice(0, 5)
      .map((node) => node.id)
  )
}

const renderNodes = computed(() => {
  frame.value
  graphVersion.value
  const active = activeId.value
  const neighbors = active ? adjacency.value.get(active) : null
  const hasMatches = matchSet.value.size > 0
  const topIds = props.labelMode === 'top' ? topNodeIds() : null

  let focusIds = null
  if (active) {
    focusIds = new Set([active, ...(neighbors || [])])
  } else if (hasMatches) {
    focusIds = matchSet.value
  }

  return simNodes.map((node) => {
    const isActive = node.id === active
    const isMatch = hasMatches && matchSet.value.has(node.id)
    const dimmed = Boolean(focusIds && !focusIds.has(node.id))
    const showLabel =
      props.labelMode === 'all'
        ? true
        : props.labelMode === 'none'
          ? false
          : topIds.has(node.id) || isActive || isMatch || Boolean(neighbors?.has(node.id))
    const radius = nodeRadius(node) + (isActive ? (props.compact ? 1.2 : 2.2) : 0)
    return {
      id: node.id,
      slug: node.slug,
      title: node.title,
      category: node.category,
      degree: node.degree,
      x: node.x,
      y: node.y,
      r: radius,
      color: categoryColor(node.category),
      label: truncateLabel(node.title, props.compact ? 8 : props.medium ? 11 : 13),
      active: isActive,
      match: isMatch,
      dimmed,
      showLabel
    }
  })
})

const renderLinks = computed(() => {
  frame.value
  graphVersion.value
  const active = activeId.value
  const result = []
  for (let index = 0; index < simLinks.length; index += 1) {
    const link = simLinks[index]
    const source = typeof link.source === 'object' ? link.source : null
    const target = typeof link.target === 'object' ? link.target : null
    if (!source || !target) {
      continue
    }
    const highlighted = Boolean(active && (source.id === active || target.id === active))
    const dimmed = Boolean(active && !highlighted)
    result.push({
      key: `${source.id}-${target.id}-${index}`,
      x1: source.x,
      y1: source.y,
      x2: target.x,
      y2: target.y,
      active: highlighted,
      dimmed,
      width: props.compact
        ? 0.75 + Math.min(link.weight || 1, 3) * 0.25
        : 1 + Math.min(link.weight || 1, 4) * 0.35
    })
  }
  return result
})

function publicNode(id) {
  return (
    (props.nodes || []).find((node) => String(node.slug ?? node.id) === id) ||
    simNodes.find((node) => node.id === id) ||
    null
  )
}

function visualKey(node) {
  return String(node.slug ?? node.id ?? '')
}

function buildSimLinks(idSet) {
  const merged = new Map()
  for (const link of props.links || []) {
    const source = endpointId(link.source)
    const target = endpointId(link.target)
    if (!idSet.has(source) || !idSet.has(target) || source === target) {
      continue
    }
    const [a, b] = source < target ? [source, target] : [target, source]
    const key = `${a}\u0000${b}`
    const weight = Math.max(1, Number(link.weight) || 1)
    const existing = merged.get(key)
    if (existing) {
      existing.weight += weight
    } else {
      merged.set(key, { source: a, target: b, weight })
    }
  }
  return [...merged.values()]
}

function rebuildGraph() {
  for (const node of simNodes) {
    if (Number.isFinite(node.x) && Number.isFinite(node.y)) {
      positionCache.set(node.id, { x: node.x, y: node.y })
    }
  }
  if (simulation) {
    simulation.stop()
    simulation = null
  }

  const incoming = props.nodes || []
  const idSet = new Set()
  simNodes = incoming.map((node, index) => {
    const id = visualKey(node) || String(index)
    idSet.add(id)
    const cached = positionCache.get(id)
    const angle = (index / Math.max(incoming.length, 1)) * Math.PI * 2
    const spread = props.compact ? 26 : 72
    const radius = (((index % 5) + 1) / 5) * spread
    return {
      ...node,
      id,
      slug: node.slug ?? id,
      x: cached?.x ?? size.width / 2 + Math.cos(angle) * radius,
      y: cached?.y ?? size.height / 2 + Math.sin(angle) * radius,
      vx: 0,
      vy: 0,
      fx: null,
      fy: null
    }
  })
  simLinks = buildSimLinks(idSet)

  if (!simNodes.length) {
    graphVersion.value += 1
    frame.value += 1
    transform.x = 0
    transform.y = 0
    transform.k = 1
    return
  }

  const compact = props.compact
  const medium = props.medium && !compact
  const instance = forceSimulation(simNodes)
    .alphaDecay(compact ? 0.04 : medium ? 0.03 : 0.025)
    .velocityDecay(compact ? 0.5 : 0.42)
    .force(
      'link',
      forceLink(simLinks)
        .id((node) => node.id)
        .distance((link) => {
          const weight = link.weight || 1
          if (compact) {
            return 30 + Math.min(weight, 3) * 4
          }
          if (medium) {
            return 118 + Math.min(weight, 4) * 12
          }
          return 88 + Math.min(weight, 4) * 14
        })
        .strength(compact ? 0.7 : medium ? 0.35 : 0.35)
    )
    .force(
      'charge',
      forceManyBody()
        .strength((node) => {
          const degree = node.degree || 0
          if (compact) {
            return -42 - degree * 10
          }
          return medium ? -330 - degree * 55 : -210 - degree * 38
        })
        .distanceMax(compact ? 180 : medium ? 1000 : 900)
    )
    .force(
      'collision',
      forceCollide()
        .radius((node) => nodeRadius(node) + (compact ? 3 : medium ? 22 : 12))
        .iterations(compact ? 2 : 3)
    )
    .force('center', forceCenter(size.width / 2, size.height / 2))
    .force(
      'x',
      forceX(size.width / 2).strength((node) => centerStrength(node))
    )
    .force(
      'y',
      forceY(size.height / 2).strength((node) => centerStrength(node))
    )

  instance.stop()
  // 先同步预迭代一段，避免首屏看到节点从原点炸开的凌乱过程
  instance.tick(compact ? 110 : medium ? 150 : 70)

  const reduced =
    typeof window !== 'undefined' &&
    window.matchMedia &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  if (reduced) {
    instance.tick(180)
  } else {
    instance.alpha(0.32)
    instance.on('tick', () => {
      frame.value += 1
    })
    instance.restart()
  }
  instance.on('end', () => {
    if (!userMoved) {
      fitView()
    }
  })
  simulation = instance
  userMoved = false
  graphVersion.value += 1
  frame.value += 1
  fitView()
}

function fitView() {
  if (!simNodes.length || !size.width || !size.height) {
    transform.x = 0
    transform.y = 0
    transform.k = 1
    return
  }
  let minX = Infinity
  let minY = Infinity
  let maxX = -Infinity
  let maxY = -Infinity
  const medium = props.medium && !props.compact
  for (const node of simNodes) {
    const radius = nodeRadius(node) + (props.compact ? 15 : medium ? 22 : 24)
    minX = Math.min(minX, node.x - radius)
    minY = Math.min(minY, node.y - radius)
    maxX = Math.max(maxX, node.x + radius)
    maxY = Math.max(maxY, node.y + radius)
  }
  const padding = props.compact ? 10 : medium ? 24 : 54
  const contentWidth = Math.max(maxX - minX, 1)
  const contentHeight = Math.max(maxY - minY, 1)
  let k = Math.min(
    (size.width - padding * 2) / contentWidth,
    (size.height - padding * 2) / contentHeight
  )
  k = Math.max(0.15, Math.min(k, props.compact ? 1.1 : medium ? 1.25 : 1.45))
  if (!Number.isFinite(k) || k <= 0) {
    k = 1
  }
  transform.k = k
  transform.x = size.width / 2 - ((minX + maxX) / 2) * k
  transform.y = size.height / 2 - ((minY + maxY) / 2) * k
}

function focusNode(id) {
  const node = simNodes.find((item) => item.id === id)
  if (!node) {
    return
  }
  const k = Math.max(transform.k, props.compact ? 1 : 1.1)
  transform.k = Math.min(k, 2.2)
  transform.x = size.width / 2 - node.x * transform.k
  transform.y = size.height / 2 - node.y * transform.k
  userMoved = true
}

function zoomAt(factor, centerX, centerY) {
  const nextK = Math.min(3.2, Math.max(0.22, transform.k * factor))
  const ratio = nextK / transform.k
  transform.x = centerX - (centerX - transform.x) * ratio
  transform.y = centerY - (centerY - transform.y) * ratio
  transform.k = nextK
  userMoved = true
}

function zoomIn() {
  zoomAt(1.22, size.width / 2, size.height / 2)
}

function zoomOut() {
  zoomAt(1 / 1.22, size.width / 2, size.height / 2)
}

function measure() {
  const element = root.value
  if (!element) {
    return
  }
  const rect = element.getBoundingClientRect()
  if (!rect.width || !rect.height) {
    return
  }
  const nextWidth = Math.round(rect.width)
  const nextHeight = Math.round(rect.height)
  if (nextWidth === size.width && nextHeight === size.height) {
    return
  }
  const oldWidth = size.width
  const oldHeight = size.height
  size.width = nextWidth
  size.height = nextHeight
  if (simulation && oldWidth && oldHeight) {
    const dx = (nextWidth - oldWidth) / 2
    const dy = (nextHeight - oldHeight) / 2
    for (const node of simNodes) {
      node.x += dx
      node.y += dy
    }
    simulation
      .force('center', forceCenter(nextWidth / 2, nextHeight / 2))
      .force('x', forceX(nextWidth / 2).strength((node) => centerStrength(node)))
      .force('y', forceY(nextHeight / 2).strength((node) => centerStrength(node)))
    if (userMoved) {
      transform.x -= dx * transform.k
      transform.y -= dy * transform.k
    } else {
      fitView()
    }
    frame.value += 1
  }
}

function graphPoint(event) {
  const rect = svg.value.getBoundingClientRect()
  const scaleX = size.width / rect.width || 1
  const scaleY = size.height / rect.height || 1
  const screenX = (event.clientX - rect.left) * scaleX
  const screenY = (event.clientY - rect.top) * scaleY
  return {
    x: (screenX - transform.x) / transform.k,
    y: (screenY - transform.y) / transform.k
  }
}

function onBackgroundPointerDown(event) {
  if (!props.interactive) {
    return
  }
  if (event.button !== undefined && event.button !== 0) {
    return
  }
  try {
    svg.value?.setPointerCapture?.(event.pointerId)
  } catch {
    // 某些环境不支持 pointer capture，忽略即可
  }
  panState = {
    pointerId: event.pointerId,
    startClientX: event.clientX,
    startClientY: event.clientY,
    originX: transform.x,
    originY: transform.y,
    moved: false
  }
  panning.value = true
}

function onNodePointerDown(event, node) {
  if (!props.interactive) {
    return
  }
  if (event.button !== undefined && event.button !== 0) {
    return
  }
  event.stopPropagation()
  const target = simNodes.find((item) => item.id === node.id)
  if (!target) {
    return
  }
  try {
    svg.value?.setPointerCapture?.(event.pointerId)
  } catch {
    // 同上
  }
  dragState = {
    pointerId: event.pointerId,
    node: target,
    startClientX: event.clientX,
    startClientY: event.clientY,
    moved: false
  }
  target.fx = target.x
  target.fy = target.y
  dragging.value = true
  userMoved = true
  simulation?.alphaTarget(0.16).restart()
}

function onPointerMove(event) {
  if (dragState && event.pointerId === dragState.pointerId) {
    const dx = event.clientX - dragState.startClientX
    const dy = event.clientY - dragState.startClientY
    if (!dragState.moved && Math.hypot(dx, dy) > 4) {
      dragState.moved = true
    }
    const point = graphPoint(event)
    dragState.node.x = point.x
    dragState.node.y = point.y
    dragState.node.fx = point.x
    dragState.node.fy = point.y
    frame.value += 1
    return
  }
  if (panState && event.pointerId === panState.pointerId) {
    const dx = event.clientX - panState.startClientX
    const dy = event.clientY - panState.startClientY
    if (Math.hypot(dx, dy) > 2) {
      panState.moved = true
    }
    const rect = svg.value.getBoundingClientRect()
    const scaleX = size.width / rect.width || 1
    const scaleY = size.height / rect.height || 1
    transform.x = panState.originX + dx * scaleX
    transform.y = panState.originY + dy * scaleY
    userMoved = true
  }
}

function onPointerUp(event) {
  if (dragState && event.pointerId === dragState.pointerId) {
    const state = dragState
    dragState = null
    dragging.value = false
    try {
      svg.value?.releasePointerCapture?.(event.pointerId)
    } catch {
      // 忽略
    }
    state.node.fx = null
    state.node.fy = null
    positionCache.set(state.node.id, { x: state.node.x, y: state.node.y })
    simulation?.alphaTarget(0)
    if (event.pointerType === 'touch') {
      hoverId.value = ''
    }
    if (!state.moved) {
      const node = publicNode(state.node.id)
      if (node) {
        if (props.singleClickOpens) {
          emit('open', node)
        } else {
          emit('select', node)
        }
      }
    }
    return
  }
  if (panState && event.pointerId === panState.pointerId) {
    const state = panState
    panState = null
    panning.value = false
    try {
      svg.value?.releasePointerCapture?.(event.pointerId)
    } catch {
      // 忽略
    }
    if (!state.moved) {
      emit('background')
    }
  }
}

function cancelInteraction() {
  if (dragState) {
    dragState.node.fx = null
    dragState.node.fy = null
    dragState = null
  }
  panState = null
  dragging.value = false
  panning.value = false
  simulation?.alphaTarget(0)
}

function onWheel(event) {
  if (!props.interactive || props.compact || props.medium) {
    return
  }
  event.preventDefault()
  const rect = svg.value.getBoundingClientRect()
  const scaleX = size.width / rect.width || 1
  const scaleY = size.height / rect.height || 1
  const screenX = (event.clientX - rect.left) * scaleX
  const screenY = (event.clientY - rect.top) * scaleY
  const factor = Math.exp(-event.deltaY * 0.0014)
  zoomAt(factor, screenX, screenY)
}

function onNodeEnter(node) {
  hoverId.value = node.id
}

function onNodeLeave(node) {
  if (hoverId.value === node.id) {
    hoverId.value = ''
  }
}

function onNodeDoubleClick(event, node) {
  if (!props.interactive || props.singleClickOpens) {
    return
  }
  event.stopPropagation()
  const target = publicNode(node.id)
  if (target) {
    emit('open', target)
  }
}

function onNodeKeydown(event, node) {
  if (event.key !== 'Enter' && event.key !== ' ') {
    return
  }
  event.preventDefault()
  const target = publicNode(node.id)
  if (!target) {
    return
  }
  if (props.singleClickOpens || event.shiftKey) {
    emit('open', target)
  } else {
    emit('select', target)
  }
}

function onBackgroundDoubleClick() {
  if (props.interactive) {
    fitView()
    userMoved = false
  }
}

watch(
  () => [props.nodes, props.links, props.compact, props.medium, props.centerId],
  () => rebuildGraph()
)

onMounted(() => {
  measure()
  rebuildGraph()
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(measure)
    resizeObserver.observe(root.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  simulation?.stop()
  simulation = null
  dragState = null
  panState = null
})

defineExpose({ fitView, focusNode, zoomIn, zoomOut })
</script>

<template>
  <div
    ref="root"
    class="graph-canvas"
    :class="{
      'is-compact': compact,
      'is-medium': medium,
      'is-dragging': dragging,
      'is-panning': panning,
      'is-static': !interactive
    }"
    :style="{ height: height || (compact ? '132px' : undefined) }"
  >
    <svg
      ref="svg"
      class="graph-svg"
      :viewBox="`0 0 ${size.width} ${size.height}`"
      role="img"
      aria-label="笔记关系图谱"
      @pointerdown="onBackgroundPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerUp"
      @pointercancel="cancelInteraction"
      @wheel="onWheel"
      @dblclick="onBackgroundDoubleClick"
    >
      <g :transform="`translate(${transform.x}, ${transform.y}) scale(${transform.k})`">
        <line
          v-for="link in renderLinks"
          :key="link.key"
          class="graph-link"
          :class="{ 'is-active': link.active, 'is-dimmed': link.dimmed }"
          :x1="link.x1"
          :y1="link.y1"
          :x2="link.x2"
          :y2="link.y2"
          :stroke-width="link.width"
        />
        <g
          v-for="node in renderNodes"
          :key="node.id"
          class="graph-node"
          :class="{
            'is-active': node.active,
            'is-match': node.match,
            'is-dimmed': node.dimmed,
            'is-center': node.id === centerId
          }"
          :transform="`translate(${node.x}, ${node.y})`"
          :tabindex="interactive && !compact ? 0 : undefined"
          role="button"
          :aria-label="node.title"
          @pointerdown="onNodePointerDown($event, node)"
          @pointerenter="onNodeEnter(node)"
          @pointerleave="onNodeLeave(node)"
          @dblclick="onNodeDoubleClick($event, node)"
          @focus="onNodeEnter(node)"
          @blur="onNodeLeave(node)"
          @keydown="onNodeKeydown($event, node)"
        >
          <title>{{ node.title }}{{ node.category ? ` · ${node.category}` : '' }}</title>
          <circle
            v-if="node.id === centerId"
            class="graph-node-ring"
            :r="node.r + (compact ? 4 : 6)"
            fill="none"
          />
          <circle class="graph-node-dot" :r="node.r" :fill="node.color" />
          <text
            v-if="node.showLabel"
            class="graph-node-label"
            :y="node.r + (compact ? 9 : 14)"
            text-anchor="middle"
          >
            {{ node.label }}
          </text>
        </g>
      </g>
    </svg>
  </div>
</template>
