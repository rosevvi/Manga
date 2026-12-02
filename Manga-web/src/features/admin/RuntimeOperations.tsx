import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Activity, LoaderCircle, RefreshCw, Search, ShieldAlert } from 'lucide-react'
import { getRunModelUsage, getRuntimeOperations } from '@/api/runtimeOperationsApi'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'

interface RuntimeOperationsProps {
  accessToken?: string | null
}

interface ProviderGate {
  configId: number | string
  windowRequests: number
  consecutiveFailures: number
  openUntil?: string | null
}

interface RuntimeSnapshot {
  openCircuits: number
  usage: Record<string, unknown>[]
  backlog: Record<string, unknown>[]
  providerGates: ProviderGate[]
}

interface ModelUsageCall {
  id: number | string
  callId: string
  stepId: string
  ownerEpoch: number
  modelName: string
  status: string
  inputTokens?: number | null
  outputTokens?: number | null
  failureType?: string | null
}

/** JDBC Map 列名在不同数据库驱动中大小写可能不同，统一为小写键。 */
const normalize = (row: Record<string, unknown>) =>
  Object.fromEntries(Object.entries(row).map(([key, value]) => [key.toLowerCase(), value]))

/** 管理员运行监测面板（TS + Tailwind + TanStack Query + Obsidian 纯黑风格）。 */
export default function RuntimeOperations({ accessToken }: RuntimeOperationsProps) {
  const token = accessToken ?? ''
  const [runId, setRunId] = useState('')
  const [loadedRun, setLoadedRun] = useState('')
  const [calls, setCalls] = useState<ModelUsageCall[]>([])
  const [usageError, setUsageError] = useState('')
  const [loadingUsage, setLoadingUsage] = useState(false)

  const snapshotQuery = useQuery<RuntimeSnapshot>({
    queryKey: ['runtime-operations', token],
    queryFn: () => getRuntimeOperations(token),
    enabled: Boolean(token),
  })

  async function loadUsage(append = false) {
    const target = append ? loadedRun : runId.trim()
    if (!target || !token) return
    setLoadingUsage(true)
    setUsageError('')
    try {
      const page: ModelUsageCall[] = await getRunModelUsage(
        token,
        target,
        append ? calls.at(-1)?.id : undefined,
      )
      setCalls((previous) => (append ? [...previous, ...page] : page))
      setLoadedRun(target)
    } catch (failure) {
      setUsageError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setLoadingUsage(false)
    }
  }

  const handleSearch = (event: FormEvent) => {
    event.preventDefault()
    void loadUsage(false)
  }

  const snapshot = snapshotQuery.data
  const error = usageError || snapshotQuery.error?.message || ''
  const busy = snapshotQuery.isFetching || loadingUsage

  return (
    <section
      aria-label="创作运行监测"
      className="mx-auto w-full max-w-[1260px] space-y-6 px-1 pb-10 text-[13px] animate-studio-fade"
    >
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1">
          <span className="inline-flex items-center gap-1.5 text-[11px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
            <Activity className="h-3.5 w-3.5" />
            RUNTIME TELEMETRY
          </span>
          <h1 className="text-[19px] font-semibold text-zinc-50">创作运行监测</h1>
          <p className="text-xs text-zinc-400">
            失败、取消或状态未知的调用可能只报告部分 token 用量。
          </p>
        </div>
        <Button
          variant="secondary"
          disabled={busy}
          onClick={() => { void snapshotQuery.refetch() }}
        >
          <RefreshCw className={busy ? 'h-3.5 w-3.5 animate-spin' : 'h-3.5 w-3.5'} />
          <span>刷新监测</span>
        </Button>
      </header>

      {error && (
        <p
          role="alert"
          className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-xs text-red-300"
        >
          {error}
        </p>
      )}

      {snapshot && (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          <div className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 lg:col-span-2">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-zinc-100">近 24 小时模型调用</h2>
              <Badge variant={snapshot.openCircuits > 0 ? 'warning' : 'secondary'}>
                熔断冷却：{snapshot.openCircuits}
              </Badge>
            </div>
            <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
              <table className="w-full border-collapse text-left text-xs">
                <thead className="bg-white/[0.03] text-zinc-400">
                  <tr>
                    <th className="px-3.5 py-2.5 font-medium">状态</th>
                    <th className="px-3.5 py-2.5 font-medium">调用数</th>
                    <th className="px-3.5 py-2.5 font-medium">已报告输入 / 输出</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.06] text-zinc-200">
                  {snapshot.usage.map(normalize).map((row) => (
                    <tr key={String(row.status)} className="hover:bg-white/[0.02]">
                      <td className="px-3.5 py-2.5 font-medium">{String(row.status)}</td>
                      <td className="px-3.5 py-2.5 tabular-nums">{String(row.calls)}</td>
                      <td className="px-3.5 py-2.5 tabular-nums text-zinc-400">
                        {String(row.input_tokens ?? '—')} / {String(row.output_tokens ?? '—')}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>

          <div className="space-y-4">
            <div className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
              <h2 className="text-sm font-semibold text-zinc-100">运行状态分布</h2>
              <ul className="space-y-2 text-xs">
                {snapshot.backlog.map(normalize).map((row) => (
                  <li
                    key={String(row.status)}
                    className="flex items-center justify-between rounded-lg border border-white/[0.06] bg-[#16161a] px-3 py-2"
                  >
                    <span className="text-zinc-300">{String(row.status)}</span>
                    <strong className="tabular-nums text-zinc-100">{String(row.runs)}</strong>
                  </li>
                ))}
              </ul>
            </div>

            <div className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
              <h2 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                <ShieldAlert className="h-4 w-4 text-zinc-400" />
                供应商保护
              </h2>
              {snapshot.providerGates.length === 0 ? (
                <p className="text-xs text-zinc-500">当前无异常熔断记录</p>
              ) : (
                <ul className="space-y-2 text-xs text-zinc-300">
                  {snapshot.providerGates.map((gate) => (
                    <li
                      key={gate.configId}
                      className="rounded-lg border border-white/[0.06] bg-[#16161a] px-3 py-2 leading-relaxed"
                    >
                      配置 <strong className="text-zinc-100">{gate.configId}</strong> · 分钟窗已受理{' '}
                      {gate.windowRequests} · 连续故障 {gate.consecutiveFailures} · 冷却至{' '}
                      {gate.openUntil || '—'}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </div>
      )}

      <div className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-sm font-semibold text-zinc-100">按 Run 追踪调用</h2>
          <form className="flex w-full max-w-md items-center gap-2" onSubmit={handleSearch}>
            <Input
              aria-label="Run ID"
              value={runId}
              onChange={(event) => setRunId(event.target.value)}
              placeholder="输入 runId"
            />
            <Button type="submit" disabled={busy || !runId.trim()}>
              {loadingUsage ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" /> : <Search className="h-3.5 w-3.5" />}
              <span>查询用量</span>
            </Button>
          </form>
        </div>

        {loadedRun && (
          <div className="space-y-3">
            <p className="font-mono text-xs text-zinc-400">{loadedRun}</p>
            <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
              <table className="w-full border-collapse text-left text-xs">
                <thead className="bg-white/[0.03] text-zinc-400">
                  <tr>
                    <th className="px-3.5 py-2.5 font-medium">调用 / 步骤</th>
                    <th className="px-3.5 py-2.5 font-medium">模型</th>
                    <th className="px-3.5 py-2.5 font-medium">状态</th>
                    <th className="px-3.5 py-2.5 font-medium">输入 / 输出</th>
                    <th className="px-3.5 py-2.5 font-medium">失败类型</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.06] text-zinc-200">
                  {calls.map((call) => (
                    <tr key={call.callId} className="hover:bg-white/[0.02]">
                      <td className="px-3.5 py-2.5">
                        <div className="font-mono text-zinc-100">{call.callId}</div>
                        <div className="text-[11px] text-zinc-500">
                          {call.stepId} · epoch {call.ownerEpoch}
                        </div>
                      </td>
                      <td className="px-3.5 py-2.5 text-zinc-300">{call.modelName}</td>
                      <td className="px-3.5 py-2.5">
                        <Badge variant="secondary">{call.status}</Badge>
                      </td>
                      <td className="px-3.5 py-2.5 tabular-nums text-zinc-400">
                        {call.inputTokens ?? '—'} / {call.outputTokens ?? '—'}
                      </td>
                      <td className="px-3.5 py-2.5 text-zinc-400">{call.failureType || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {calls.length > 0 && calls.length % 100 === 0 && (
              <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void loadUsage(true) }}>
                加载更早调用
              </Button>
            )}
          </div>
        )}
      </div>
    </section>
  )
}
