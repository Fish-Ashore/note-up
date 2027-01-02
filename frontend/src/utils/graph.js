/**
 * 关系图谱的通用工具：分类配色、链接端点解析与邻域/邻接计算。
 * 保持纯函数，供 GraphCanvas、图谱页、首页迷你图谱与笔记详情页复用。
 */

// 与数字花园主题协调的分类色板；分类通过稳定哈希映射到其中一个颜色
const CATEGORY_PALETTE = [
  '#3f5d45',
  '#58795c',
  '#c06a45',
  '#7b8f5a',
  '#6a8caf',
  '#a9795c',
  '#8a6f9e',
  '#4f8a7d',
  '#b08a3e',
  '#7a8194'
]

export function categoryColor(category) {
  if (!category) {
    return '#9b978a'
  }
  let hash = 0
  for (const char of String(category)) {
    hash = (hash * 31 + char.codePointAt(0)) >>> 0
  }
  return CATEGORY_PALETTE[hash % CATEGORY_PALETTE.length]
}

/**
 * d3-force 会把 link.source/target 替换成节点对象；后端的原始数据则是 slug 字符串。
 * 统一取出端点 id，便于同一套邻接/邻域计算兼容两种形态。
 */
export function endpointId(endpoint) {
  if (endpoint && typeof endpoint === 'object') {
    return String(endpoint.id ?? endpoint.slug ?? '')
  }
  return String(endpoint ?? '')
}

export function buildAdjacency(links) {
  const map = new Map()
  const add = (a, b) => {
    if (!a || !b || a === b) {
      return
    }
    if (!map.has(a)) {
      map.set(a, new Set())
    }
    if (!map.has(b)) {
      map.set(b, new Set())
    }
    map.get(a).add(b)
    map.get(b).add(a)
  }
  for (const link of links || []) {
    add(endpointId(link.source), endpointId(link.target))
  }
  return map
}

/**
 * 统计无向连接对数量：A→B 与 B→A 只算一条连接，重复引用也不重复计数。
 */
export function uniqueLinkCount(links) {
  const pairs = new Set()
  for (const link of links || []) {
    const source = endpointId(link.source)
    const target = endpointId(link.target)
    if (!source || !target || source === target) {
      continue
    }
    const [a, b] = source < target ? [source, target] : [target, source]
    pairs.add(`${a}\u0000${b}`)
  }
  return pairs.size
}

/**
 * 截取某篇笔记的一跳邻域：中心节点 + 直接相邻节点 + 两端都在集合内的链接。
 * 返回的新数组可直接交给 GraphCanvas 渲染局部图谱。
 */
export function neighborhood(nodes, links, slug) {
  if (!slug) {
    return { nodes: [], links: [] }
  }
  const adjacency = buildAdjacency(links)
  const ids = new Set([slug, ...(adjacency.get(slug) || [])])
  const localNodes = (nodes || []).filter((node) => ids.has(node.slug || node.id))
  const present = new Set(localNodes.map((node) => node.slug || node.id))
  if (!present.has(slug)) {
    return { nodes: [], links: [] }
  }
  const localLinks = (links || []).filter((link) => {
    const source = endpointId(link.source)
    const target = endpointId(link.target)
    return present.has(source) && present.has(target)
  })
  return { nodes: localNodes, links: localLinks }
}

export function truncateLabel(title, max = 12) {
  const text = String(title || '')
  return text.length > max ? `${text.slice(0, max)}…` : text
}
