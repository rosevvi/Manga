import { useTranslation } from 'react-i18next'
import { Check, Code2, Copy, FileText, LoaderCircle, Pencil } from 'lucide-react'
import type { SchemaParameterRow } from '@/constants/agentProfile'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'

export type CapabilityDetailSubTab = 'params' | 'schema'

interface AdminCapabilitySchemaPanelProps {
  subTab: CapabilityDetailSubTab
  parameters: SchemaParameterRow[]
  hasSchemaData: boolean
  formattedSchema: string
  loadingSchema: boolean
  schemaError: string
  editingSchema: boolean
  schemaDraft: string
  publishing: boolean
  copiedSchema: boolean
  onSubTabChange: (tab: CapabilityDetailSubTab) => void
  onCopySchema: () => void
  onStartEditSchema: () => void
  onCancelEditSchema: () => void
  onSchemaDraftChange: (value: string) => void
  onPublishSchema: () => void
}

/** 能力入参说明表格与 JSON Schema 查看/热发布编辑面板。 */
export default function AdminCapabilitySchemaPanel({
  subTab,
  parameters,
  hasSchemaData,
  formattedSchema,
  loadingSchema,
  schemaError,
  editingSchema,
  schemaDraft,
  publishing,
  copiedSchema,
  onSubTabChange,
  onCopySchema,
  onStartEditSchema,
  onCancelEditSchema,
  onSchemaDraftChange,
  onPublishSchema,
}: AdminCapabilitySchemaPanelProps) {
  const { t } = useTranslation()

  return (
    <section className="overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113]">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.08] px-4 py-3">
        <div className="inline-flex items-center gap-1 rounded-lg bg-[#16161a] p-0.5">
          <button
            type="button"
            onClick={() => onSubTabChange('params')}
            className={cn(
              'inline-flex cursor-pointer items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              subTab === 'params'
                ? 'bg-white text-zinc-950'
                : 'text-zinc-400 hover:text-zinc-100',
            )}
          >
            <FileText size={12} />
            <span>{t('adminCapabilities.tab.params')}</span>
            <span className={cn('text-[10px] tabular-nums', subTab === 'params' ? 'text-zinc-600' : 'text-zinc-500')}>
              {parameters.length}
            </span>
          </button>
          <button
            type="button"
            onClick={() => onSubTabChange('schema')}
            className={cn(
              'inline-flex cursor-pointer items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              subTab === 'schema'
                ? 'bg-white text-zinc-950'
                : 'text-zinc-400 hover:text-zinc-100',
            )}
          >
            <Code2 size={12} />
            <span>{t('adminCapabilities.tab.schema')}</span>
          </button>
        </div>

        {subTab === 'schema' && hasSchemaData && (
          <div className="flex items-center gap-2">
            <Button
              variant="ghost"
              size="sm"
              onClick={onCopySchema}
              className="h-7 px-2.5 text-[11px]"
            >
              {copiedSchema ? <Check size={12} className="text-emerald-400" /> : <Copy size={12} />}
              <span>{copiedSchema ? t('adminCapabilities.copied') : t('adminCapabilities.copyJson')}</span>
            </Button>
            {!editingSchema ? (
              <Button
                variant="secondary"
                size="sm"
                onClick={onStartEditSchema}
                className="h-7 px-2.5 text-[11px]"
              >
                <Pencil size={11} />
                <span>{t('adminCapabilities.editSchema')}</span>
              </Button>
            ) : (
              <>
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={publishing}
                  onClick={onCancelEditSchema}
                  className="h-7 px-2.5 text-[11px]"
                >
                  {t('adminCapabilities.cancel')}
                </Button>
                <Button
                  size="sm"
                  disabled={publishing}
                  onClick={onPublishSchema}
                  className="h-7 px-2.5 text-[11px]"
                >
                  {publishing ? t('adminCapabilities.publishing') : t('adminCapabilities.publishSchema')}
                </Button>
              </>
            )}
          </div>
        )}
      </div>

      <div className="p-4">
        {schemaError && (
          <p role="alert" className="mb-3 rounded-xl border border-red-500/30 bg-red-500/10 px-3.5 py-2.5 text-xs text-red-300">
            {schemaError}
          </p>
        )}

        {loadingSchema ? (
          <div className="flex items-center justify-center gap-2 py-12 text-xs text-zinc-400">
            <LoaderCircle size={14} className="animate-spin" />
            <span>{t('adminCapabilities.loadingSchema')}</span>
          </div>
        ) : subTab === 'params' ? (
          parameters.length === 0 ? (
            <div className="rounded-xl border border-dashed border-white/[0.08] bg-[#141418] px-4 py-8 text-center text-xs text-zinc-500">
              {t('adminCapabilities.noParams')}
            </div>
          ) : (
            <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
              <table className="w-full border-collapse text-left text-xs">
                <thead className="bg-white/[0.03] text-zinc-400">
                  <tr>
                    <th className="px-3.5 py-2.5 font-medium">{t('adminCapabilities.table.name')}</th>
                    <th className="px-3.5 py-2.5 font-medium">{t('adminCapabilities.table.type')}</th>
                    <th className="px-3.5 py-2.5 font-medium">{t('adminCapabilities.table.required')}</th>
                    <th className="px-3.5 py-2.5 font-medium">{t('adminCapabilities.table.desc')}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.06]">
                  {parameters.map((param) => (
                    <tr key={param.name} className="hover:bg-white/[0.02]">
                      <td className="px-3.5 py-2.5 align-top font-mono text-zinc-100">
                        {param.name}
                      </td>
                      <td className="px-3.5 py-2.5 align-top font-mono text-[11px] text-zinc-400">
                        {param.type}
                      </td>
                      <td className="px-3.5 py-2.5 align-top">
                        {param.required ? (
                          <span className="inline-flex rounded border border-amber-400/30 bg-amber-500/10 px-1.5 py-0.5 text-[10px] font-medium text-amber-200">
                            {t('adminCapabilities.table.requiredYes')}
                          </span>
                        ) : (
                          <span className="text-[11px] text-zinc-500">
                            {t('adminCapabilities.table.requiredNo')}
                          </span>
                        )}
                      </td>
                      <td className="space-y-1 px-3.5 py-2.5 align-top text-zinc-300">
                        {param.description ? (
                          <p className="leading-relaxed">{param.description}</p>
                        ) : (
                          <span className="text-zinc-500">—</span>
                        )}
                        {param.constraints.length > 0 && (
                          <div className="flex flex-wrap gap-1.5 pt-0.5">
                            {param.constraints.map((constraint) => (
                              <span
                                key={constraint}
                                className="rounded border border-white/[0.08] bg-white/[0.03] px-1.5 py-0.5 text-[10px] text-zinc-400"
                              >
                                {constraint}
                              </span>
                            ))}
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )
        ) : editingSchema ? (
          <div className="space-y-2">
            <Textarea
              aria-label={t('adminCapabilities.editorAria')}
              value={schemaDraft}
              disabled={publishing}
              onChange={(event) => onSchemaDraftChange(event.target.value)}
              rows={16}
              className="font-mono text-xs leading-relaxed"
            />
            <p className="text-[11px] text-zinc-500">{t('adminCapabilities.editorHint')}</p>
          </div>
        ) : (
          <pre className="max-h-[460px] overflow-auto rounded-xl border border-white/[0.07] bg-[#0b0b0d] p-4 font-mono text-[11px] leading-relaxed text-zinc-200">
            {formattedSchema || '{}'}
          </pre>
        )}
      </div>
    </section>
  )
}
