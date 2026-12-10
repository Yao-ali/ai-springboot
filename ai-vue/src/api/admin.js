import service from '@/utils/request'

export function login(data) {
    return service.post('/user/login', data)
}

export function getCurrentUser() {
    return service.get('/user/current')
}


export function categoryTree() {
    return service.get('/knowledge/category/tree')
}

export function articlePage(params) {
    const { currentPage, size, ...rest } = params || {}
    return service.get('/knowledge/article/page', {
        params: {
            ...rest,
            pageNum: currentPage || 1,
            pageSize: size || 10
        }
    })
}

export function uploadFile(file, businessInfo) {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('businessType', 'ARTICLE')
    formData.append('businessId', businessInfo.businessId)
    formData.append('businessField', 'cover')

    return service.post('/file/upload', formData, {
        headers: {
            'Content-Type': 'multipart/form-data'
        }
    })
}


export function createArticle(data) {
    return service.post('/knowledge/article', data)
}

export function getArticleDetail(id) {
    return service.get(`/knowledge/article/${id}`)
}


export function updateArticle(id, data) {
    return service.put(`/knowledge/article/${id}`, data)
}

export function changeArticleStatus(id, data) {
    return service.put(`/knowledge/article/${id}/status`, data)
}

export function deleteArticle(id) {
    return service.delete(`/knowledge/article/${id}`)
}

export function getConsultationPage(params) {
    return service.get('/psychological-chat/sessions', { params })
}

export function getSessionDetail(sessionId) {
    return service.get(`/psychological-chat/sessions/${sessionId}/messages`)
}

export function getEmotionalPage(params) {
    const {
        current,
        size,
        moodScoreRange,
        ...rest
    } = params || {}
    const requestParams = {
        ...rest,
        pageNum: current || 1,
        pageSize: size || 10
    }

    if (moodScoreRange) {
        const [min, max] = moodScoreRange.split('-').map(Number)
        if (Number.isInteger(min) && Number.isInteger(max)) {
            requestParams.moodScoreMin = min
            requestParams.moodScoreMax = max
        }
    }

    return service.get('/emotion-diary/admin/page', { params: requestParams })
}

export function deleteEmotional(id) {
    return service.delete(`/emotion-diary/admin/${id}`)
}

export function getAnalyticsOverview() {
    return service.get(`/data-analytics/overview`)
}

const documentPath = '/admin/knowledge/documents'
const documentUrl = id => `${documentPath}/${id}`

export function getKnowledgeDocumentPage(params) {
    return service.get(documentPath, { params })
}

function documentForm(file, categoryId) {
    const data = new FormData()
    data.append('file', file)
    data.append('categoryId', categoryId)
    return data
}

export function uploadKnowledgeDocument(file, categoryId) {
    return service.post(documentPath, documentForm(file, categoryId), { timeout: 120000 })
}

export function replaceKnowledgeDocument(id, file, categoryId) {
    return service.put(`${documentUrl(id)}/file`, documentForm(file, categoryId), { timeout: 120000 })
}

export function getKnowledgeDocument(id) {
    return service.get(documentUrl(id))
}

export function getKnowledgeDocumentBlocks(id, params) {
    return service.get(`${documentUrl(id)}/blocks`, { params })
}

export function getKnowledgeDocumentChunks(id, params) {
    return service.get(`${documentUrl(id)}/chunks`, { params })
}

export function readKnowledgeDocumentFile(id, resource) {
    return service.get(`${documentUrl(id)}/${resource}`, { responseType: 'blob', timeout: 120000 })
}

export function publishKnowledgeDocument(id, review) {
    return service.post(`${documentUrl(id)}/publish`, review)
}

export function offlineKnowledgeDocument(id) {
    return service.post(`${documentUrl(id)}/offline`)
}

export function deleteKnowledgeDocument(id) {
    return service.delete(documentUrl(id))
}

export function retryKnowledgeDocument(id) {
    return service.post(`${documentUrl(id)}/retry`)
}

export function retryKnowledgeDocumentOcr(id) {
    return service.post(`${documentUrl(id)}/retry-ocr`)
}
