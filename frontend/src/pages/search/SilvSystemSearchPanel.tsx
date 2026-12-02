import { useEffect, useRef, type FC } from 'react';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { searchSilvSystems, type SilvSystemSearchRow } from '@/services/silvSystemSearch';

const COLUMNS: Column<SilvSystemSearchRow>[] = [
  { key: 'silvSystemCode', header: 'System' },
  { key: 'silvSystemVariantCode', header: 'System Variant' },
  { key: 'silvCutPhaseCode', header: 'Cut Phase' },
  { key: 'description', header: 'Description' },
];

type NoCriteria = Record<string, never>;
const NO_CRITERIA: NoCriteria = {};
const run = (_c: NoCriteria, page: number) => searchSilvSystems(page);

/**
 * SIL35 Silviculture System Search (docs/legacy/screens.md "SIL35"). No
 * criteria: the list loads every time the screen is shown, as legacy did.
 * With `onSelect` it is the RESULTS316 `searchSystem` lookup and each row
 * offers Select (316 takes the system, variant and cut phase codes).
 */
const SilvSystemSearchPanel: FC<{ onSelect?: (row: SilvSystemSearchRow) => void }> = ({
  onSelect,
}) => {
  const s = usePagedSearch<NoCriteria, SilvSystemSearchRow>(NO_CRITERIA, run);
  const loadedRef = useRef(false);
  const { search } = s;

  useEffect(() => {
    if (loadedRef.current) return;
    loadedRef.current = true;
    void search();
  }, [search]);

  return (
    <>
      <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
      <SearchResultsTable
        columns={COLUMNS}
        result={s.result}
        loading={s.loading}
        onPage={(p) => void s.goToPage(p)}
        onSelect={onSelect}
        rowKey={(r, i) =>
          `${r.silvSystemCode}-${r.silvSystemVariantCode ?? ''}-${r.silvCutPhaseCode}-${i}`
        }
      />
    </>
  );
};

export default SilvSystemSearchPanel;
