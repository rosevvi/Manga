import { describe, expect, it } from 'vitest'
import {
  agentDisplayName,
  ASSET_CONCEPT_DESIGNER_ROLE,
  capabilityDisplayName,
  extractSchemaParameters,
  isSingleTurnDraftRole,
  PROMPT_DESIGNER_ROLE,
} from './agentProfile'
import { compareAgentDefinitions } from '@/components/agentProfileComparison'

describe('agentProfile helpers', () => {
  it('resolves Chinese agent display names with built-in and role fallbacks', () => {
    expect(agentDisplayName({ profileId: 'manga_director', displayName: '项目助手', role: 'manga_director' }))
      .toBe('项目助手')
    expect(agentDisplayName({ profileId: 'manga_director', displayName: null, role: 'manga_director' }))
      .toBe('项目管理助手')
    expect(agentDisplayName({ profileId: 'asset_concept_designer' }))
      .toBe('美术概念设计师')
    expect(isSingleTurnDraftRole(PROMPT_DESIGNER_ROLE)).toBe(true)
    expect(isSingleTurnDraftRole(ASSET_CONCEPT_DESIGNER_ROLE)).toBe(true)
    expect(isSingleTurnDraftRole('manga_director')).toBe(false)
    expect(agentDisplayName({ profileId: 'unknown', role: 'chapter_asset_extractor' }))
      .toBe('章节资产识别师')
    expect(agentDisplayName({ profileId: 'raw_id' }))
      .toBe('raw_id')
  })

  it('maps capability codes to readable Chinese names', () => {
    expect(capabilityDisplayName('get_project_overview')).toBe('读取项目信息')
    expect(capabilityDisplayName('propose_script_change')).toBe('提出章节变更')
    expect(capabilityDisplayName('custom_tool')).toBe('custom_tool')
  })

  it('extracts structured schema parameter rows with types, required flags, and constraints', () => {
    const rows = extractSchemaParameters({
      type: 'object',
      required: ['chapterId', 'assets'],
      properties: {
        chapterId: {
          type: 'integer',
          minimum: 1,
          description: '目标章节 ID',
        },
        mode: {
          type: 'string',
          enum: ['APPEND', 'REPLACE'],
          default: 'APPEND',
          description: '写入模式',
        },
        assets: {
          type: 'array',
          minItems: 1,
          maxItems: 40,
          items: {
            type: 'object',
            properties: { title: { type: 'string' }, prompt: { type: 'string' } },
          },
          description: '资产清单',
        },
      },
    })

    expect(rows).toEqual([
      {
        name: 'chapterId',
        type: 'integer',
        required: true,
        description: '目标章节 ID',
        constraints: ['范围：≥ 1'],
      },
      {
        name: 'mode',
        type: 'string',
        required: false,
        description: '写入模式',
        constraints: ['可选值：APPEND / REPLACE', '默认：APPEND'],
      },
      {
        name: 'assets',
        type: 'object (2 字段)[]',
        required: true,
        description: '资产清单',
        constraints: ['数量：至少 1 项，最多 40 项'],
      },
    ])
    expect(extractSchemaParameters({ type: 'object', properties: {} })).toEqual([])
  })

  it('compares agent capabilities order-insensitively and formats diffs with Chinese labels', () => {
    const base = {
      displayName: '项目管理助手',
      capabilities: ['get_script_structure', 'get_project_overview'],
    }
    const reordered = {
      displayName: '项目管理助手',
      capabilities: ['get_project_overview', 'get_script_structure'],
    }
    expect(compareAgentDefinitions(base, reordered)).toEqual([])

    const expanded = {
      displayName: '项目管理助手',
      capabilities: ['get_project_overview', 'propose_script_change'],
    }
    const diffs = compareAgentDefinitions(base, expanded)
    expect(diffs).toHaveLength(1)
    expect(diffs[0].key).toBe('capabilities')
    expect(diffs[0].before).toContain('读取剧本结构 (get_script_structure)')
    expect(diffs[0].after).toContain('提出章节变更 (propose_script_change)')
  })
})
