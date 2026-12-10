<template>
    <section>
        <PageHead title="文档知识库">
            <template #buttons>
                <el-button @click="refresh">刷新</el-button>
                <el-button type="primary" @click="openUpload()">导入文档</el-button>
            </template>
        </PageHead>
        <el-alert v-if="listError" :closable="false" :title="listError" type="error" show-icon />
        <el-table v-loading="loading" :data="rows" row-key="id" class="document-list">
            <el-table-column prop="originalName" label="文件名称" min-width="240" show-overflow-tooltip />
            <el-table-column prop="format" label="格式" width="80" />
            <el-table-column prop="categoryName" label="分类" width="150" show-overflow-tooltip />
            <el-table-column label="上传时间" width="160">
                <template #default="{ row }">{{ displayTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="解析状态" width="128">
                <template #default="{ row }">{{ parseLabel[row.parseStatus] }}</template>
            </el-table-column>
            <el-table-column label="向量状态" width="128">
                <template #default="{ row }">{{ indexLabel[row.indexStatus] }}</template>
            </el-table-column>
            <el-table-column label="任务" min-width="210">
                <template #default="{ row }">
                    <span v-if="row.jobType">{{ jobLabel[row.jobType] }}{{ row.pending ? '中' : '失败' }}</span>
                    <p v-if="row.failedReason" class="failure">{{ row.failedReason }}（{{ row.attempts }}/4）</p>
                    <span v-else-if="row.warningCount">{{ row.warningCount }} 项待复核</span>
                </template>
            </el-table-column>
            <el-table-column label="操作" min-width="280">
                <template #default="{ row }">
                    <el-button v-if="!row.deleted" text type="primary" @click="openDetail(row.id)">预览</el-button>
                    <el-button v-if="!row.deleted && !row.pending" text @click="openUpload(row)">替换</el-button>
                    <el-button v-if="!row.pending && row.jobType" text type="warning"
                        @click="mutate(row.id, () => retryKnowledgeDocument(row.id))">重试</el-button>
                    <el-button v-if="!row.deleted && ['PUBLISHED', 'FAILED', 'QUEUED'].includes(row.indexStatus)"
                        text type="warning" @click="confirmOffline(row)">下线</el-button>
                    <el-button v-if="!row.deleted" text type="danger" @click="confirmDelete(row)">删除</el-button>
                </template>
            </el-table-column>
        </el-table>
        <el-pagination class="pagination" v-model:current-page="currentPage" :page-size="20"
            layout="prev, pager, next, total" :total="total" @current-change="refresh" />

        <el-dialog v-model="uploadVisible" :title="replacement ? '替换文档' : '导入文档'" width="min(580px, 94vw)"
            :close-on-click-modal="false" :close-on-press-escape="!uploading" :show-close="!uploading">
            <el-form label-position="top">
                <el-form-item label="知识分类">
                    <el-select v-model="categoryId" placeholder="请选择分类" :disabled="uploading">
                        <el-option v-for="option in categoryOptions" :key="option.value"
                            :label="option.label" :value="option.value" />
                    </el-select>
                </el-form-item>
                <el-form-item label="文档文件">
                    <el-upload v-model:file-list="selectedFiles" :auto-upload="false" :disabled="uploading"
                        :multiple="!replacement" :limit="replacement ? 1 : undefined" accept=".pdf,.docx,.doc,.txt,.md"
                        :on-exceed="() => ElMessage.warning('请先移除已选文件')">
                        <el-button>选择文件</el-button>
                        <template #tip><div class="el-upload__tip">支持 PDF、DOCX、DOC、TXT、MD，默认每个文件最多 30 MB。</div></template>
                    </el-upload>
                </el-form-item>
            </el-form>
            <p v-if="replacement">替换后，旧版本将退出咨询检索。请审核并发布新版本。</p>
            <ul v-if="uploadResults.length" class="upload-results">
                <li v-for="(item, i) in uploadResults" :key="i" :class="{ failure: !item.ok }">
                    {{ item.name }} · {{ item.message }}
                </li>
            </ul>
            <template #footer>
                <el-button :disabled="uploading" @click="uploadVisible = false">关闭</el-button>
                <el-button type="primary" :loading="uploading" :disabled="!categoryId || !selectedFiles.length"
                    @click="submitUpload">提交{{ selectedFiles.length > 1 ? '所选文件' : '' }}</el-button>
            </template>
        </el-dialog>

        <el-dialog v-model="detailVisible" title="解析预览" width="min(1020px, 96vw)" @closed="clearPreview">
            <div v-if="detail" v-loading="previewLoading">
                <el-descriptions :title="detail.originalName" :column="2" border>
                    <el-descriptions-item label="格式 / 大小">{{ detail.format }} / {{ displaySize(detail.sizeBytes) }}</el-descriptions-item>
                    <el-descriptions-item label="分类">{{ detail.categoryName || '—' }}</el-descriptions-item>
                    <el-descriptions-item label="上传时间">{{ displayTime(detail.createdAt) }}</el-descriptions-item>
                    <el-descriptions-item label="文档版本 / 索引版本">{{ detail.version }} / {{ detail.activeIndexVersion || '—' }}</el-descriptions-item>
                    <el-descriptions-item label="解析 / 向量">{{ parseLabel[detail.parseStatus] }} / {{ indexLabel[detail.indexStatus] }}</el-descriptions-item>
                    <el-descriptions-item label="预览统计">{{ detail.blockCount }} 个区块 · {{ detail.chunkCount }} 个分块 · 过滤 {{ detail.filteredCount }} 项</el-descriptions-item>
                    <el-descriptions-item label="SHA-256" :span="2"><code class="file-hash">{{ detail.sha256 }}</code></el-descriptions-item>
                </el-descriptions>
                <p v-if="detail.failedReason" class="failure">{{ detail.failedReason }}</p>
                <el-button class="download" @click="downloadOriginal">下载原始文档</el-button>
                <el-tabs v-model="previewTab" @tab-change="resetPreviewPage">
                    <el-tab-pane label="解析内容" name="all" />
                    <el-tab-pane label="表格" name="TABLE" />
                    <el-tab-pane label="图片与 OCR" name="IMAGE" />
                    <el-tab-pane label="页眉页脚" name="FILTER" />
                    <el-tab-pane label="分块" name="chunks" />
                </el-tabs>
                <el-empty v-if="!previewRows.length && !previewLoading" description="此页暂无内容" :image-size="72" />
                <article v-for="(block, index) in previewRows" :key="block.id || index" class="preview-block">
                    <p class="block-meta">
                        <span v-if="block.sortOrder">#{{ block.sortOrder }} · </span>
                        {{ kindLabel[block.kind || block.contentType] }}
                        <span v-if="block.page || block.pageNumber"> · 第 {{ block.page || block.pageNumber }} 页</span>
                        <span v-if="block.section || block.sectionTitle"> · {{ block.section || block.sectionTitle }}</span>
                        <span v-if="block.indexVersion"> · 索引 {{ block.indexVersion }}</span>
                    </p>
                    <DocumentTablePreview v-if="block.table" :table="block.table" :image-urls="imageUrls"
                        @load-preview="loadImage" />
                    <template v-else-if="block.image">
                        <img v-if="imageUrls[block.image.id]" :src="imageUrls[block.image.id]" :alt="block.image.caption || '提取图片'">
                        <el-button v-else-if="block.image.id" @click="loadImage(block.image.id)">查看图片 / 下载</el-button>
                        <p v-if="block.image.caption">{{ block.image.caption }}</p>
                        <details v-if="block.image.nearbyText"><summary>附近正文</summary><pre>{{ block.image.nearbyText }}</pre></details>
                        <p>OCR {{ ocrLabel[block.image.ocrStatus] }}<span v-if="block.image.ocrError"> · {{ block.image.ocrError }}</span></p>
                        <pre v-if="block.text">{{ block.text }}</pre>
                        <pre v-if="block.image.visualDescription">{{ block.image.visualDescription }}</pre>
                    </template>
                    <template v-else-if="block.filter">
                        <p>已过滤 {{ block.filter.removed.length }} 项</p>
                        <ul v-if="block.filter.removed.length"><li v-for="(line, i) in block.filter.removed" :key="i">{{ line }}</li></ul>
                        <details><summary>清洗前</summary><pre>{{ block.filter.before }}</pre></details>
                        <details><summary>清洗后</summary><pre>{{ block.filter.after }}</pre></details>
                    </template>
                    <DocumentFormulaText v-else-if="block.formulas?.length" :text="block.text"
                        :formulas="block.formulas" :image-urls="imageUrls" @load-preview="loadImage" />
                    <pre v-else>{{ block.text || block.content }}</pre>
                </article>
                <div class="pagination">
                    <el-button :disabled="previewPage === 1 || previewLoading" @click="stepPreview(-1)">上一页</el-button>
                    <span>第 {{ previewPage }} 页</span>
                    <el-button :disabled="!previewHasNext || previewLoading" @click="stepPreview(1)">下一页</el-button>
                </div>
                <el-checkbox v-if="canPublish && detail.warningCount" v-model="reviewed"
                    class="review-check">已复核 {{ detail.warningCount }} 项表格、图片或公式提示</el-checkbox>
            </div>
            <template #footer>
                <el-button @click="detailVisible = false">关闭</el-button>
                <el-button v-if="detail && detail.parseStatus === 'READY' && !detail.pending"
                    @click="redoOcr">重试 OCR</el-button>
                <el-button v-if="canPublish" type="primary" :disabled="Boolean(detail.warningCount && !reviewed)"
                    :loading="acting" @click="publish">{{ detail.indexStatus === 'PUBLISHED' ? '重新向量化' : '审核并发布' }}</el-button>
            </template>
        </el-dialog>
    </section>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox, dayjs } from 'element-plus'
