<template>
  <div class="knowledge-container">
    <div class="header-section">
        <div class="header-content">
            <el-image :src="iconUrl" style="width: 60px;height: 60px"></el-image>
            <h1>心理知识库</h1>
        </div>
    </div>
    <div class="content" v-loading="loading">
        <!-- 左侧菜单 -->
         <div class="recommend-section">
            <div class="section-title">推荐阅读</div>
            <div class="recommend-list">
                <div v-for="item in recommendList" :key="item.id" class="recommend-item" @click="goToArticle(item.id)">
                    <h4>{{item.title}}</h4>
                    <p class="read-count">
                        <el-icon><Histogram /></el-icon>
                            阅读量 {{ item.readCount }}
                    </p>
                </div>
            </div>
         </div>
         <!-- 右侧内容 -->
         <div class="article-list">
            <el-empty v-if="!loading && articleList.length === 0" description="暂无已发布文章" />
            <div v-for="item in articleList" :key="item.id" class="article-item" @click="goToArticle(item.id)">
                <el-image style="width: 240px; height: 150px" :src="getImage(item.coverImage)"></el-image>
                <div class="info">
                    <div class="title">
                        <h3>{{ item.title }}</h3>
                        <el-tag Plain type="primary">{{ item.categoryName }}</el-tag>
                    </div>
                    <div :style="{marginTop: '10px'}">
                        <div class="flex-box">
                            <el-icon><Avatar /></el-icon>
                            <span>{{ item.authorName }}</span>
                        </div>
                        <div class="flex-box">
                            <el-icon><List /></el-icon>
                            <span>{{ formatArticleDate(item) }}</span>
                        </div>
                    </div>
                    <div :style="{marginTop: '10px'}">
                        <div class="flex-box">
                            <el-icon><Platform /></el-icon>
                            <span>观看人数 {{ item.readCount }}</span>
                        </div>
                    </div>
                </div>
            </div>
         </div>
    </div>
    <!-- 分页 -->
    <div v-if="pagination.total > 0" class="pagination-wrapper">
    <el-pagination 
        style="margin-top: 25px"
        :page-size="pagination.size"
        :current-page="pagination.currentPage"
        layout="prev, pager, next"
        :total="pagination.total"
        @current-change="handleChange" />
    </div>
  </div>
</template>
<script setup>
    import { dayjs, ElMessage } from 'element-plus'
    import { ref, reactive, onMounted } from 'vue'
    import { getKnowledgeList } from '@/api/frontend'
    import { fileBaseUrl } from '@/config/index.js'
    import { useRouter } from 'vue-router'

    const router = useRouter()
    
    import iconUrl from '@/assets/images/book.png'
    import { Platform } from '@element-plus/icons-vue'

    // 推荐阅读列表
    const recommendList = ref([])

    // 右侧列表数据
    const pagination = reactive({
        currentPage: 1,
        size: 10,
        total: 0
    })

    const articleList = ref([])
    const loading = ref(false)
    // 获取列表数据
    const getPageList = async () => {
        const params = {
            sortField: 'publishedAt',
            sortDirection: 'desc',
            ...pagination
        }
        loading.value = true
        try {
            const res = await getKnowledgeList(params)
            articleList.value = res.records
            pagination.total = res.total
        } catch (error) {
            articleList.value = []
            pagination.total = 0
            ElMessage.error(error.message || '获取知识文章失败')
        } finally {
            loading.value = false
        }
    }
    // 获取封面图片
    const getImage = (url) => {
        if (!url) return 'https://file.itndedu.com/psychology_ai.png'
        return /^https?:\/\//i.test(url) ? url : fileBaseUrl + url
    }

    const formatArticleDate = (article) => {
        const date = article.publishedAt || article.updatedAt
        return date ? dayjs(date).format('YYYY-MM-DD') : '-'
    }

    const handleChange = (page) => {
        pagination.currentPage = page
        getPageList()
    }

    // 跳转到详情
    const goToArticle = (id) => {
        router.push(`/knowledge/article/${id}`)
    }

    onMounted(async () => {
        // 获取推荐阅读列表
        const params = {
            sortField: 'readCount',
            sortDirection: 'desc',
            currentPage: 1,
            size: 5
        }
        getPageList()
        try {
            const res = await getKnowledgeList(params)
            recommendList.value = res.records
        } catch (error) {
            recommendList.value = []
            ElMessage.error(error.message || '获取推荐文章失败')
        }
    })
</script>
<style lang="scss" scoped>
    .knowledge-container {
    background: linear-gradient(135deg, #fafbfc 0%, #f7f9fc 50%, #f2f6fa 100%);
    .flex-box {
        display: flex;
        align-items: center;
        span {
            margin-left: 10px;
        }
    }
    .header-section {
        background: linear-gradient(135deg, #f59e0b 0%, #8b5cf6 100%);
        color: white;
        padding: 48px;
        .header-content {
            display: flex;
            align-items: center;
            gap: 12px;
        }
    }
    .content {
        display: flex;
        gap: 20px;
        margin: 0 auto;
        width: 1200px;
        padding: 20px;
        .recommend-section {
            width: 280px;
            background: white;
            border-radius: 12px;
            box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
            padding: 15px;
            height: 400px;
            .section-title {
                font-size: 12;
                font-weight: 600;
                color: #374151;
                margin-bottom: 10px;
                display: flex;
                align-items: center;
                gap: 5px;
            }
            .recommend-list {
                display: flex;
                flex-direction: column;
                gap: 1rem;
                .recommend-item {
                    border-left: 4px solid #f59e0b;
                    padding-left: 10px;
                    cursor: pointer;
                    .read-count {
                        margin-top: 15px;
                        font-size: 12px;
                        color: #6b7280;
                        display: flex;
                        align-items: center;
                        gap: 10px;
                    }
                }
            }
        }
        .article-list {
            flex: 1;
            .article-item {
                background: white;
                border-radius: 12px;
                box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
                padding: 15px;
                margin-bottom: 20px;
                display: flex;
                .info {
                    margin-left: 20px;
                    .title {
                        display: flex;
                        align-items: center;
                        gap: 10px;
                    }
                }
            }
        }
    }
    .pagination-wrapper {
        display: flex;
        justify-content: center;
        padding-bottom: 30px;
    }
}
</style>
