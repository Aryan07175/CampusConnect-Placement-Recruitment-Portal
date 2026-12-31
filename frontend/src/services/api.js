import axios from 'axios'

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080',
  headers: { 'Content-Type': 'application/json' },
})

// Attach JWT token on every request
api.interceptors.request.use((config) => {
  const token = localStorage.getItem('cc_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

// Handle 401 globally — clear storage and redirect to login (except auth requests)
api.interceptors.response.use(
  (res) => res,
  (err) => {
    const requestUrl = err.config?.url ?? ''
    const isAuthRequest = requestUrl.includes('/api/auth/')
    if (err.response?.status === 401 && !isAuthRequest) {
      localStorage.removeItem('cc_token')
      localStorage.removeItem('cc_user')
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }
    return Promise.reject(err)
  }
)

export default api