import PageHead from '@/components/PageHead.vue'
import DocumentTablePreview from '@/components/DocumentTablePreview.vue'
import DocumentFormulaText from '@/components/DocumentFormulaText.vue'
import {
    categoryTree, getKnowledgeDocumentPage, uploadKnowledgeDocument, replaceKnowledgeDocument,
    getKnowledgeDocument, getKnowledgeDocumentBlocks, getKnowledgeDocumentChunks, readKnowledgeDocumentFile,
    publishKnowledgeDocument, offlineKnowledgeDocument, deleteKnowledgeDocument, retryKnowledgeDocument,
    retryKnowledgeDocumentOcr
} from '@/api/admin'

const parseLabel = { QUEUED: '排队 / 处理中', READY: '已解析', FAILED: '失败' }
const indexLabel = { UNPUBLISHED: '待审核', QUEUED: '排队 / 处理中', PUBLISHED: '已发布', OFFLINE: '已下线', FAILED: '失败' }
const jobLabel = { PARSE: '解析', OCR: 'OCR 重处理', INDEX: '向量化', OFFLINE: '向量清理', DELETE: '删除清理' }
const kindLabel = { HEADING: '标题', TEXT: '正文', TABLE: '表格', IMAGE: '图片', FILTER: '清洗记录' }
const ocrLabel = { DONE: '完成', EMPTY: '未识别到文字', NOT_CONFIGURED: '未配置', FAILED: '失败', UNSUPPORTED: '格式不支持', SKIPPED: '已跳过' }
const displayTime = value => value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '—'
const displaySize = bytes => bytes < 1024 ? bytes + ' B' : (bytes / 1048576).toFixed(2) + ' MB'
const rows = ref([])
const total = ref(0)
const currentPage = ref(1)
const loading = ref(false)
const listError = ref('')
const uploadVisible = ref(false)
const selectedFiles = ref([])
const categoryId = ref()
const categoryOptions = ref([])
const replacement = ref()
const uploading = ref(false)
const uploadResults = ref([])
const detailVisible = ref(false)
const detail = ref()
const previewTab = ref('all')
const previewPage = ref(1)
const previewRows = ref([])
const previewHasNext = ref(false)
const imageUrls = ref({})
const previewLoading = ref(false)
const reviewed = ref(false)
const acting = ref(false)
let listRequest = 0
let previewRequest = 0
let detailRequest = 0
let pollTimer
let mounted = false
const canPublish = computed(() => detail.value?.parseStatus === 'READY' && !detail.value.pending && detail.value.chunkCount > 0)

