import { Tab, TabList, Tabs } from '@carbon/react';
import type { FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { OPENING_TABS, openingPath, type OpeningTab } from '@/routes/openingTabs';

/**
 * The nine opening tabs (legacy C3). A tab the user may not enter (its legacy
 * screen action is not granted) is shown disabled. Switching tabs keeps the
 * opening (URL id, legacy ResultsBucket auto-fill) and first asks about
 * unsaved changes (legacy multiformSaveCheck).
 */
const OpeningTabBar: FC<{ openingId: string; active: OpeningTab | undefined }> = ({
  openingId,
  active,
}) => {
  const navigate = useNavigate();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const selectedIndex = Math.max(
    0,
    OPENING_TABS.findIndex((t) => t.slug === active?.slug),
  );

  return (
    <Tabs
      selectedIndex={selectedIndex}
      onChange={({ selectedIndex: i }) => {
        const next = OPENING_TABS[i];
        if (!next || next.slug === active?.slug) return;
        confirmDiscard(() => navigate(openingPath(openingId, next.slug)));
      }}
    >
      <TabList aria-label="Opening tabs" contained className="results-opening__tabs">
        {OPENING_TABS.map((t) => (
          <Tab
            key={t.slug}
            // The shown tab stays enabled even when refused (its body says so): Carbon
            // would otherwise move the selection, and so the route, to another tab.
            disabled={!can(t.action) && t.slug !== active?.slug}
            data-testid={`opening-tab-${t.slug}`}
          >
            {t.label}
          </Tab>
        ))}
      </TabList>
    </Tabs>
  );
};

export default OpeningTabBar;
