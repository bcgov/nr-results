import { readFileSync } from 'node:fs';
import path from 'node:path';

/**
 * The legacy WebADE grants the backend authorizes with (role,action per line), read
 * from the backend's own copy so the mocked specs grant exactly what the server
 * would: backend/src/main/resources/security/webade-action-grants.csv, loaded by
 * WebadeActions. A user's actions are the union over the roles they hold; holding
 * a role does not imply the roles below it (WebadeActions javadoc).
 */
const GRANTS_CSV = path.join(
  import.meta.dirname,
  '..',
  '..',
  '..',
  'backend',
  'src',
  'main',
  'resources',
  'security',
  'webade-action-grants.csv',
);

let byRole: Map<string, Set<string>> | undefined;

const load = (): Map<string, Set<string>> => {
  if (byRole) return byRole;
  byRole = new Map();
  for (const line of readFileSync(GRANTS_CSV, 'utf-8').split('\n')) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const comma = trimmed.indexOf(',');
    const role = trimmed.slice(0, comma);
    const action = trimmed.slice(comma + 1);
    if (!byRole.has(role)) byRole.set(role, new Set());
    byRole.get(role)!.add(action);
  }
  return byRole;
};

/** Every action granted to any of `roles` (canonical role names, e.g. RESULTS_UPDATE). */
export const actionsFor = (roles: readonly string[]): string[] => {
  const grants = load();
  const out = new Set<string>();
  for (const role of roles) for (const a of grants.get(role) ?? []) out.add(a);
  return [...out].sort();
};

/** True when one of `roles` is granted `action`. */
export const roleCan = (roles: readonly string[], action: string): boolean =>
  roles.some((r) => load().get(r)?.has(action) ?? false);
