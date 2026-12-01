import { postSearch } from '@/services/paged';

/** RESULTS125 criteria (backend DamageAgentSearchRequest); both optional. */
export interface DamageAgentSearchCriteria {
  damageAgentCode: string;
  description: string;
}

export const EMPTY_DAMAGE_AGENT_CRITERIA: DamageAgentSearchCriteria = {
  damageAgentCode: '',
  description: '',
};

/** One RESULTS125 row; the screen shows only description ("CODE - description"). */
export interface DamageAgentSearchRow {
  silvDamageAgentCode: string;
  description: string;
}

export const searchDamageAgents = (criteria: DamageAgentSearchCriteria, page: number) =>
  postSearch<DamageAgentSearchCriteria, DamageAgentSearchRow>(
    '/v1/results/damage-agent-search',
    criteria,
    page,
  );
