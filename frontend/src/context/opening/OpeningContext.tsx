import { createContext } from 'react';

import type { OpeningTab } from '@/routes/openingTabs';
import type { Tombstone, TombstoneKeyCheck, TombstoneKeys } from '@/services/openingTombstone';

/** Tab-owned header primary Save action (shown only on Opening inquiry tab). */
export interface OpeningHeaderSave {
  disabled: boolean;
  busy: boolean;
  onSave: () => void;
}

/** Header-level inline notification rendered directly under the opening page title. */
export interface OpeningHeaderNotice {
  kind: 'error' | 'warning' | 'info' | 'success';
  title: string;
  subtitle?: string;
  messages?: string[];
  closable?: boolean;
  /** Change this value to move focus to the notification (e.g. on save/delete refusal). */
  focusKey?: number;
}

/**
 * The "current opening" of the opening shell (legacy ResultsBucket +
 * tombstone form). It persists across tabs through the URL id
 * (`/openings/:openingId/<tab>`), the way legacy's bucket auto-filled the
 * next tab's Go.
 *
 * Screen agents (inside an opening tab):
 * - `tombstone` / `openingId`: what the tab shows. Load the tab's data by `openingId`.
 * - `saveEnabled('RESULTS305MULTITENUREACTION/Save')`: legacy getSaveEnabled
 *   (WebADE action AND editEnabled). Combine with the screen's status rules.
 * - `keyCheck()`: send it with every save/delete/status request
 *   (backend TombstoneKeyCheck -> KeyChangedGuard).
 * - `criteriaDirty`: the tombstone criteria were edited but not Go'd; legacy
 *   refused Save then ("Opening criteria has changed. Please reselect data.").
 * - `reload()`: after a successful write, refresh the header (status, areas,
 *   revision count).
 */
export interface OpeningContextShape {
  /** The opening id in the URL, or null on the bare `/openings` criteria page. */
  openingId: number | null;
  /** The loaded tombstone, or null (none yet, loading, or failed). */
  tombstone: Tombstone | null;
  loading: boolean;
  /** The last load/search failure (ApiRuleFailure carries the legacy messages). */
  failure: Error | null;
  /** The tab being shown (its `action` is the legacy screen action). */
  tab: OpeningTab | undefined;
  /** The tombstone criteria fields as currently typed. */
  criteria: TombstoneKeys;
  setCriteria: (next: TombstoneKeys) => void;
  /** Criteria differ from the loaded keys (legacy key-changed test, all 13 keys). */
  criteriaDirty: boolean;
  /** Legacy getSaveEnabled steps 2-3: SYSTEM_ADMIN or opening security. */
  editEnabled: boolean;
  /** USER_CAN_UPDATE_OPENING (server write fence). */
  canUpdate: boolean;
  /** OPENING.REVISION_COUNT as of the last load. */
  revisionCount: number | null;
  /** `can(action) && editEnabled`: legacy ResultsForm.getSaveEnabled for a button action. */
  saveEnabled: (action: string) => boolean;
  /** The key-changed payload for a write, or null when no opening is loaded. */
  keyCheck: () => TombstoneKeyCheck | null;
  /** Reloads the tombstone of the current opening id. */
  reload: () => Promise<void>;
  /** Tombstone Go. Resolves to the found tombstone (also made current); rejects with the legacy messages. */
  search: (criteria: TombstoneKeys) => Promise<Tombstone>;
  /** Tombstone Clear: empties the tombstone and resets the criteria to the user's defaults. */
  clear: () => void;
  /** Tab-owned primary Save action rendered in the shared page header. */
  headerSave: OpeningHeaderSave | null;
  setHeaderSave: (next: OpeningHeaderSave | null) => void;
  /** Closable inline notification rendered under the shared page title. */
  headerNotice: OpeningHeaderNotice | null;
  setHeaderNotice: (next: OpeningHeaderNotice | null) => void;
  clearHeaderNotice: () => void;
}

export const OpeningContext = createContext<OpeningContextShape | null>(null);
