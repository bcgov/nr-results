import StandardsUnitSearchPanel from './StandardsUnitSearchPanel';

/** Menu: Search > Standards Unit Search (RESULTS110). */
const StandardsUnitSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Standards Unit Search</h1>
        <p className="results-search__subtitle">
          Fill in at least one of: Opening, Opening ID, Licensee Opening ID, Licence No, Timber
          Mark, or Standards ID. A Date Type is needed when you enter a date.
        </p>
      </div>
    </div>
    <StandardsUnitSearchPanel persistKey="results:standardsUnitSearch" />
  </div>
);

export default StandardsUnitSearchPage;
