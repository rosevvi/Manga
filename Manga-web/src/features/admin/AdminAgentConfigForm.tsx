import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowRight, Check, Copy, FileCode2, Save, ShieldCheck } from 'lucide-react'
import {
  AGENT_BUDGET_LABEL,
  AGENT_MODEL_SELECTION_LABEL,
  AGENT_PERMISSION_LABEL,
  AGENT_ROLE_LABEL,
  capabilityDisplayName,
  isSingleTurnDraftRole,
  newAgentDefinition,
} from '@/constants/agentProfile'
import type { AgentCapabilityOption, AgentDefinitionDraft } from '@/types/agentProfile'
import { toast } from '@/stores/toastStore'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'

const COPY_FEEDBACK_MS = 1600
const BUDGET_FIELDS = Object.keys(AGENT_BUDGET_LABEL) as Array<keyof AgentDefinitionDraft['budget']>

interface AdminAgentConfigFormProps {
  creating: boolean
  builtIn: boolean
  canEdit: boolean
  busy: boolean
  versionNumber: number | null
  hasUnsavedDraftChanges: boolean
  newProfileId: string
  definition: AgentDefinitionDraft
  modelNamesText: string
  providers: string[]
  allCapabilities: AgentCapabilityOption[]
  eligibleCapabilities: AgentCapabilityOption[]
  enabledCapabilities: AgentCapabilityOption[]
  onNewProfileIdChange: (value: string) => void
  onUpdateField: <K extends keyof AgentDefinitionDraft>(field: K, value: AgentDefinitionDraft[K]) => void
  onModelNamesTextChange: (value: string) => void
  onOpenCapabilityDetail: (capabilityName: string) => void
  onGoToReleases: () => void
  onSubmit: (event: FormEvent) => void
}

