import ObjectiveSearchPanel from './ObjectiveSearchPanel';

/** Menu: Search > Code Table Search > Objective Search (RESULTS120). */
const ObjectiveSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Objective Search</h1>
        <p className="results-search__subtitle">
          Silviculture objectives allowed for each activity base.
        </p>
      </div>
    </div>
    <ObjectiveSearchPanel persistKey="results:objectiveSearch" />
  </div>
);

export default ObjectiveSearchPage;
