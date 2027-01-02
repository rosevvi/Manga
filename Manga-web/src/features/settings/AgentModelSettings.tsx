import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bot, LoaderCircle, RotateCcw, Star } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import { listAgentModelSettings, saveAgentModel } from '@/api/agentProfileApi'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Button } from '@/components/ui/button'
import { queryKeys } from '@/lib/queryClient'
import { toast } from '@/stores/toastStore'
import type { AgentModelSetting } from '@/types/agentProfile'
import type { AiProviderConfig } from '@/types/aiProvider'

interface AgentModelSettingsProps {
  token: string
  configs: AiProviderConfig[]
}

export default function AgentModelSettings({ token, configs, onEdit }: AgentModelSettingsProps & {
  onEdit: (config: AiProviderConfig) => void
}) {
  const { t } = useTranslation()
  const settings = useQuery({
    queryKey: queryKeys.aiProviders.agentModels(token),
    queryFn: () => listAgentModelSettings(token),
    staleTime: 0,
  })
  const textConfigs = configs.filter(config => config.enabled && config.modelType === 'TEXT')
  const incomplete = textConfigs.filter(config => !config.defaultModel?.trim() || (config.apiKeyRequired && !config.hasApiKey))
  const defaultText = textConfigs.find(config => config.defaultConfig)
  const defaultLabel = defaultText?.defaultModel || t('aiConfig.noDefault')

  return (
    <section aria-label={t('aiConfig.agentModels')} className="overflow-hidden rounded-2xl border border-white/[0.09] bg-[#111113]">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-white/10 bg-white/[0.02] px-4 py-4 sm:px-5">
        <div className="min-w-0 space-y-1.5">
          <h2 className="flex items-center gap-2 text-sm font-semibold text-zinc-100">
            <Star size={14} className="shrink-0 text-zinc-400" />
            {t('aiConfig.defaultText')}
            <span className="truncate font-normal text-zinc-300">{defaultLabel}</span>
          </h2>
          <p className="text-xs leading-relaxed text-zinc-400">{t('aiConfig.agentHint')}</p>
          {incomplete.map(config => (
            <div key={config.id} className="flex flex-wrap items-center gap-x-2 text-xs">
              <span className="break-all text-amber-300">
                {config.name} · {t(config.defaultModel?.trim() ? 'aiConfig.keyRequired' : 'aiConfig.modelUnset')}
              </span>
              <Button size="sm" variant="ghost" className="h-6 px-1.5 underline underline-offset-2" onClick={() => onEdit(config)}>
                {t('common.edit')}
              </Button>
            </div>
          ))}
        </div>
      </header>
      {settings.isPending ? (
        <LoaderCircle className="mx-auto my-10 size-5 animate-spin text-zinc-400" aria-label={t('common.loading')} />
      ) : settings.isError ? (
        <p role="alert" className="p-5 text-xs text-red-300">{settings.error.message}</p>
      ) : !settings.data.length ? (
        <p className="p-5 text-xs text-zinc-400">{t('aiConfig.noAgents')}</p>
      ) : (
        <div className="divide-y divide-white/[0.07]">
          {settings.data.map(setting => (
            <AgentModelRow key={setting.profileKey} setting={setting} token={token} configs={configs} defaultText={defaultText} />
          ))}
        </div>
      )}
    </section>
  )
}

function AgentModelRow({ token, configs, setting, defaultText }: AgentModelSettingsProps & {
  setting: AgentModelSetting
  defaultText?: AiProviderConfig
}) {
  const { t } = useTranslation()
  const client = useQueryClient()
  const { profileKey, displayName, configId, availableConfigIds } = setting
  const options = configs.filter(config => availableConfigIds.includes(config.id))
  const followsDefault = configId == null
  const defaultAllowed = defaultText && availableConfigIds.includes(defaultText.id)
  const unavailable = !followsDefault && !options.some(config => config.id === configId)
  const save = useMutation({
    mutationFn: (id: number | null) => saveAgentModel(token, { profileKey, configId: id }),
    onSuccess: preference => {
      client.setQueryData<AgentModelSetting[]>(queryKeys.aiProviders.agentModels(token),
        rows => rows?.map(row => row.profileKey === profileKey ? { ...row, configId: preference.configId } : row))
      void client.invalidateQueries({ queryKey: queryKeys.aiProviders.assistantModels(token) })
      toast.success(t('aiConfig.modelSaved', { name: displayName }))
    },
    onError: (error: Error) => toast.error(error.message),
  })

  return (
    <div className="grid min-w-0 items-center gap-3 px-4 py-4 sm:px-5 md:grid-cols-[minmax(0,1fr)_minmax(280px,40%)] md:gap-6">
      <div className="flex min-w-0 items-start gap-3">
        <span className="grid size-9 shrink-0 place-items-center rounded-xl border border-white/10 bg-white/[0.04] text-zinc-300">
          <Bot size={17} />
        </span>
        <div className="min-w-0 space-y-1">
          <h3 className="break-words text-[13px] font-semibold text-zinc-100">{displayName}</h3>
          <p className="break-words text-xs leading-relaxed text-zinc-400">{setting.description}</p>
        </div>
      </div>
      <div className="min-w-0 space-y-1.5">
        <div className="flex items-center gap-2">
          <WorkspaceSelect<string>
            label={displayName}
            className="min-w-0 flex-1"
            value={configId == null ? '' : String(configId)}
            disabled={save.isPending || (!options.length && followsDefault)}
            placeholder={t('aiConfig.modelUnavailable')}
            options={[
              { value: '', label: t('aiConfig.followDefault'), description: defaultText?.defaultModel || t('aiConfig.noDefault') },
              ...options.map(config => ({
                value: String(config.id),
                label: config.name === config.defaultModel ? config.name : config.name + ' · ' + config.defaultModel,
              })),
            ]}
            onChange={value => save.mutate(value ? Number(value) : null)}
          />
          <div className="grid size-8 shrink-0 place-items-center">
            {save.isPending ? <LoaderCircle size={14} className="animate-spin text-zinc-400" /> : !followsDefault && (
              <Button size="icon" variant="ghost" aria-label={t('aiConfig.resetAgent', { name: displayName })}
                title={t('aiConfig.followDefault')} onClick={() => save.mutate(null)}>
                <RotateCcw size={14} />
              </Button>
            )}
          </div>
        </div>
        {(unavailable || (followsDefault && !defaultAllowed)) && (
          <p className="text-[11px] text-amber-300">{t('aiConfig.noSuitableModel')}</p>
        )}
      </div>
    </div>
  )
}
