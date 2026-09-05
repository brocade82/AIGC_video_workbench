import axios from 'axios'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE ?? '/api',
  timeout: 30000
})

export function isBackendError(error: unknown) {
  return axios.isAxiosError(error) && error.response
}
