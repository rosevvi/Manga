/** Manga 2.0（P0–P3）导演场次、跨镜对白、关键帧多版本、版本血缘、动态预演与质量校准前端强类型契约。 */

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

export type QcTargetType = 'FRAME' | 'TAKE'

export type QcReviewerType = 'HUMAN' | 'VLM'

export type QcVerdict = 'PASS' | 'REJECT' | 'NEEDS_HUMAN_REVIEW'

export type QcDimension =
  | 'NARRATIVE_INTENT'
  | 'KEYFRAME_COMPOSITION'
  | 'MOTION_PROCESS'
  | 'IDENTITY_CONTINUITY'
  | 'AUDIO_VISUAL'

export type QcRollbackStage =
  | 'S0_ASSET'
  | 'S1_SCENE_DIRECTING'
  | 'S2_SHOT_SPEC'
  | 'S3_KEYFRAME'
  | 'S4_ACTION_OR_MODEL'
  | 'S5_AUDIO_TIMING'

export interface AnimaticReviewRecord {
  silentPass?: boolean | null
  audioSyncPass?: boolean | null
  cutPointPass?: boolean | null
  silentRetellNote?: string | null
  audioTimingNote?: string | null
  cutPointNote?: string | null
  reviewedAt?: string | null
  reviewedBy?: string | null
}

export interface QcBudgetPolicy {
  maxTakesPerShot?: number | null
  maxSceneCostCents?: number | null
  maxConsecutiveSameDefect?: number | null
  vlmMinSamplesPerDimension?: number | null
  vlmMinAccuracy?: number | null
  vlmMaxFalseNegativeRate?: number | null
}

export interface SpatialSlot {
  slotName: string
  relativePosition?: string | null
  relativeHeight?: string | null
  defaultFacing?: string | null
  note?: string | null
}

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
  animaticReview?: AnimaticReviewRecord | null
  qcBudgetPolicy?: QcBudgetPolicy | null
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
  inheritedFromShotId?: number | null
  inheritedFromFrameId?: number | null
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

export interface FrameCarryOverResponse {
  frame: ShotFrameView
  sourceShotId: number
  sourceShotNumber: string
  sourceFrameId: number
  sourceFrameRole: string
  continuityWarnings: string[]
}

export interface StaleItemSummary {
  targetType: 'FRAME' | 'TAKE'
  targetId: number
  shotId: number
  shotNumber?: string | null
  label: string
  adopted: boolean
  staleReason?: string | null
  dependencyRefs?: ShotDependencyRefs | null
}

export interface SceneLineageReportResponse {
  sceneId: number
  sceneTitle: string
  sceneContentVersion: number
  staleFrameCount: number
  staleTakeCount: number
  staleAdoptedCount: number
  staleItems: StaleItemSummary[]
}

export interface DirectingVisualOption {
  visualId: number
  visualKind?: string | null
  displayName: string
  variantTag?: string | null
  currentArtifactId?: number | null
  previewUrl?: string | null
  primary: boolean
}

export interface DirectingAssetOption {
  assetId: number
  assetKind: 'CHARACTER' | 'SCENE' | 'PROP' | string
  displayName: string
  overview?: string | null
  primaryVisualId?: number | null
  spatialSlots: SpatialSlot[]
  visuals: DirectingVisualOption[]
}

export interface ReferenceAnchorItem {
  priority: number
  role: string
  assetId?: number | null
  visualId?: number | null
  artifactId?: number | null
  label: string
  variantTag?: string | null
  previewUrl?: string | null
  required: boolean
}

export interface ShotReferencePlanResponse {
  shotId: number
  target: string
  references: ReferenceAnchorItem[]
  blockingErrors: string[]
  warnings: string[]
}

export interface SampledFramePoint {
  timestampMs: number
  reason: string
  relatedEvent?: string | null
  hardGate: boolean
  imageUrl?: string | null
}

export interface FrameSamplingPlanResponse {
  shotId: number
  takeId?: number | null
  durationMs: number
  trimStartMs: number
  trimEndMs?: number | null
  frames: SampledFramePoint[]
  serverFfmpegAvailable: boolean
}

export interface ShotBudgetGuardResponse {
  shotId: number
  sceneId?: number | null
  allowed: boolean
  circuitTripped: boolean
  currentShotTakes: number
  maxShotTakes: number
  currentSceneCostCents: number
  maxSceneCostCents: number
  consecutiveSameDefectCount: number
  maxConsecutiveSameDefect: number
  repeatedDefectDimension?: QcDimension | null
  recommendedRollbackStage?: QcRollbackStage | null
  reasons: string[]
}

export interface QcEventCheckItem {
  event: string
  windowStartMs?: number | null
  windowEndMs?: number | null
  hardGate?: boolean | null
  passed?: boolean | null
  observedAtMs?: number | null
  evidence?: string | null
  frameUrl?: string | null
}

export interface QcIssueItem {
  dimension: QcDimension
  timestampMs?: number | null
  severity?: string | null
  evidence?: string | null
  impact?: string | null
  recommendedRollbackStage?: QcRollbackStage | null
}

export interface QcReviewView {
  id: number
  projectId: number
  sceneId?: number | null
  shotId: number
  targetType: QcTargetType
  targetId: number
  reviewerType: QcReviewerType
  verdict: QcVerdict
  hardGateFailed: boolean
  firstFailureMs?: number | null
  recommendedRollbackStage?: QcRollbackStage | null
  vlmModelName?: string | null
  confidence?: number | null
  eventChecks: QcEventCheckItem[]
  issues: QcIssueItem[]
  sampledFrames: SampledFramePoint[]
  summary?: string | null
  createdAt?: string
  createdBy?: string
}

export interface VlmDimensionCalibration {
  dimension: QcDimension
  label: string
  pairedSamples: number
  truePositive: number
  trueNegative: number
  falsePositive: number
  falseNegative: number
  humanEscalatedCount: number
  accuracy?: number | null
  falsePositiveRate?: number | null
  falseNegativeRate?: number | null
  autoWarnEligible: boolean
  gateReason: string
}

export interface VlmCalibrationReportResponse {
  projectId: number
  sceneId?: number | null
  totalHumanReviews: number
  totalVlmReviews: number
  pairedSamples: number
  truePositive: number
  trueNegative: number
  falsePositive: number
  falseNegative: number
  humanEscalatedCount: number
  overallAccuracy?: number | null
  overallFalsePositiveRate?: number | null
  overallFalseNegativeRate?: number | null
  policy: QcBudgetPolicy
  dimensions: VlmDimensionCalibration[]
}
