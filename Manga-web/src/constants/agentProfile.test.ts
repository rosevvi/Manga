import { describe, expect, it } from 'vitest'
import {
  agentDisplayName,
  ASSET_CONCEPT_DESIGNER_ROLE,
  capabilityDisplayName,
  extractSchemaParameters,
  isSingleTurnDraftRole,
  PROMPT_DESIGNER_ROLE,
  STAGING_DIRECTOR_ROLE,
} from './agentProfile'
import { compareAgentDefinitions } from '@/components/agentProfileComparison'

describe('agentProfile helpers', () => {
  it('resolves Chinese agent display names with built-in and role fallbacks', () => {
    expect(agentDisplayName({ profileId: 'custom_expert', displayName: '分镜节奏专家', role: 'script_parser' }))
      .toBe('分镜节奏专家')
    expect(agentDisplayName({ profileId: 'manga_director', displayName: null, role: 'manga_director' }))
      .toBe('项目管理助手')
    expect(agentDisplayName({ profileId: 'storyboard_director' }))
      .toBe('分镜导演')
    expect(agentDisplayName({ profileId: 'staging_director' }))
      .toBe('视觉演出导演')
    expect(agentDisplayName({ profileId: 'asset_concept_designer' }))
      .toBe('美术概念设计师')
    expect(isSingleTurnDraftRole(PROMPT_DESIGNER_ROLE)).toBe(true)
    expect(isSingleTurnDraftRole(STAGING_DIRECTOR_ROLE)).toBe(true)
    expect(isSingleTurnDraftRole(ASSET_CONCEPT_DESIGNER_ROLE)).toBe(true)
    expect(isSingleTurnDraftRole('storyboard_director')).toBe(false)
    expect(agentDisplayName({ profileId: 'unknown_worker', role: 'continuity_reviewer' }))
      .toBe('连续性评审师')
    expect(agentDisplayName({ profileId: 'raw_id' }))
      .toBe('raw_id')
  })

  it('maps capability codes to readable Chinese names', () => {
    expect(capabilityDisplayName('get_project_overview')).toBe('读取项目信息')
    expect(capabilityDisplayName('propose_storyboard_change')).toBe('提出分镜草稿')
    expect(capabilityDisplayName('submit_creative_step_result')).toBe('提交协作步骤结果')
    expect(capabilityDisplayName('custom_tool')).toBe('custom_tool')
  })

  it('extracts structured schema parameter rows with types, required flags, and constraints', () => {
    const rows = extractSchemaParameters({
      type: 'object',
      required: ['chapterId', 'shots'],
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
        shots: {
          type: 'array',
          minItems: 1,
          maxItems: 40,
          items: {
            type: 'object',
            properties: { title: { type: 'string' }, prompt: { type: 'string' } },
          },
          description: '镜头清单',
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
        name: 'shots',
        type: 'object (2 字段)[]',
        required: true,
        description: '镜头清单',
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
      capabilities: ['get_project_overview', 'propose_storyboard_change'],
    }
    const diffs = compareAgentDefinitions(base, expanded)
    expect(diffs).toHaveLength(1)
    expect(diffs[0].key).toBe('capabilities')
    expect(diffs[0].before).toContain('读取剧本结构 (get_script_structure)')
    expect(diffs[0].after).toContain('提出分镜草稿 (propose_storyboard_change)')
  })
})