async function refresh(silent = false) {
    const request = ++listRequest
    const page = currentPage.value
    if (!silent) loading.value = true
    try {
        const data = await getKnowledgeDocumentPage({ page, size: 20 })
        if (request !== listRequest) return
        if (!data.records.length && page > 1) {
            currentPage.value = page - 1
            return refresh(silent)
        }
        rows.value = data.records
        total.value = data.total
        listError.value = ''
    } catch (error) {
        if (request === listRequest) listError.value = error.message || '获取文档列表失败'
    } finally {
        if (request === listRequest) loading.value = false
    }
}

function categoryChoices(nodes, depth = 0) {
    return (nodes || []).flatMap(node => [
        ...(node.status === 1 ? [{ value: node.id, label: '　'.repeat(depth) + node.categoryName }] : []),
        ...categoryChoices(node.children, depth + 1)
    ])
}

async function openUpload(row) {
    try {
        categoryOptions.value = categoryChoices(await categoryTree())
        replacement.value = row
        categoryId.value = categoryOptions.value.some(item => item.value === row?.categoryId) ? row.categoryId : undefined
        selectedFiles.value = []
        uploadResults.value = []
        uploadVisible.value = true
    } catch (error) { ElMessage.error(error.message) }
}

async function submitUpload() {
    if (uploading.value) return
    uploading.value = true
    uploadResults.value = []
    const files = [...selectedFiles.value]
    try {
        for (const item of files) {
            try {
                if (replacement.value) await replaceKnowledgeDocument(replacement.value.id, item.raw, categoryId.value)
                else await uploadKnowledgeDocument(item.raw, categoryId.value)
                uploadResults.value.push({ name: item.name, ok: true, message: '已提交解析' })
                selectedFiles.value = selectedFiles.value.filter(file => file.uid !== item.uid)
            } catch (error) {
                uploadResults.value.push({ name: item.name, ok: false, message: error.message })
            }
        }
        await refresh()
    } finally { uploading.value = false }
}

