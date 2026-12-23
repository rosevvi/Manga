/** Manga 2.0（P0–P5）导演场次、跨镜对白、关键帧多版本、版本血缘、动态预演、质量校准、音频时间线与动作控制前端强类型契约。 */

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

export type TtsSynthesisStatus = 'PENDING' | 'READY' | 'FAILED'

export type LipSyncStatus =
  | 'NOT_REQUIRED'
  | 'SKIPPED_MASKED'
  | 'SKIPPED_OFFSCREEN'
  | 'SKIPPED_WIDE_SHOT'
  | 'PENDING'
  | 'READY'
  | 'FAILED'

export type TimelineTrackType = 'VIDEO' | 'DIALOGUE' | 'SFX' | 'BGM' | 'SUBTITLE'

export type TimelineExportStatus = 'DRAFT' | 'EXPORTING' | 'READY' | 'SCRIPT_ONLY' | 'FAILED'

export interface VoiceProfile {
  provider?: string | null
  configId?: number | null
  voiceId?: string | null
  model?: string | null
  referenceAudioUrl?: string | null
  speed?: number | null
  pitch?: number | null
  defaultEmotionStrength?: number | null
  styleNote?: string | null
}

export interface TimelineMixConfig {
  targetLufs?: number | null
  truePeakDb?: number | null
  loudnessRange?: number | null
  bgmDuckingDb?: number | null
  burnSubtitles?: boolean | null
  videoCrf?: number | null
  audioBitrateKbps?: number | null
}

export interface MotionRefMeta {
  sourceType: 'REFERENCE_VIDEO' | 'POSE_SEQUENCE' | 'WHITEBOX_3D' | string
  controlWeight?: number | null
  cameraControlSource?: 'REFERENCE_MOTION' | 'TEXT_PROMPT' | string | null
  startPoseImageUrl?: string | null
  endPoseImageUrl?: string | null
  cameraRigJson?: string | null
  actorRigJson?: string | null
  note?: string | null
}

export interface DialogueView {
  id: number
  sceneId: number
  scriptDialogueId?: number | null
  speakerAssetId?: number | null
  speakerName?: string | null
  dialogueType: string
  spokenText: string
  pronunciationText?: string | null
  emotionStrength?: number | null
  deliveryTone?: string | null
  startOffsetMs?: number | null
  endOffsetMs?: number | null
  audioArtifactId?: number | null
  audioUrl?: string | null
  audioPreviewUrl?: string | null
  actualDurationMs?: number | null
  ttsStatus?: TtsSynthesisStatus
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
  lipsyncArtifactId?: number | null
  lipsyncMediaUrl?: string | null
  lipsyncPreviewUrl?: string | null
  lipsyncStatus?: LipSyncStatus
  motionRefUrl?: string | null
  motionRefPreviewUrl?: string | null
  motionRefMeta?: MotionRefMeta | null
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
  voiceProfile?: VoiceProfile | null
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

export interface VideoOutputOptionSpec {
  resolutions: string[]
  minSeconds: number
  maxSeconds: number
  maxReferenceImages: number
  supportsSeed: boolean
  supportsAudio: boolean
  promptExpansionModes?: string[]
}

export interface GenerationOptionItem {
  provider: string
  configId?: number | null
  name?: string | null
  label?: string | null
  model?: string | null
  sizes?: string[]
  supportsReferences?: boolean
  videoOutput?: VideoOutputOptionSpec | null
  defaultSelected?: boolean
  supportsFirstFrame?: boolean
  supportsLastFrame?: boolean
  supportsReferenceImages?: boolean
  supportsAudio?: boolean
  supportsNativeAudio?: boolean
  supportsMotionControl?: boolean
  durations?: number[]
  aspectRatios?: string[]
  resolutions?: string[]
}

export interface GenerationOptionsBundleResponse {
  imageOptions: GenerationOptionItem[]
  videoOptions: GenerationOptionItem[]
}

export interface AutoDirectTaskSubmitResponse {
  runId: string
  status: string
  chapterId: number
  chapterTitle?: string | null
  message?: string | null
}

export interface DialogueTtsSynthesizeResponse {
  dialogueId: number
  sceneId: number
  ttsStatus: TtsSynthesisStatus
  audioUrl?: string | null
  audioPreviewUrl?: string | null
  actualDurationMs?: number | null
  startOffsetMs?: number | null
  endOffsetMs?: number | null
  providerUsed?: string | null
  voiceIdUsed?: string | null
  message?: string | null
}

export interface ShotDurationBackCalcItem {
  shotId: number
  shotNumber: string
  previousEditDurationMs?: number | null
  recommendedEditDurationMs?: number | null
  previousGenerationDurationMs?: number | null
  recommendedGenerationDurationMs?: number | null
  matchedDialogueDurationMs?: number | null
  applied: boolean
  reason: string
}

export interface SceneDurationBackCalcResponse {
  sceneId: number
  applied: boolean
  updatedShotCount: number
  items: ShotDurationBackCalcItem[]
}

export interface TakeLipSyncEligibility {
  eligible: boolean
  status: LipSyncStatus
  reason: string
  matchedDialogueId?: number | null
  matchedDialogueAudioUrl?: string | null
}

export interface TakeLipSyncResponse {
  takeId: number
  shotId: number
  lipsyncStatus: LipSyncStatus
  skipped: boolean
  reason: string
  lipsyncMediaUrl?: string | null
  lipsyncPreviewUrl?: string | null
}

export interface TimelineClipView {
  id: number
  trackId: number
  shotId?: number | null
  takeId?: number | null
  dialogueId?: number | null
  artifactId?: number | null
  mediaUrl?: string | null
  previewUrl?: string | null
  timelineStartMs: number
  timelineEndMs: number
  sourceTrimStartMs: number
  sourceTrimEndMs?: number | null
  gainDb: number
  fadeInMs: number
  fadeOutMs: number
  textContent?: string | null
  sortOrder: number
}

export interface TimelineTrackView {
  id: number
  trackType: TimelineTrackType
  name: string
  sortOrder: number
  volumeDb: number
  muted: boolean
  duckingEnabled: boolean
  clips: TimelineClipView[]
}

export interface TimelineView {
  id: number
  projectId: number
  sceneId?: number | null
  chapterId?: number | null
  title: string
  fps: number
  width: number
  height: number
  totalDurationMs: number
  mixConfig: TimelineMixConfig
  exportStatus: TimelineExportStatus
  exportedArtifactId?: number | null
  exportedMediaUrl?: string | null
  exportedPreviewUrl?: string | null
  exportScript?: string | null
  srtContent?: string | null
  exportError?: string | null
  serverFfmpegAvailable: boolean
  tracks: TimelineTrackView[]
  createdAt?: string
  updatedAt?: string
}

export interface MotionModeRoiRow {
  modeBucket: string
  totalTakes: number
  adoptedTakes: number
  adoptionRate?: number | null
  silentReadableRate?: number | null
  actionCompletionRate?: number | null
  totalCostCents: number
  costPerAdoptedSecondCents?: number | null
  avgManualDurationMs: number
}

export interface SceneMotionRoiResponse {
  sceneId: number
  sceneTitle: string
  l4L5ShotCount: number
  rows: MotionModeRoiRow[]
  recommendation: string
}
