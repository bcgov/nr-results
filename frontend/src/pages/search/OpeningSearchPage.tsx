import OpeningSearchPanel from './OpeningSearchPanel';

/** Menu: Search > Opening Tenure Search (SIL56). */
const OpeningSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Opening Tenure Search</h1>
        <p className="results-search__subtitle">
          Find openings by opening number, licence, timber mark, client or dates.
        </p>
      </div>
    </div>
    <OpeningSearchPanel persistKey="results:openingSearch" />
  </div>
);

export default OpeningSearchPage;
