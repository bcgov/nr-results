import { Button } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import SearchResultsTable from '@/components/search/SearchResultsTable';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import type { PagedResult } from '@/services/paged';
import { PROJECT_COLUMNS } from '@/pages/projects/ProjectSearchPanel';
import {
  A521,
  getOpeningProjects,
  maintainProjectPath,
  type ProjectRow,
} from '@/pages/projects/projectsApi';

/**
 * RESULTS521 Opening Projects (opening tab 5; docs/legacy/screens.md "P521"): the projects having an activity on
 * the opening, read-only, with Details to RESULTS525. Loads with the opening (legacy auto-fill), and again when the
 * tombstone reloads.
 */
const OpeningProjectsTab: FC = () => {
  const { openingId, tombstone } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const loadKey = `${openingId ?? ''}|${tombstone?.keys.openingId ?? ''}|${tombstone?.openingRevisionCount ?? ''}`;
  const [state, setState] = useState<{
    key: string;
    rows: ProjectRow[] | null;
    failure: Error | null;
  } | null>(null);

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    getOpeningProjects(openingId)
      .then((rows) => live && setState({ key: loadKey, rows, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setState({
            key: loadKey,
            rows: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          }),
      );
    return () => {
      live = false;
    };
  }, [openingId, loadKey]);

  const loading = state?.key !== loadKey;
  const rows = loading ? null : (state?.rows ?? null);
  const result: PagedResult<ProjectRow> | null = rows
    ? {
        content: rows,
        page: 0,
        size: Math.max(1, rows.length),
        totalElements: rows.length,
        messages: [],
      }
    : null;

  return (
    <section className="results-section opening-projects">
      <div className="results-section__header">
        <h2 className="results-section__title">Projects</h2>
      </div>
      <RuleErrorNotification failure={loading ? null : (state?.failure ?? null)} />
      {rows && rows.length === 0 ? (
        // Legacy `results.web.error.usr.noRecord` ("No records found."): not a search, so the
        // list's empty state rather than the table's "No results found".
        <NoRecords body="No projects have an activity on this opening." />
      ) : (
        <SearchResultsTable
          columns={PROJECT_COLUMNS}
          result={result}
          loading={loading}
          onPage={() => undefined}
          actions={(r) => (
            <Button
              kind="ghost"
              size="sm"
              disabled={!can(`${A521}/Details`)}
              onClick={() => navigate(maintainProjectPath(r.silvicultureProjectId))}
            >
              Details
            </Button>
          )}
          rowKey={(r) => String(r.silvicultureProjectId)}
        />
      )}
    </section>
  );
};

export default OpeningProjectsTab;
