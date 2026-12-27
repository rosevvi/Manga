import { useTranslation } from 'react-i18next'
import { Play, Square } from 'lucide-react'
import { capabilityDisplayName } from '@/constants/agentProfile'
import type {
  AdminProjectOption,
  AgentConversationMessage,
  AgentTestRun,
  AgentVersionPreview,
} from '@/types/agentProfile'
import type { AiProviderConfig } from '@/types/aiProvider'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'

interface AdminAgentSandboxTestTabProps {
  storyAgent: boolean
  defaultModelOnly: boolean
  projects: AdminProjectOption[]
  models: AiProviderConfig[]
  agentEnabled: boolean
  busy: boolean
  testProject: string
  testModel: string
  testInstruction: string
  preview: AgentVersionPreview | null
  testRun: AgentTestRun | null
  testMessages: AgentConversationMessage[]
  testActive: boolean
  onTestProjectChange: (value: string) => void
  onTestModelChange: (value: string) => void
  onTestInstructionChange: (value: string) => void
  onPreview: () => void
  onStartTest: () => void
  onStopTest: () => void
}

/** Agent 只读沙箱编译预览与实时测试面板。 */
export default function AdminAgentSandboxTestTab({
  storyAgent,
  defaultModelOnly,
  projects,
  models,
  agentEnabled,
  busy,
  testProject,
  testModel,
  testInstruction,
  preview,
  testRun,
  testMessages,
  testActive,
  onTestProjectChange,
  onTestModelChange,
  onTestInstructionChange,
  onPreview,
  onStartTest,
  onStopTest,
}: AdminAgentSandboxTestTabProps) {
  const { t } = useTranslation()

  return (
    <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
      <div className="space-y-1">
        <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
          <Play className="h-4 w-4 text-zinc-400" />
          {t('adminAgents.test.title')}
        </h3>
        <p className="text-xs text-zinc-400">
          {t(storyAgent ? 'adminAgents.test.storyDescription' : 'adminAgents.test.description')}
        </p>
      </div>

      {!storyAgent && <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
        <div className="space-y-1.5">
          <Label>{t('adminAgents.test.projectLabel')}</Label>
          <WorkspaceSelect
            label={t('adminAgents.test.projectLabel')}
            value={testProject}
            disabled={busy}
            onChange={(val) => onTestProjectChange(String(val))}
            options={[
              { value: '', label: t('adminAgents.test.noProject') },
              ...projects.map((project) => ({ value: String(project.id), label: project.name })),
            ]}
          />
        </div>
        <div className="space-y-1.5">
          <Label>{t('adminAgents.test.modelLabel')}</Label>
          <WorkspaceSelect
            label={t('adminAgents.test.modelLabel')}
            value={defaultModelOnly ? '' : testModel}
            disabled={busy || defaultModelOnly}
            onChange={(val) => onTestModelChange(String(val))}
            options={[
              { value: '', label: t('adminAgents.test.defaultModel') },
              ...models
                .filter((m) => m.enabled && m.modelType === 'TEXT')
                .map((m) => ({ value: String(m.id), label: `${m.name} · ${m.defaultModel}` })),
            ]}
          />
        </div>
      </div>}

      <div className="space-y-1.5">
        <Label>{t(storyAgent ? 'adminAgents.test.storyInput' : 'adminAgents.test.instructionLabel')}</Label>
        <Textarea
          rows={storyAgent ? 7 : 3}
          maxLength={12000}
          value={testInstruction}
          disabled={busy}
          onChange={(event) => onTestInstructionChange(event.target.value)}
        />
      </div>

      <div className="flex flex-wrap gap-2">
        <Button
          variant="secondary"
          size="sm"
          disabled={busy || !testInstruction.trim() || !agentEnabled}
          onClick={onPreview}
        >
          {t('adminAgents.test.previewBtn')}
        </Button>
        <Button
          size="sm"
          disabled={busy || testActive || !preview || !agentEnabled}
          onClick={onStartTest}
        >
          <Play className="h-3.5 w-3.5" />
          <span>{t('adminAgents.test.startBtn')}</span>
        </Button>
      </div>

      {preview && (
        <div className="space-y-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-3.5 text-xs leading-relaxed text-zinc-300">
          <div>
            {t('adminAgents.test.previewModel')}
            <strong className="text-zinc-100">{preview.model}</strong> · {t('adminAgents.test.previewMaxTurns')}
            {preview.maxTurns}
          </div>
          <div>
            {t('adminAgents.test.previewCapabilities')}
            {(preview.capabilities || []).map(capabilityDisplayName).join('、') || t('adminAgents.test.none')}
          </div>
          <div className="truncate font-mono text-[11px] text-zinc-500">
            {t('adminAgents.test.previewFingerprint')} {preview.fingerprint}
          </div>
        </div>
      )}

      {testRun && (
        <div className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-3.5">
          <div className="flex items-center justify-between gap-2">
            <span className="font-mono text-xs text-zinc-300">Run：{testRun.runId}</span>
            {testActive && (
              <Button
                variant="destructive"
                size="sm"
                disabled={busy}
                onClick={onStopTest}
              >
                <Square className="h-3 w-3" />
                <span>{t('adminAgents.test.stopBtn')}</span>
              </Button>
            )}
          </div>
          {testMessages.filter((m) => m.role === 'ASSISTANT').map((m) => (
            <article key={m.projectionKey} className="rounded-lg border border-white/[0.06] bg-black/30 p-3 text-xs text-zinc-200">
              <p className="whitespace-pre-wrap">{m.content || t('adminAgents.test.runningPlaceholder')}</p>
              <small className="mt-1 block text-[11px] text-zinc-500">{m.status}</small>
            </article>
          ))}
        </div>
      )}
    </section>
  )
}
