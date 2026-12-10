<template>
    <div>
        <el-tabs v-model="libraryTab">
            <el-tab-pane label="知识文章" name="articles" />
            <el-tab-pane label="文档知识库" name="documents" />
        </el-tabs>
        <DocumentLibrary v-if="libraryTab === 'documents'" />
        <div v-show="libraryTab === 'articles'">
        <PageHead title="知识文章">
            <template #buttons>
                <el-button @click="handleEdit({})" type="primary">新增</el-button>
            </template>
        </PageHead>
        <TableSearch :formItem="formItem" @search="handleSearch" />
        <el-table v-loading="loading" :data="tableData" style="width: 100%;margin-top: 25px">
            <el-table-column width="450" label="文章标题" fixed="left">
                <template #default="scope">
                    <div style="display: flex; align-items: center">
                        <el-icon><timer /></el-icon>
                        <span>{{ scope.row.title }}</span>
                    </div>
                </template>
            </el-table-column>
             <el-table-column  label="分类" width="200">
                <template #default="scope">
                    <div style="display: flex; align-items: center">
                        <el-icon><timer /></el-icon>
                        <span>{{ categoryMap[scope.row.categoryId] }}</span>
                    </div>
                </template>
            </el-table-column>
            <el-table-column prop="authorName" label="作者" width="150" />
            <el-table-column prop="readCount" label="阅读量" width="150" />
            <el-table-column label="状态" width="120">
                <template #default="scope">
                    <el-tag :type="getStatusType(scope.row.status)">{{ getStatusText(scope.row.status) }}</el-tag>
                </template>
            </el-table-column>
            <el-table-column label="发布时间" width="180">
                <template #default="scope">
                    {{ formatPublishedAt(scope.row.publishedAt) }}
                </template>
            </el-table-column>
            <el-table-column  label="操作" width="240" fixed="right">
                <template #default="scope">
                    <el-button @click="handleEdit(scope.row)" text type="primary">编辑</el-button>
                    <el-button @click="handlePublish(scope.row)" v-if="scope.row.status === 0 || scope.row.status === 2" text type="success">发布</el-button>
                    <el-button @click="handleUnpublish(scope.row)" v-if="scope.row.status === 1" text type="warning">下线</el-button>
                    <el-button @click="handleDelete(scope.row)" text type="danger">删除</el-button>
                </template>
            </el-table-column>
        </el-table>
        <el-pagination
         style="margin-top: 25px"
         :page-size="pagination.size"
         :current-page="pagination.currentPage"
         layout="prev, pager, next"
         :total="pagination.total"
         @current-change="handleChange"
         />
         <ArticleDialog v-model:modelValue="dialogVisible" :article="currentArticle" :categories="categories" @success="handleSuccess" />
        </div>
    </div>
</template>
<script setup>
import { onMounted, ref, reactive } from 'vue'
import PageHead from '@/components/PageHead.vue'
import TableSearch from '@/components/TableSearch.vue'
import { categoryTree, articlePage, getArticleDetail, changeArticleStatus, deleteArticle } from '@/api/admin'
import ArticleDialog from '@/components/ArticleDialog.vue'
import DocumentLibrary from '@/components/DocumentLibrary.vue'
import { ElMessageBox, ElMessage, dayjs } from 'element-plus'

const libraryTab = ref('articles')

const formItem = [
    { comp: 'input', prop: 'title', label: '文章标题', placeholder: '请输入文章标题' },
    { comp: 'select', prop: 'categoryId', label: '分类', placeholder: '请选择分类', options: [] },
    { comp: 'select', prop: 'status', label: '状态', placeholder: '请选择状态', options: [
        { label: '草稿', value: 0 },
        { label: '已发布', value: 1 },
        { label: '已下线', value: 2 }
    ] }
]

const pagination = reactive({ currentPage: 1, size: 10, total: 0 })
const searchParams = ref({})
const loading = ref(false)
const tableData = ref([])
const categoryMap = reactive({})
const categories = ref([])

const loadList = async () => {
    loading.value = true
    try {
        const { records, total } = await articlePage({
            currentPage: pagination.currentPage,
            size: pagination.size,
            ...searchParams.value
        })
        tableData.value = records
        pagination.total = total
    } catch (error) {
        tableData.value = []
        pagination.total = 0
        ElMessage.error(error.message || '获取文章列表失败')
    } finally {
        loading.value = false
    }
}

const handleSearch = (formData = {}) => {
    searchParams.value = { ...formData }
    pagination.currentPage = 1
    loadList()
}

const handleChange = (page) => {
    pagination.currentPage = page
    loadList()
}

const dialogVisible = ref(false)
const currentArticle = ref(null)
const handleSuccess = () => {
    dialogVisible.value = false
    loadList()
}

const handleEdit = async (row) => {
    if (!row.id) {
        currentArticle.value = null
        dialogVisible.value = true
        return
    }
    try {
        currentArticle.value = await getArticleDetail(row.id)
        dialogVisible.value = true
    } catch (error) {
        ElMessage.error(error.message || '获取文章详情失败')
    }
}

const runConfirmedAction = async (confirmOptions, action, successMessage) => {
    try {
        await ElMessageBox.confirm(confirmOptions.message, '确认', confirmOptions.options)
        await action()
        ElMessage.success(successMessage)
        await loadList()
    } catch (error) {
        if (error !== 'cancel' && error !== 'close') {
            ElMessage.error(error.message || '操作失败')
        }
    }
}

const handlePublish = (row) => runConfirmedAction(
    {
        message: `确认发布文章“${row.title}”吗？`,
        options: { confirmButtonText: '确认发布', cancelButtonText: '取消', type: 'info' }
    },
    () => changeArticleStatus(row.id, { status: 1 }),
    '发布成功'
)

const handleUnpublish = (row) => runConfirmedAction(
    {
        message: `确认下线文章“${row.title}”吗？`,
        options: { confirmButtonText: '确认下线', cancelButtonText: '取消', type: 'warning' }
    },
    () => changeArticleStatus(row.id, { status: 2 }),
    '下线成功'
)

const handleDelete = (row) => runConfirmedAction(
    {
        message: `确认删除文章“${row.title}”吗？`,
        options: { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'error' }
    },
    () => deleteArticle(row.id),
    '删除成功'
)

const flattenCategories = (nodes, depth = 0) => {
    const result = []
    for (const node of nodes || []) {
        categoryMap[node.id] = node.categoryName
        result.push({
            label: `${depth ? `${'　'.repeat(depth)}└─ ` : ''}${node.categoryName}${node.status === 0 ? '（已禁用）' : ''}`,
            value: node.id
        })
        result.push(...flattenCategories(node.children, depth + 1))
    }
    return result
}

const getStatusText = (status) => ({ 0: '草稿', 1: '已发布', 2: '已下线' })[status] || '未知'
const getStatusType = (status) => ({ 0: 'info', 1: 'success', 2: 'warning' })[status] || 'info'
const formatPublishedAt = (value) => value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '-'

onMounted(async () => {
    try {
        const data = await categoryTree()
        categories.value = flattenCategories(data)
        formItem[1].options = categories.value
    } catch (error) {
        ElMessage.error(error.message || '获取分类失败')
    }
    await loadList()
})
</script>
