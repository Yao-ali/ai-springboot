import axios from 'axios'
import { ElMessage } from 'element-plus'
import { clearAuthSession, getToken } from '@/utils/auth'
import { redirectToLogin } from '@/utils/authNavigation'

const authenticationFailureCodes = new Set(['401', 'A0230', 'A0231', 'A0301'])
let authFailureInProgress = false
let accessDeniedMessageVisible = false

const isLoginRequest = (config) => config?.url?.includes('/user/login')

const handleAuthFailure = (message) => {
  if (authFailureInProgress) return

  authFailureInProgress = true
  const hadToken = Boolean(getToken())
  clearAuthSession()
  if (hadToken) {
    ElMessage.error(message)
  }

  // 延迟到当前请求完成后导航，避免路由守卫验证登录态时产生嵌套导航。
  queueMicrotask(() => {
    Promise.resolve(redirectToLogin())
      .catch(() => null)
      .finally(() => {
        setTimeout(() => {
          authFailureInProgress = false
        }, 100)
      })
  })
}

const handleAccessDenied = (message = '无权访问') => {
  if (accessDeniedMessageVisible) return

  accessDeniedMessageVisible = true
  ElMessage.warning(message)
  setTimeout(() => {
    accessDeniedMessageVisible = false
  }, 1000)
}

// 创建axios实例
const service = axios.create({
  baseURL: '/api', // 请求的前缀
  timeout: 5000, // 请求的超时时间
})

// 请求拦截器
service.interceptors.request.use(
  (config) => {
    // 在发送请求之前做些什么
    const token = getToken()
    if (token) {
      config.headers['token'] = token
    }
    return config
  },
  (error) => {
    // 对请求错误做些什么
    return Promise.reject(error)
  }
)

// 响应拦截器
service.interceptors.response.use(
  async (response) => {
    let { data } = response
    const { config } = response
    if (config.responseType === 'blob' && data instanceof Blob) {
      if (!data.type.includes('json')) return data
      try {
        data = JSON.parse(await data.text())
      } catch {
        return Promise.reject(new Error('文档文件返回格式异常'))
      }
    }
    if (String(data?.code) === '200') {
      return data.data
    }

    const message = data?.msg || '请求失败，请稍后重试'
    if (authenticationFailureCodes.has(String(data?.code)) && !isLoginRequest(config)) {
      handleAuthFailure(message)
    }
    return Promise.reject(new Error(message))
  },
  (error) => {
    const message = error.response?.data?.msg || error.message || '网络请求失败，请稍后重试'
    const status = error.response?.status
    const responseCode = String(error.response?.data?.code || '')
    if (
      !isLoginRequest(error.config) &&
      (status === 401 || authenticationFailureCodes.has(responseCode))
    ) {
      handleAuthFailure(message)
    } else if (status === 403) {
      handleAccessDenied(error.response?.data?.msg || '无权访问')
    }
    return Promise.reject(new Error(message))
  }
)

export default service
