import ActivitySearchPanel from './ActivitySearchPanel';

/** Menu: Search > Activity Search (RESULTS105). */
const ActivitySearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Activity Search</h1>
        <p className="results-search__subtitle">
          Fill in at least one of: Opening, Opening ID, Licence No, Timber Mark, or Project ID.
        </p>
      </div>
    </div>
    <ActivitySearchPanel persistKey="results:activitySearch" />
  </div>
);

export default ActivitySearchPage;
