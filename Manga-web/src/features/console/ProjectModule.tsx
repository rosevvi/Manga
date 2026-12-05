import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { deleteProject } from '@/api/projectApi'
import { toast } from '@/stores/toastStore'
import ProjectSettingsDialog from '@/components/ProjectSettingsDialog'
import { useWorkspaceConfirm } from '@/components/WorkspaceConfirmDialog'
import ProjectDirectory from './ProjectDirectory'

interface ProjectModuleProps {
  accessToken?: string | null
  projects: any[]
  loading: boolean
  error?: string
  onProjectsChanged: () => void | Promise<unknown>
  onOpenProject: (project: any) => void
}

/** 项目列表与复用的项目创建/编辑设置弹窗。 */
export default function ProjectModule({
  accessToken,
  projects,
  loading,
  error,
  onProjectsChanged,
  onOpenProject,
}: ProjectModuleProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const token = accessToken ?? ''
  const [editorOpen, setEditorOpen] = useState(false)
  const [editingProject, setEditingProject] = useState<any>(null)
  const [actionError, setActionError] = useState('')

  const deleteMutation = useMutation({
    mutationFn: (projectId: number) => deleteProject(token, projectId),
    onSuccess: async () => {
      await onProjectsChanged()
      setActionError('')
      toast.success('项目已删除')
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '删除项目失败')
    },
  })

  const openCreate = () => {
    setEditingProject(null)
    setActionError('')
    setEditorOpen(true)
  }

  const openEdit = (project: any) => {
    setEditingProject(project)
    setActionError('')
    setEditorOpen(true)
  }

  const removeProject = async (project: any) => {
    const accepted = await confirm({
      title: t('confirm.deleteProjectTitle'),
      message: t('projects.deleteConfirm', { name: project.name }),
      confirmLabel: t('common.delete'),
      danger: true,
    })
    if (!accepted) return
    deleteMutation.mutate(project.id)
  }

  return (
    <section aria-labelledby="projects-title">
      <ProjectDirectory
        projects={projects}
        loading={loading}
        error={error}
        actionError={!editorOpen ? actionError : ''}
        onOpen={onOpenProject}
        onCreate={openCreate}
        onEdit={openEdit}
        onDelete={removeProject}
      />

      <ProjectSettingsDialog
        open={editorOpen}
        accessToken={token}
        project={editingProject}
        onOpenChange={(open) => {
          setEditorOpen(open)
          if (!open) setEditingProject(null)
        }}
        onSaved={async (savedProject, wasCreate) => {
          await onProjectsChanged()
          if (wasCreate && savedProject?.id) onOpenProject(savedProject)
        }}
      />
    </section>
  )
}
