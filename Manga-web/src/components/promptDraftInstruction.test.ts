import { describe, expect, it } from 'vitest'
import { PROMPT_DRAFT_FIELD, PROMPT_USER_INSTRUCTION_MAX_LENGTH } from '@/api/promptDraftApi'
import {
  buildPromptDraftPayload,
  resolvePromptInstructionPlaceholder,
} from './promptDraftInstruction'

describe('promptDraftInstruction', () => {
  it('selects contextual placeholders by field and asset visual kind', () => {
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'STATE')).toContain('古铜镜')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'SCENE_DESIGN')).toContain('暴雨')
    expect(resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.IMAGE_PROMPT, 'PROP_DESIGN')).toContain('古铜镜')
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
