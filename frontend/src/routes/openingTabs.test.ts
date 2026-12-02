import {
  dirtyPrompt,
  MULTI_DIRTY_MESSAGE,
  OTHER_DIRTY_MESSAGE,
} from '@/context/unsaved/UnsavedChangesContext';

import { isPathAllowed } from './access';
import {
  firstAllowedTab,
  isOpeningPathAllowed,
  matchOpeningPath,
  OPENING_TABS,
} from './openingTabs';

const canFrom = (actions: string[]) => (a: string) => actions.includes(a);
const noRoles = () => false;

describe('opening tabs (legacy C3)', () => {
  it('has the nine legacy tabs in order with their entry actions', () => {
    expect(OPENING_TABS.map((t) => t.label)).toEqual([
      'Opening Inquiry',
      'Multi-Tenure',
      'Stocking Standards',
      'Activities',
      'Projects',
      'Forest Cover',
      'Milestones',
      'Land Status',
      'Attachments',
    ]);
    expect(OPENING_TABS.find((t) => t.slug === 'projects')?.action).toBe(
      'RESULTS521OPENINGPROJECTSACTION',
    );
  });

  it('parses shell paths, including screen sub-routes', () => {
    expect(matchOpeningPath('/openings')).toEqual({
      openingId: undefined,
      tab: undefined,
      unknownTab: false,
    });
    expect(matchOpeningPath('/openings/42/activities/9001')?.tab?.slug).toBe('activities');
    expect(matchOpeningPath('/openings/42/nope')?.unknownTab).toBe(true);
    expect(matchOpeningPath('/openingsx')).toBeNull();
    expect(matchOpeningPath('/search/openings')).toBeNull();
  });

  it('gates a tab by its own action and the shell by any tab action', () => {
    const projectsOnly = canFrom(['RESULTS521OPENINGPROJECTSACTION']);
    expect(isOpeningPathAllowed('/openings/42/projects', projectsOnly)).toBe(true);
    expect(isOpeningPathAllowed('/openings/42/inquiry', projectsOnly)).toBe(false);
    expect(isOpeningPathAllowed('/openings', projectsOnly)).toBe(true);
    expect(
      isPathAllowed('/openings/42/land-status', canFrom(['RESULTS330LANDSTATUSACTION']), noRoles),
    ).toBe(true);
    expect(
      isPathAllowed(
        '/openings/42/land-status',
        canFrom(['RESULTS301OPENINGINQUIRYACTION']),
        noRoles,
      ),
    ).toBe(false);
    expect(firstAllowedTab(projectsOnly)?.slug).toBe('projects');
  });

  it('prompts like legacy multiformSaveCheck', () => {
    expect(dirtyPrompt([])).toBeNull();
    expect(dirtyPrompt(['a'], 'a')).toBeNull();
    expect(dirtyPrompt(['a'], 'b')).toBe(OTHER_DIRTY_MESSAGE);
    expect(dirtyPrompt(['a'])).toBe(OTHER_DIRTY_MESSAGE);
    expect(dirtyPrompt(['a', 'b'], 'a')).toBe(MULTI_DIRTY_MESSAGE);
  });
});

describe('add opening path', () => {
  it('needs RESULTS302ADDOPENINGACTION, not a tab action', () => {
    expect(isOpeningPathAllowed('/openings/new', (a) => a === 'RESULTS302ADDOPENINGACTION')).toBe(
      true,
    );
    expect(
      isOpeningPathAllowed('/openings/new', (a) => a === 'RESULTS301OPENINGINQUIRYACTION'),
    ).toBe(false);
    expect(isOpeningPathAllowed('/openings/new/inquiry', () => true)).toBe(false);
  });
});
