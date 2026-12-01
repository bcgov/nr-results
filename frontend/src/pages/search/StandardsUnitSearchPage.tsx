import StandardsUnitSearchPanel from './StandardsUnitSearchPanel';

/** Menu: Search > Standards Unit Search (RESULTS110). */
const StandardsUnitSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Standards Unit Search</h1>
        <p className="results-search__subtitle">
          Find stocking standards units by opening, tenure, standards ID, BEC or milestone dates.
        </p>
      </div>
    </div>
    <StandardsUnitSearchPanel persistKey="results:standardsUnitSearch" />
  </div>
);

export default StandardsUnitSearchPage;
