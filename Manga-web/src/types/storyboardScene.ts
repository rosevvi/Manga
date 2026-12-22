/** Manga 2.0 导演场次、跨镜对白、关键帧多版本、候选视频及 P0 对照实验前端强类型契约。 */

export type NarrativeRealityMode =
  | 'PHYSICAL'
  | 'FLASHBACK'
  | 'INNER_SPACE'
  | 'HALLUCINATION'
  | 'VOICEOVER_MONTAGE'

export type ShotDriveMode = 'I2V' | 'FLF2V' | 'MOTION_REF' | 'MULTI_REF' | 'TEXT'

export type MotionDifficulty = 'L1' | 'L2' | 'L3' | 'L4' | 'L5'

export type ShotFrameRole = 'FIRST' | 'LAST'

export type ShotMediaReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface CharacterShotState {
  assetId?: number | null
  assetName?: string | null
  visualId?: number | null
  posture?: string | null
  facing?: string | null
  relativePosition?: string | null
  relativeHeight?: string | null
  holdingHand?: string | null
  propAssetId?: number | null
  propName?: string | null
  propState?: string | null
  expression?: string | null
}

export interface SceneDirectingNotes {
  allowedAdaptation?: string | null
  audienceFocusPoints?: string[]
  explicitExclusions?: string[]
  characterInitialStates?: CharacterShotState[]
}

export interface ShotTrigger {
  dialogueId?: number | null
  speakerAssetId?: number | null
  speakerName?: string | null
  cueText?: string | null
  cueOffsetMs?: number | null
  speakerVisible?: boolean | null
}

export interface ShotRequiredEvent {
  event: string
  startMs?: number | null
  endMs?: number | null
  hardGate?: boolean | null
}

export interface ShotContinuityState {
  characterStates?: CharacterShotState[]
  trigger?: ShotTrigger | null
  mustShow?: string[]
  depthOfField?: string | null
  constraints?: string[]
  requiredEvents?: ShotRequiredEvent[]
  carryOverFromPrev?: string | null
}

export interface ShotDependencyRefs {
  sceneId?: number | null
  sceneContentVersion?: number | null
  shotContentVersion?: number | null
  firstFrameId?: number | null
  lastFrameId?: number | null
  assetVisualArtifacts?: Record<string, number> | null
  assetIds?: number[] | null
  dialogueVersions?: Record<string, number> | null
  configId?: number | null
  modelName?: string | null
}

export interface ShotTakeEvaluation {
  silentReadable?: boolean | null
  silentSummary?: string | null
  audioEvaluation?: string | null
  actionCompletedCount?: number | null
  actionRequiredCount?: number | null
  firstFailureMs?: number | null
  rollbackStage?: string | null
  costCents?: number | null
  machineDurationMs?: number | null
  manualDurationMs?: number | null
  note?: string | null
}

export interface ShotValidationIssue {
  shotId?: number | null
  code: string
  severity: 'ERROR' | 'WARN' | string
  message: string
}

export interface DialogueView {
  id: number
  sceneId: number
  scriptDialogueId?: number | null
  speakerAssetId?: number | null
  speakerName?: string | null
  dialogueType: string
  spokenText: string
  deliveryTone?: string | null
  startOffsetMs?: number | null
  endOffsetMs?: number | null
  sortOrder: number
  contentVersion: number
}

export interface ShotFrameView {
  id: number
  shotId: number
  frameRole: ShotFrameRole
  versionNo: number
  generationJobId?: number | null
  generationJobKey?: string | null
  generationStatus?: string | null
  generationProgress?: number | null
  generationError?: string | null
  artifactId?: number | null
  mediaUrl?: string | null
  previewUrl?: string | null
  promptDraft?: string | null
  submittedPrompt?: string | null
  inputSnapshotJson?: string | null
  dependencyRefs?: ShotDependencyRefs | null
  reviewStatus: ShotMediaReviewStatus
  reviewNote?: string | null
  stale: boolean
  staleReason?: string | null
  adopted: boolean
  createdAt?: string
  updatedAt?: string
}

