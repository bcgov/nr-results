import ActivityCodeSearchPanel from './ActivityCodeSearchPanel';

/** Menu: Search > Code Table Search > Activity Code Search (SIL67). */
const ActivityCodeSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Activity Code Search</h1>
        <p className="results-search__subtitle">
          Base is required. Lists the technique and method combinations of that silviculture base.
        </p>
      </div>
    </div>
    <ActivityCodeSearchPanel persistKey="results:activityCodeSearch" />
  </div>
);

export default ActivityCodeSearchPage;
