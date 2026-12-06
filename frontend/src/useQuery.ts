import { ref, shallowRef } from 'vue'
import { errorMessage } from './api/client'

export function useQuery<T>() {
  const data = shallowRef<T>()
  const loading = ref(false)
  const error = ref('')
  let version = 0

  function reset() {
    version++
    data.value = undefined
    loading.value = false
    error.value = ''
  }

  async function run(fetchData: () => Promise<T>) {
    const requestVersion = ++version
    loading.value = true
    error.value = ''
    try {
      const result = await fetchData()
      if (version === requestVersion) data.value = result
    } catch (cause) {
      if (version === requestVersion) error.value = errorMessage(cause)
    } finally {
      if (version === requestVersion) loading.value = false
    }
  }

  return { data, loading, error, reset, run }
}