export interface ShotTakeView {
  id: number
  shotId: number
  takeNo: number
  experimentGroup?: string | null
  driveMode: ShotDriveMode
  generationJobId?: number | null
  generationJobKey?: string | null
  generationStatus?: string | null
  generationProgress?: number | null
  generationError?: string | null
  artifactId?: number | null
  mediaUrl?: string | null
  previewUrl?: string | null
  providerKey?: string | null
  modelName?: string | null
  generationSeconds?: number | null
  trimStartMs: number
  trimEndMs?: number | null
  promptDraft?: string | null
  submittedPrompt?: string | null
  inputSnapshotJson?: string | null
  dependencyRefs?: ShotDependencyRefs | null
  reviewStatus: ShotMediaReviewStatus
  evaluation?: ShotTakeEvaluation | null
  stale: boolean
  staleReason?: string | null
  adopted: boolean
  createdAt?: string
  updatedAt?: string
}

export interface ShotDirectingView {
  id: number
  projectId: number
  chapterId?: number | null
  sceneId?: number | null
  sortOrder: number
  shotNumber: string
  title: string
  purpose?: string | null
  realityMode?: NarrativeRealityMode | null
  sceneName?: string | null
  shotType?: string | null
  cameraMovement?: string | null
  driveMode: ShotDriveMode
  motionDifficulty: MotionDifficulty
  durationSeconds: number
  editDurationMs?: number | null
  generationDurationMs?: number | null
  content?: string | null
  startState?: string | null
  coreChange?: string | null
  endState?: string | null
  continuityState: ShotContinuityState
  dialogue?: string | null
  soundEffect?: string | null
  notes?: string | null
  videoPrompt?: string | null
  videoPromptZh?: string | null
  status: string
  contentVersion: number
  adoptedFirstFrameId?: number | null
  adoptedLastFrameId?: number | null
  adoptedTakeId?: number | null
  fallbackImagePreviewUrl?: string | null
  frames: ShotFrameView[]
  takes: ShotTakeView[]
  validationIssues: ShotValidationIssue[]
}

export interface SceneView {
  id: number
  projectId: number
  chapterId?: number | null
  scriptSceneId?: number | null
  sceneAssetId?: number | null
  sortOrder: number
  sceneCode: string
  title: string
  realityMode: NarrativeRealityMode
  coreConflict?: string | null
  perspective?: string | null
  emotionalArc?: string | null
  lightingDirection?: string | null
  spatialAxis?: string | null
  directingNotes: SceneDirectingNotes
  contentVersion: number
  dialogues: DialogueView[]
  shots: ShotDirectingView[]
  validationIssues: ShotValidationIssue[]
  createdAt?: string
  updatedAt?: string
}

export interface ShotPromptCompileRequest {
  target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO'
  driveMode?: ShotDriveMode
  seconds?: number
  configId?: number
  nativeAudio?: boolean
  chinese?: boolean
  extraInstruction?: string
}

export interface ShotPromptCompileResponse {
  target: string
  resolvedDriveMode: ShotDriveMode
  compiledDraft: string
  finalProviderPrompt: string
  styleInjectionApplied: boolean
  draftCharCount: number
  providerCharCount: number
  capabilityWarnings: string[]
  continuityIssues: ShotValidationIssue[]
}

export interface ExperimentGroupSummary {
  experimentGroup: string
  totalTakes: number
  evaluatedTakes: number
  adoptedTakes: number
  failedGenerationTakes: number
  silentReadableRate?: number | null
  actionCompletionRate?: number | null
  adoptionRate?: number | null
  totalCostCents: number
  totalMachineDurationMs: number
  totalManualDurationMs: number
  costPerAdoptedSecondCents?: number | null
}

export interface SceneExperimentSummaryResponse {
  sceneId: number
  sceneTitle: string
  totalShots: number
  groups: ExperimentGroupSummary[]
}
