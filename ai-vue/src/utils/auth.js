const TOKEN_KEY = 'token'
const USER_INFO_KEY = 'userInfo'

export const getToken = () => localStorage.getItem(TOKEN_KEY)

export const getStoredUserInfo = () => {
  const rawUserInfo = localStorage.getItem(USER_INFO_KEY)
  if (!rawUserInfo) return null

  try {
    const userInfo = JSON.parse(rawUserInfo)
    return userInfo && typeof userInfo === 'object' ? userInfo : null
  } catch {
    return null
  }
}

export const saveAuthSession = (token, userInfo) => {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_INFO_KEY, JSON.stringify(userInfo))
}

export const clearAuthSession = () => {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_INFO_KEY)
}
