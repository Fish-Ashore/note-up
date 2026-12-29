<script setup>
/**
 * 首页（路由 name: home，路径 /）
 *
 * 职责：以「数字花园」布局展示公开笔记——左侧常驻侧栏承载站点介绍、统计、
 *       分类与标签云；右侧主栏展示最近生长的笔记（首篇特写 + 时间线）。
 * 路由参数（query）：page 页码（从 0 开始）、category 分类、tag 标签。
 * 列表状态全部由 URL 承载，刷新或分享链接后视图可以复现。
 * 数据来源：GET /notes（分页列表）、GET /categories 与 GET /tags（筛选项）。
 * 交互流程：筛选或翻页只修改查询参数，由 watch(route.query) 统一触发重新拉取。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, queryString } from '../api/client'
import Pagination from '../components/Pagination.vue'
import { formatDate, tagUrl } from '../utils/format'

const route = useRoute()
const router = useRouter()

// 列表与筛选项的响应式状态；loading/error 用于驱动骨架屏和错误提示
const notes = ref([])
const total = ref(0)
const loading = ref(true)
const error = ref('')
const categories = ref([])
const tags = ref([])

// 从 URL 查询参数派生筛选条件，保证“地址即状态”，便于回退和分享
const page = computed(() => Number(route.query.page || 0))
const size = 9
const category = computed(() => String(route.query.category || ''))
const tag = computed(() => String(route.query.tag || ''))
const hasFilter = computed(() => Boolean(category.value || tag.value))

// 时间线结构：第一篇作为特写，其余按更新顺序排成时间线
const featuredNote = computed(() => notes.value[0] || null)
const restNotes = computed(() => notes.value.slice(1))
// 侧栏标签云只展示前 16 个，避免侧栏过长
const displayTags = computed(() => tags.value.slice(0, 16))

// 按当前页码与筛选条件拉取列表；失败时保留错误信息，交给模板展示
async function loadNotes() {
  loading.value = true
  error.value = ''
  try {
    const data = await api.get(`/notes${queryString({
      page: page.value,
      size,
      category: category.value,
      tag: tag.value
    })}`)
    notes.value = data.items
    total.value = data.total
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

// 分类与标签可并行加载；标签保留全量用于统计，展示时再截取前 16 个
async function loadFilters() {
  try {
    const [categoryList, tagList] = await Promise.all([
      api.get('/categories'),
      api.get('/tags')
    ])
    categories.value = categoryList
    tags.value = tagList
  } catch {
    // filters are optional
  }
}

// 统一更新查询参数：空值会被删除，防止 URL 里堆积 ?category=&page= 这类无效参数
function updateQuery(patch) {
  const query = { ...route.query, ...patch }
  Object.keys(query).forEach((key) => {
    if (query[key] === '' || query[key] === undefined || query[key] === null) {
      delete query[key]
    }
  })
  router.push({ name: 'home', query })
}

// 切换分类或标签时清空 page，避免停留在超出新结果范围的页码上
function setCategory(value) {
  updateQuery({ category: value || '', page: undefined })
}

function setTag(value) {
  updateQuery({ tag: value || '', page: undefined })
}

function toggleTag(name) {
  setTag(tag.value === name ? '' : name)
}

function setPage(value) {
  updateQuery({ page: value || undefined })
}

// 标签云按篇数分三档字号，让高频标签自然凸显
function tagSizeClass(count) {
  if (count >= 4) {
    return 't1'
  }
  if (count >= 2) {
    return 't2'
  }
  return 't3'
}

onMounted(() => {
  loadNotes()
  loadFilters()
})
// 深层监听查询参数，筛选、分页和浏览器前进后退都复用同一套加载逻辑
watch(() => route.query, loadNotes, { deep: true })
</script>

<template>
  <div class="page home-page">
    <div class="home-layout">
      <!-- 左侧常驻花园侧栏：站点介绍、统计、知识图谱、分类与标签云 -->
      <aside class="home-sidebar">
        <section class="side-card">
          <h2 class="side-title">关于这座花园</h2>
          <p class="side-desc">
            这里种着我的公开笔记：关于 Obsidian、阅读、工程与日常。它们会持续被修改、补充和重写，欢迎常来走走。
          </p>
          <div class="side-stats">
            <div class="side-stat">
              <strong>{{ total }}</strong>
              <span>{{ hasFilter ? '筛选结果' : '篇笔记' }}</span>
            </div>
            <div class="side-stat">
              <strong>{{ categories.length }}</strong>
              <span>个分类</span>
            </div>
            <div class="side-stat">
              <strong>{{ tags.length }}</strong>
              <span>个标签</span>
            </div>
          </div>
          <div class="graph" aria-hidden="true">
            <svg viewBox="0 0 220 112" fill="none">
              <g stroke="#b9ccb4" stroke-width="1">
                <line x1="54" y1="34" x2="112" y2="54" />
                <line x1="112" y1="54" x2="172" y2="30" />
                <line x1="112" y1="54" x2="154" y2="86" />
                <line x1="112" y1="54" x2="64" y2="84" />
                <line x1="54" y1="34" x2="34" y2="74" />
                <line x1="172" y1="30" x2="196" y2="64" />
                <line x1="64" y1="84" x2="154" y2="86" />
              </g>
              <g fill="#58795c">
                <circle cx="112" cy="54" r="7" />
                <circle cx="54" cy="34" r="4.5" />
                <circle cx="172" cy="30" r="4.5" />
                <circle cx="154" cy="86" r="4" />
                <circle cx="64" cy="84" r="4" />
              </g>
              <g fill="#c9a08a">
                <circle cx="34" cy="74" r="3" />
                <circle cx="196" cy="64" r="3" />
              </g>
              <g font-family="JetBrains Mono, monospace" font-size="7" fill="#6b7264">
                <text x="122" y="52">Obsidian</text>
                <text x="12" y="28">前端</text>
                <text x="182" y="26">后端</text>
                <text x="162" y="96">生活</text>
                <text x="44" y="98">指南</text>
              </g>
            </svg>
            <div class="graph-cap">
              <span>知识图谱 / GRAPH</span>
              <span>{{ total }} notes</span>
            </div>
          </div>
        </section>

        <section class="side-card side-block">
          <h3 class="side-label">分类 / CATEGORIES</h3>
          <ul class="cat-list">
            <li>
              <button
                type="button"
                class="cat-btn"
                :class="{ active: !category }"
                @click="setCategory('')"
              >
                <span>全部笔记</span>
                <span class="cnt">{{ hasFilter ? '↺' : total }}</span>
              </button>
            </li>
            <li v-for="item in categories" :key="item">
              <button
                type="button"
                class="cat-btn"
                :class="{ active: category === item }"
                @click="setCategory(item)"
              >
                <span>{{ item }}</span>
              </button>
            </li>
          </ul>
        </section>

        <section v-if="displayTags.length" class="side-card side-block">
          <h3 class="side-label">标签 / TAGS</h3>
          <div class="tag-cloud">
            <button
              v-for="item in displayTags"
              :key="item.name"
              type="button"
              class="tag-cloud-btn"
              :class="[tagSizeClass(item.count), { active: tag === item.name }]"
              @click="toggleTag(item.name)"
            >
              #{{ item.name }}
            </button>
          </div>
        </section>
      </aside>

      <!-- 右侧主栏：最近生长的笔记 -->
      <main class="home-main">
        <div class="main-head">
          <div>
            <p class="eyebrow">
              <span class="eyebrow-dot" aria-hidden="true"></span>
              {{ hasFilter ? '筛选视图 / Filtered' : '最近生长 / Growing now' }}
            </p>
            <h1>{{ hasFilter ? '筛选结果' : '最近生长的笔记' }}</h1>
            <p>
              {{ hasFilter
                ? '当前筛选条件下的笔记，点击侧栏分类或标签可继续切换。'
                : '每一篇笔记都是一株慢慢长大的植物，最近一次浇灌是在今天。' }}
            </p>
          </div>
          <span class="count">共 {{ total }} 篇</span>
        </div>

        <p v-if="error" class="alert alert-error">{{ error }}</p>

        <!-- 加载态：与最终内容结构相似的骨架，避免布局跳动 -->
        <div v-if="loading" class="garden-skeleton" aria-hidden="true">
          <div class="skeleton skeleton-featured"></div>
          <div class="skeleton skeleton-row"></div>
          <div class="skeleton skeleton-row"></div>
          <div class="skeleton skeleton-row"></div>
        </div>

        <div v-else-if="notes.length === 0" class="empty-state">
          没有找到符合条件的笔记。
          <div v-if="hasFilter" class="empty-reset">
            <button class="btn btn-ghost btn-sm" type="button" @click="setCategory(''); setTag('')">
              清除筛选
            </button>
          </div>
        </div>

        <template v-else>
          <!-- 特写笔记：全栏唯一带明显阴影的卡片，左侧苔绿竖条作为签名元素 -->
          <article class="featured-note">
            <RouterLink
              class="featured-link"
              :to="{ name: 'note', params: { slug: featuredNote.slug } }"
            >
              <div class="featured-top">
                <span class="grow-badge">精选 · 本周浇灌</span>
                <span v-if="featuredNote.category" class="featured-cat">{{ featuredNote.category }}</span>
                <time>{{ formatDate(featuredNote.updatedAt) }}</time>
              </div>
              <h2>{{ featuredNote.title }}</h2>
              <p>{{ featuredNote.excerpt || '暂无摘要' }}</p>
            </RouterLink>
            <div class="featured-foot">
              <div v-if="featuredNote.tags?.length" class="tags">
                <RouterLink
                  v-for="item in featuredNote.tags"
                  :key="item"
                  :to="tagUrl(item)"
                >
                  #{{ item }}
                </RouterLink>
              </div>
              <RouterLink
                class="read-meta"
                :to="{ name: 'note', params: { slug: featuredNote.slug } }"
              >
                阅读全文 <i aria-hidden="true">→</i>
              </RouterLink>
            </div>
          </article>

          <!-- 时间线：其余笔记按更新时间依次排列 -->
          <div class="timeline-head"><h3>时间线 / Timeline</h3></div>
          <ol class="timeline">
            <li v-for="note in restNotes" :key="note.id" class="t-item">
              <div class="t-date">{{ formatDate(note.updatedAt) }}</div>
              <div class="t-rail"><span class="t-dot"></span></div>
              <div class="t-body">
                <div class="t-meta">
                  <span class="cat">{{ note.category || '未分类' }}</span>
                </div>
                <h4>
                  <RouterLink :to="{ name: 'note', params: { slug: note.slug } }">
                    {{ note.title }}
                  </RouterLink>
                </h4>
                <p>{{ note.excerpt || '暂无摘要' }}</p>
                <div v-if="note.tags?.length" class="tags">
                  <RouterLink
                    v-for="item in note.tags"
                    :key="item"
                    :to="tagUrl(item)"
                  >
                    #{{ item }}
                  </RouterLink>
                </div>
              </div>
            </li>
          </ol>
        </template>

        <!-- 分页组件通过 update:page 事件回写 URL -->
        <Pagination
          :page="page"
          :size="size"
          :total="total"
          @update:page="setPage"
        />
      </main>
    </div>
  </div>
</template>
