import { describe, expect, it } from 'vitest'
import { PROMPT_DRAFT_FIELD, PROMPT_USER_INSTRUCTION_MAX_LENGTH } from '@/api/promptDraftApi'
import {
  buildPromptDraftPayload,
  resolvePromptInstructionMode,
  resolvePromptInstructionPlaceholder,
} from './promptDraftInstruction'

describe('promptDraftInstruction', () => {
  it('defaults to inline mode for media prompts and collapsible mode for script fields', () => {
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.IMAGE_PROMPT)).toBe('inline')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.IMAGE_NEGATIVE_PROMPT)).toBe('inline')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT)).toBe('inline')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.VIDEO_PROMPT)).toBe('inline')

    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.SHOT_CONTENT)).toBe('collapsible')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.SHOT_DIALOGUE)).toBe('collapsible')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.SHOT_SOUND_EFFECT)).toBe('collapsible')
    expect(resolvePromptInstructionMode(undefined)).toBe('collapsible')

    // 显式指定优先于默认推导
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'off')).toBe('off')
    expect(resolvePromptInstructionMode(PROMPT_DRAFT_FIELD.SHOT_CONTENT, 'inline')).toBe('inline')
  })

  it('selects contextual placeholders by field and asset visual kind', () => {
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'STATE')).toContain('古铜镜')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'SCENE_DESIGN')).toContain('暴雨')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'PROP_DESIGN')).toContain('古铜镜')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT)).toContain('镜子真身')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.VIDEO_PROMPT)).toContain('慢推近景')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'FRONT', '自定义引导')).toBe('自定义引导')
  })

  it('merges trimmed userInstruction into draft payloads and strips blank values', () => {
    const base = { field: PROMPT_DRAFT_FIELD.IMAGE_PROMPT, assetId: 12 }

    expect(buildPromptDraftPayload(base, '  真身是一面古铜镜，非人形  ')).toEqual({
      field: PROMPT_DRAFT_FIELD.IMAGE_PROMPT,
      assetId: 12,
      userInstruction: '真身是一面古铜镜，非人形',
    })
    // 不修改原请求对象
    expect('userInstruction' in base).toBe(false)

    // 空白输入不发送空字段，同时移除请求中残留的空白 userInstruction
    expect(buildPromptDraftPayload({ ...base, userInstruction: '   ' }, '   ')).toEqual(base)

    // 本地未输入时保留调用方显式传入的非空 userInstruction
    expect(buildPromptDraftPayload({ ...base, userInstruction: '保留外部要求' }, '')).toEqual({
      ...base,
      userInstruction: '保留外部要求',
    })

    // 超长文本按后端上限截断
    const oversized = '镜'.repeat(PROMPT_USER_INSTRUCTION_MAX_LENGTH + 50)
    const built = buildPromptDraftPayload(base, oversized)
    expect(String(built.userInstruction)).toHaveLength(PROMPT_USER_INSTRUCTION_MAX_LENGTH)
  })
})
