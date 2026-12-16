import type { Scenario } from './types'

export const activityTypes = { OTHER: '一般活动', RECRUITMENT: '社团招新', LECTURE: '技术讲座', PERFORMANCE: '演出', COMPETITION: '比赛' }
export const scopes = { INTERNAL: '组织内部', CAMPUS: '全校开放', PUBLIC: '校内外开放' }
export const risks = { LOW: '低风险', MEDIUM: '中风险', HIGH: '高风险' }

export function describeScenario(s: Scenario) {
  return [activityTypes[s.activityType], scopes[s.openScope], risks[s.riskLevel], s.expectedAudience].join(' · ')
}
