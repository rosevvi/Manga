export interface CreativeRunSnapshot {
  runId: string
  projectId?: number | null
  conversationId?: string | null
  operationType: string
  triggerSource?: string
  targetId?: string | number | null
  status: string
  startedAt?: string | null
  finishedAt?: string | null
}

export interface CreativeTimelineEvent {
  id: string
  runId?: string
  sequence: number
  type: string
  stepId?: string | null
  parentStepId?: string | null
  planId?: string | null
  ownerEpoch?: number | null
  round?: number | null
  agentName?: string | null
  agentVersion?: number | null
  actionId?: string | null
  actionName?: string | null
  actionLabel?: string | null
  status?: string | null
  resultSummary?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  occurredAt?: string | null
  resourceLinks?: Array<{ label?: string; url?: string; type?: string }>
}

export interface CreativeSseEnvelope {
  runId: string
  sequence: number
  eventType: string
  activity?: CreativeTimelineEvent | null
}

export interface CreativeRunGraph {
  runId: string
  status: string
  throughSequence: number
  plans?: Array<{
    planId: string
    title: string
    round?: number
    status: string
  }>
  nodes?: Array<{
    stepId: string
    parentStepId?: string | null
    planId?: string | null
    profile?: string
    profileId?: string
    profileVersion?: number
    displayName?: string
    status: string
    ownerEpoch?: number
    resultSummary?: string | null
    issues?: unknown[]
    dependsOn?: string[]
  }>
}