async function openDetail(id) {
    const request = ++detailRequest
    clearImages()
    previewRequest++
    previewRows.value = []
    previewHasNext.value = false
    previewTab.value = 'all'
    previewPage.value = 1
    reviewed.value = false
    try {
        const data = await getKnowledgeDocument(id)
        if (request !== detailRequest || !mounted) return
        detail.value = data
        detailVisible.value = true
        await loadPreview()
    } catch (error) {
        if (request === detailRequest) ElMessage.error(error.message)
    }
}

function clearImages() {
    Object.values(imageUrls.value).forEach(url => URL.revokeObjectURL(url))
    imageUrls.value = {}
}
function clearPreview() {
    detailRequest++
    previewRequest++
    detail.value = undefined
    clearImages()
}

async function loadPreview() {
    if (!detail.value) return
    const request = ++previewRequest
    clearImages()
    previewLoading.value = true
    const id = detail.value.id
    const size = 5
    const params = { page: previewPage.value, size }
    try {
        const data = previewTab.value === 'chunks'
            ? await getKnowledgeDocumentChunks(id, params)
            : await getKnowledgeDocumentBlocks(id, { ...params, kind: previewTab.value === 'all' ? undefined : previewTab.value })
        if (request !== previewRequest) return
        previewRows.value = data
        previewHasNext.value = data.length === size
        void showUnconvertedFormulaImages(data, request)
    } catch (error) {
        if (request === previewRequest) ElMessage.error(error.message)
    } finally {
        if (request === previewRequest) previewLoading.value = false
    }
}
function resetPreviewPage() { previewPage.value = 1; loadPreview() }
function stepPreview(direction) { previewPage.value += direction; loadPreview() }