/** Agent 基础信息、能力白名单、系统提示词、模型策略与预算配置表单。 */
export default function AdminAgentConfigForm({
  creating,
  builtIn,
  canEdit,
  busy,
  versionNumber,
  hasUnsavedDraftChanges,
  newProfileId,
  definition,
  modelNamesText,
  providers,
  allCapabilities,
  eligibleCapabilities,
  enabledCapabilities,
  onNewProfileIdChange,
  onUpdateField,
  onModelNamesTextChange,
  onOpenCapabilityDetail,
  onGoToReleases,
  onSubmit,
}: AdminAgentConfigFormProps) {
  const { t } = useTranslation()
  const [copiedPrompt, setCopiedPrompt] = useState(false)
  const copyTimerRef = useRef<number | null>(null)

  const isPromptDesigner = isSingleTurnDraftRole(definition.role)
  const isAssetExtractor = definition.role === 'chapter_asset_extractor'

  useEffect(() => () => {
    if (copyTimerRef.current !== null) {
      window.clearTimeout(copyTimerRef.current)
    }
  }, [])

  const roleOptions = useMemo(
    () => Object.entries(AGENT_ROLE_LABEL)
      .filter(([value]) => (value !== 'chapter_asset_extractor' && !isSingleTurnDraftRole(value)) || definition.role === value)
      .map(([value, label]) => ({ value, label })),
    [definition.role],
  )

  const permissionOptions = useMemo(() => {
    const list = [{ value: 'READ_ONLY', label: AGENT_PERMISSION_LABEL.READ_ONLY }]
    if (isAssetExtractor) {
      list.push({ value: 'AUTOMATION', label: t('adminAgents.config.automationPermission') })
    }
    if (definition.role === 'manga_director') {
      list.push({ value: 'PROPOSE_CHANGES', label: AGENT_PERMISSION_LABEL.PROPOSE_CHANGES })
    }
    return list
  }, [isAssetExtractor, definition.role, t])

  const modelSelectionOptions = useMemo(
    () => Object.entries(AGENT_MODEL_SELECTION_LABEL)
      .filter(([value]) => definition.role !== 'manga_director' || value !== 'INHERIT_PARENT')
      .map(([value, label]) => ({ value, label })),
    [definition.role],
  )

  const copyPrompt = async () => {
    if (!definition.systemPrompt) return
    try {
      await navigator.clipboard.writeText(definition.systemPrompt)
      setCopiedPrompt(true)
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current)
      }
      copyTimerRef.current = window.setTimeout(() => {
        setCopiedPrompt(false)
        copyTimerRef.current = null
      }, COPY_FEEDBACK_MS)
    } catch {
      toast.error(t('adminAgents.config.copyFailed'))
    }
  }

  return (
    <form onSubmit={onSubmit} className="space-y-4">
      <div className="space-y-4">
        {/* 基础信息 */}
        <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-xs font-semibold text-zinc-200">{t('adminAgents.config.basicInfo')}</h3>
            <span className="text-[11px] text-zinc-500">
              {creating
                ? t('adminAgents.config.newDraftTag')
                : t('adminAgents.config.versionTag', {
                    version: versionNumber ?? 1,
                    state: canEdit
                      ? t('adminAgents.config.draftEditable')
                      : t('adminAgents.config.publishedReadonly'),
                  })}
            </span>
          </div>

          {creating && (
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.profileId')}</Label>
              <Input
                required
                disabled={busy}
                value={newProfileId}
                pattern="[a-z][a-z0-9_]{2,63}"
                placeholder={t('adminAgents.config.profileIdPlaceholder')}
                onChange={(event) => onNewProfileIdChange(event.target.value)}
                className="font-mono text-xs"
              />
            </div>
          )}

          <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-4">
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.displayName')}</Label>
              <Input
                required
                disabled={busy || !canEdit}
                maxLength={120}
                placeholder={t('adminAgents.config.displayNamePlaceholder')}
                value={definition.displayName}
                onChange={(event) => onUpdateField('displayName', event.target.value)}
              />
            </div>
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.roleFamily')}</Label>
              <WorkspaceSelect
                label={t('adminAgents.config.roleFamily')}
                disabled={busy || !canEdit || (builtIn && !creating)}
                value={definition.role}
                options={roleOptions}
                onChange={(val) => {
                  const role = String(val)
                  onUpdateField('role', role)
                  onUpdateField('permissionPolicy', 'READ_ONLY')
                  onUpdateField('capabilities', newAgentDefinition().capabilities)
                  if (role === 'manga_director' && definition.model.selection === 'INHERIT_PARENT') {
                    onUpdateField('model', { ...definition.model, selection: 'USER_SELECTABLE' })
                  }
                }}
              />
            </div>
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.permissionPolicy')}</Label>
              <WorkspaceSelect
                label={t('adminAgents.config.permissionPolicy')}
                disabled={busy || !canEdit || isAssetExtractor || isPromptDesigner}
                value={definition.permissionPolicy}
                options={permissionOptions}
                onChange={(val) => {
                  const policy = String(val)
                  onUpdateField('permissionPolicy', policy)
                  if (policy === 'READ_ONLY') {
                    onUpdateField(
                      'capabilities',
                      definition.capabilities.filter(
                        (name) => allCapabilities.find((item) => item.name === name)?.requiredPermission === 'READ_ONLY',
                      ),
                    )
                  }
                }}
              />
            </div>
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.maxTurns')}</Label>
              <Input
                required
                disabled={busy || !canEdit || isPromptDesigner}
                type="number"
                min={1}
                max={32}
                value={definition.maxTurns}
                onChange={(event) => onUpdateField('maxTurns', Number(event.target.value))}
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <Label>{t('adminAgents.config.description')}</Label>
            <Textarea
              required
              readOnly={!canEdit}
              disabled={busy}
              rows={2}
              maxLength={2000}
              placeholder={t('adminAgents.config.descriptionPlaceholder')}
              value={definition.description}
              onChange={(event) => { if (canEdit) onUpdateField('description', event.target.value) }}
              className={!canEdit ? 'text-zinc-300' : undefined}
            />
          </div>
        </section>

        {/* 能力白名单 */}
        {!isPromptDesigner && (
          <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h3 className="text-xs font-semibold text-zinc-200">{t('adminAgents.config.capabilitiesTitle')}</h3>
                <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
                  {t('adminAgents.config.capabilitiesCount', {
                    enabled: enabledCapabilities.length,
                    total: eligibleCapabilities.length,
                  })}
                </span>
              </div>
              <button
                type="button"
                onClick={() => onOpenCapabilityDetail(enabledCapabilities[0]?.name || eligibleCapabilities[0]?.name || '')}
                className="inline-flex cursor-pointer items-center gap-1 text-[11px] text-zinc-400 transition-colors hover:text-zinc-100"
              >
                <span>{t('adminAgents.config.viewInCapabilities')}</span>
                <ArrowRight size={12} />
              </button>
            </div>

            {!canEdit || isAssetExtractor ? (
              enabledCapabilities.length === 0 ? (
                <p className="text-xs text-zinc-500">{t('adminAgents.config.noCapabilities')}</p>
              ) : (
                <div className="flex flex-wrap gap-2">
                  {enabledCapabilities.map((item) => (
                    <button
                      key={item.name}
                      type="button"
                      title={item.description || item.name}
                      onClick={() => onOpenCapabilityDetail(item.name)}
                      className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-white/[0.1] bg-[#16161a] px-2.5 py-1.5 text-xs text-zinc-200 transition-colors hover:border-white/[0.24] hover:bg-white/[0.08] hover:text-white"
                    >
                      <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-emerald-400/80" />
                      <span>{capabilityDisplayName(item.name)}</span>
                    </button>
                  ))}
                </div>
              )
            ) : (
              <div className="flex flex-wrap gap-2">
                {eligibleCapabilities.map((item) => {
                  const checked = definition.capabilities.includes(item.name)
                  const blockedByReadOnly =
                    definition.permissionPolicy === 'READ_ONLY' && item.requiredPermission !== 'READ_ONLY'
                  return (
                    <button
                      key={item.name}
                      type="button"
                      disabled={busy || blockedByReadOnly}
                      title={blockedByReadOnly ? t('adminAgents.config.readOnlyBlocked') : (item.description || item.name)}
                      onClick={() => onUpdateField(
                        'capabilities',
                        checked
                          ? definition.capabilities.filter((name) => name !== item.name)
                          : [...definition.capabilities, item.name],
                      )}
                      className={cn(
                        'inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs transition-all duration-150 disabled:cursor-not-allowed disabled:opacity-40',
                        checked
                          ? 'border-white/[0.26] bg-white/[0.11] font-medium text-white'
                          : 'border-white/[0.08] bg-[#16161a] text-zinc-400 hover:border-white/[0.16] hover:text-zinc-200',
                      )}
                    >
                      <span
                        aria-hidden="true"
                        className={cn(
                          'inline-flex h-3.5 w-3.5 items-center justify-center rounded border text-[10px]',
                          checked
                            ? 'border-white bg-white text-zinc-950'
                            : 'border-white/[0.2] bg-transparent',
                        )}
                      >
                        {checked && <Check size={10} strokeWidth={3} />}
                      </span>
                      <span>{capabilityDisplayName(item.name)}</span>
                    </button>
                  )
                })}
              </div>
            )}
          </section>
        )}

        {/* 系统提示词 */}
        <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <FileCode2 size={14} className="text-zinc-400" />
              <h3 className="text-xs font-semibold text-zinc-200">{t('adminAgents.config.systemPrompt')}</h3>
              <span className="text-[11px] tabular-nums text-zinc-500">
                {(definition.systemPrompt || '').length} / 24000
              </span>
            </div>
            <button
              type="button"
              onClick={() => { void copyPrompt() }}
              className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] bg-white/[0.03] px-2 py-1 text-[11px] text-zinc-400 transition-colors hover:border-white/[0.16] hover:text-zinc-100"
            >
              {copiedPrompt ? <Check size={11} className="text-emerald-400" /> : <Copy size={11} />}
              <span>{copiedPrompt ? t('adminAgents.config.copied') : t('adminAgents.config.copy')}</span>
            </button>
          </div>
          <Textarea
            aria-label={t('adminAgents.config.systemPrompt')}
            required
            readOnly={!canEdit}
            disabled={busy}
            rows={11}
            maxLength={24000}
            value={definition.systemPrompt}
            onChange={(event) => { if (canEdit) onUpdateField('systemPrompt', event.target.value) }}
            className={cn('bg-[#0c0c0f] font-mono text-xs leading-relaxed', !canEdit && 'text-zinc-300')}
          />
        </section>

        {/* 模型策略与预算上限 */}
        <section className="grid grid-cols-1 gap-4 xl:grid-cols-2">
          <div className="space-y-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
            <h3 className="text-xs font-semibold text-zinc-200">{t('adminAgents.config.modelPolicy')}</h3>
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div className="space-y-1.5">
                <Label>{t('adminAgents.config.modelSelection')}</Label>
                <WorkspaceSelect
                  label={t('adminAgents.config.modelSelection')}
                  disabled={busy || !canEdit || isAssetExtractor || isPromptDesigner}
                  value={definition.model.selection}
                  options={modelSelectionOptions}
                  onChange={(val) => onUpdateField('model', { ...definition.model, selection: String(val) })}
                />
              </div>
              <div className="space-y-1.5">
                <Label>{t('adminAgents.config.allowedModels')}</Label>
                <Input
                  disabled={busy || !canEdit}
                  placeholder={t('adminAgents.config.allowedModelsPlaceholder')}
                  value={modelNamesText}
                  onChange={(event) => {
                    onModelNamesTextChange(event.target.value)
                    onUpdateField('model', {
                      ...definition.model,
                      models: event.target.value.split(',').map((v) => v.trim()).filter(Boolean),
                    })
                  }}
                />
              </div>
            </div>
            <div className="space-y-1.5">
              <Label>{t('adminAgents.config.allowedProviders')}</Label>
              <div className="flex flex-wrap gap-1.5">
                {providers.map((provider) => {
                  const checked = definition.model.providers.includes(provider)
                  return (
                    <button
                      key={provider}
                      type="button"
                      disabled={busy || !canEdit}
                      onClick={() => onUpdateField('model', {
                        ...definition.model,
                        providers: checked
                          ? definition.model.providers.filter((v) => v !== provider)
                          : [...definition.model.providers, provider],
                      })}
                      className={cn(
                        'inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1 text-[11px] font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60',
                        checked
                          ? 'border-white/[0.25] bg-white/[0.11] text-white'
                          : 'border-white/[0.08] bg-[#16161a] text-zinc-400 hover:text-zinc-200',
                      )}
                    >
                      {checked && <Check size={10} />}
                      <span>{provider}</span>
                    </button>
                  )
                })}
              </div>
            </div>
          </div>

          <div className="space-y-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
            <h3 className="text-xs font-semibold text-zinc-200">{t('adminAgents.config.budgetTitle')}</h3>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
              {BUDGET_FIELDS.map((field) => (
                <div key={field} className="space-y-1.5">
                  <Label className="truncate text-[11px]">{AGENT_BUDGET_LABEL[field]}</Label>
                  <Input
                    required
                    disabled={busy || !canEdit || isPromptDesigner}
                    type="number"
                    min={field === 'maxRepairRounds' ? 0 : 1}
                    value={definition.budget[field]}
                    onChange={(event) => onUpdateField('budget', {
                      ...definition.budget,
                      [field]: Number(event.target.value),
                    })}
                  />
                </div>
              ))}
            </div>
          </div>
        </section>
      </div>

      {canEdit && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/[0.1] bg-[#141418] px-4 py-3">
          <span className="text-xs text-zinc-400">
            {creating
              ? t('adminAgents.config.footerCreateHint')
              : hasUnsavedDraftChanges
                ? t('adminAgents.config.footerUnsavedHint')
                : t('adminAgents.config.footerSyncedHint')}
          </span>
          <div className="flex items-center gap-2">
            {!creating && !hasUnsavedDraftChanges && versionNumber != null && (
              <Button
                type="button"
                variant="secondary"
                size="sm"
                onClick={onGoToReleases}
              >
                <ShieldCheck size={13} />
                <span>{t('adminAgents.config.goPublish', { version: versionNumber })}</span>
              </Button>
            )}
            <Button type="submit" size="sm" disabled={busy}>
              <Save size={13} />
              <span>{creating ? t('adminAgents.config.createDraft') : t('adminAgents.header.saveDraft')}</span>
            </Button>
          </div>
        </div>
      )}
    </form>
  )
}
