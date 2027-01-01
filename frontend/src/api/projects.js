import http from './http'

// ---------- 项目 ----------
export function listProjects() {
  return http.get('/api/projects')
}

export function createProject(name, framework) {
  const payload = {}
  if (name) payload.name = name
  if (framework) payload.framework = framework
  return http.post('/api/projects', payload)
}

export function getProject(projectId) {
  return http.get(`/api/projects/${encodeURIComponent(projectId)}`)
}

export function renameProject(projectId, name) {
  return http.put(`/api/projects/${encodeURIComponent(projectId)}`, { name })
}

export function deleteProject(projectId) {
  return http.delete(`/api/projects/${encodeURIComponent(projectId)}`)
}

export function getProjectFiles(projectId) {
  return http.get(`/api/projects/${encodeURIComponent(projectId)}/files`)
}

// ---------- 消息 ----------
export function listMessages(projectId) {
  return http.get(`/api/projects/${encodeURIComponent(projectId)}/messages`)
}

// ---------- 版本 ----------
export function listVersions(projectId) {
  return http.get(`/api/projects/${encodeURIComponent(projectId)}/versions`)
}

export function getVersionFiles(projectId, versionId) {
  return http.get(
    `/api/projects/${encodeURIComponent(projectId)}/versions/${encodeURIComponent(versionId)}/files`
  )
}

export function rollbackVersion(projectId, versionId) {
  return http.post(
    `/api/projects/${encodeURIComponent(projectId)}/versions/${encodeURIComponent(versionId)}/rollback`
  )
}

// ---------- 构建任务 ----------
export function getBuildJob(jobId) {
  return http.get(`/api/build/jobs/${encodeURIComponent(jobId)}`)
}

export function getBuildLog(jobId) {
  return http.get(`/api/build/jobs/${encodeURIComponent(jobId)}/log`)
}

export function retryBuild(jobId) {
  return http.post(`/api/build/jobs/${encodeURIComponent(jobId)}/retry`)
}

export function repairBuild(jobId) {
  return http.post(`/api/build/jobs/${encodeURIComponent(jobId)}/repair`)
}

// ---------- 发布 ----------
export function getPublish(projectId) {
  return http.get(`/api/projects/${encodeURIComponent(projectId)}/publish`)
}

export function publishProject(projectId) {
  return http.post(`/api/projects/${encodeURIComponent(projectId)}/publish`)
}

export function unpublishProject(projectId) {
  return http.delete(`/api/projects/${encodeURIComponent(projectId)}/publish`)
}

// ---------- 导出 ZIP ----------
export async function exportProject(projectId, versionId) {
  const params = versionId ? { versionId } : {}
  const response = await http.get(`/api/projects/${encodeURIComponent(projectId)}/export`, {
    params,
    responseType: 'blob',
    timeout: 120000,
  })
  let filename = 'atoms-export.zip'
  const headerName = response.headers?.['x-export-filename']
  if (headerName) {
    try {
      filename = decodeURIComponent(headerName)
    } catch (e) {
      // keep default
    }
  } else {
    const disposition = response.headers?.['content-disposition'] || ''
    const match = disposition.match(/filename\*=UTF-8''([^;]+)/i)
    if (match) {
      try {
        filename = decodeURIComponent(match[1])
      } catch (e) {
        // keep default
      }
    }
  }
  const blob = response.data
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 5000)
  return filename
}