function saveBlob(blob, name) {
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = name
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
}
async function downloadOriginal() {
    const { id, originalName } = detail.value
    try { saveBlob(await readKnowledgeDocumentFile(id, 'original'), originalName) }
    catch (error) { ElMessage.error(error.message) }
}
async function showUnconvertedFormulaImages(blocks, request) {
    const previews = new Set()
    for (const block of blocks) {
        const formulas = [...(block.formulas || [])]
        for (const row of block.table?.rows || []) {
            for (const cell of row.cells) formulas.push(...(cell.formulas || []))
        }
        for (const formula of formulas) {
            if (formula.status === 'REVIEW_REQUIRED' && formula.previewId) previews.add(formula.previewId)
        }
    }
    for (const id of previews) {
        if (request !== previewRequest) return
        await loadImage(id, false)
    }
}

async function loadImage(imageId, allowDownload = true) {
    const request = previewRequest
    try {
        const blob = await readKnowledgeDocumentFile(detail.value.id, 'images/' + imageId)
        if (request !== previewRequest) return
        if (blob.type === 'image/png') {
            if (imageUrls.value[imageId]) URL.revokeObjectURL(imageUrls.value[imageId])
            imageUrls.value = { ...imageUrls.value, [imageId]: URL.createObjectURL(blob) }
        } else if (allowDownload) saveBlob(blob, imageId + '.bin')
    } catch (error) {
        if (allowDownload) ElMessage.error(error.message)
    }
}

async function mutate(id, action) {
    if (acting.value) return
    acting.value = true
    try {
        await action()
        ElMessage.success('操作已提交')
        await refresh()
        if (detailVisible.value && detail.value?.id === id) await openDetail(id)
    } catch (error) { ElMessage.error(error.message) }
    finally { acting.value = false }
}
async function confirmOffline(row) {
    try { await ElMessageBox.confirm('确认立即下线此文档并清理向量？', '下线文档', { type: 'warning' }) }
    catch { return }
    await mutate(row.id, () => offlineKnowledgeDocument(row.id))
}
async function confirmDelete(row) {
    try { await ElMessageBox.confirm('删除后将清理原始文件、解析结果及向量。确认删除？', '删除文档', { type: 'warning' }) }
    catch { return }
    await mutate(row.id, () => deleteKnowledgeDocument(row.id))
}
async function redoOcr() {
    const { id, indexStatus } = detail.value
    if (indexStatus === 'PUBLISHED') {
        try { await ElMessageBox.confirm('重试 OCR 会先将此文档移出检索，完成后需要重新审核发布。', '重试 OCR') }
        catch { return }
    }
    await mutate(id, () => retryKnowledgeDocumentOcr(id))
}
function publish() {
    const { id, reviewKey } = detail.value
    return mutate(id, () => publishKnowledgeDocument(id, { reviewKey, acknowledgeWarnings: reviewed.value }))
}

onMounted(async () => {
    mounted = true
    await refresh()
    if (!mounted) return
    pollTimer = setInterval(async () => {
        if (loading.value || !rows.value.some(row => row.pending)) return
        await refresh(true)
        if (detailVisible.value && detail.value?.pending) {
            const updated = rows.value.find(row => row.id === detail.value.id)
            if (updated && !updated.pending) await openDetail(updated.id)
        }
    }, 5000)
})
onUnmounted(() => { mounted = false; clearInterval(pollTimer); listRequest++; clearPreview() })
</script>

<style scoped>
.document-list { margin-top: 16px; }
.pagination { margin: 16px 0; display: flex; align-items: center; gap: 12px; }
.failure { color: var(--el-color-danger); }
.download, .review-check { margin-top: 12px; }
.file-hash { overflow-wrap: anywhere; }
.preview-block { border-bottom: 1px solid var(--el-border-color-light); padding: 12px 0; }
.block-meta { color: var(--el-text-color-secondary); margin: 0 0 8px; }
.preview-block img { display: block; max-width: min(100%, 560px); max-height: 400px; }
.preview-block pre { font-family: inherit; white-space: pre-wrap; overflow-wrap: anywhere; max-height: 440px; overflow: auto; }
.upload-results { padding-left: 20px; }
</style>
