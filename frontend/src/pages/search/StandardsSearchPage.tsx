import StandardsSearchPanel, { type StandardsEntry } from './StandardsSearchPanel';

const TITLES: Record<StandardsEntry, { title: string; subtitle: string }> = {
  search: {
    title: 'Standards Search',
    subtitle: 'Fill in at least one field to find standards regimes.',
  },
  admin: {
    title: 'Standards Admin',
    subtitle:
      'Fill in at least one field to find a standards regime to view or maintain, or add a new one.',
  },
  eventTracking: {
    title: 'Standards Search',
    subtitle:
      'Fill in at least one field to find a standards regime, then use History to see its event tracking.',
  },
};

/**
 * RESULTS501, reached from three legacy menus that all opened the same screen
 * (results501StdsSrchAction.do?isMenuPick=true): Search > Code Table Search >
 * Standards Search, Admin > Standards Admin, and Event Tracking > Standards
 * Search. Only the heading differs; each keeps its own criteria for the tab.
 */
const StandardsSearchPage = ({ entry = 'search' }: { entry?: StandardsEntry }) => {
  const { title, subtitle } = TITLES[entry];
  return (
    <div className="results-search-page">
      <div className="results-search__header">
        <div>
          <h1>{title}</h1>
          <p className="results-search__subtitle">{subtitle}</p>
        </div>
      </div>
      <StandardsSearchPanel
        key={entry}
        entry={entry}
        persistKey={`results:standardsSearch:${entry}`}
      />
    </div>
  );
};

export default StandardsSearchPage;
