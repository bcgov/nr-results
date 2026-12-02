import BgcSearchPanel from './BgcSearchPanel';

/** Menu: Search > Code Table Search > BGC Zone/Sub Zone Search (SIL52). */
const BgcSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>BGC Zone/Sub Zone Search</h1>
        <p className="results-search__subtitle">
          Find current BGC zones, subzones and site series.
        </p>
      </div>
    </div>
    <BgcSearchPanel persistKey="results:bgcSearch" />
  </div>
);

export default BgcSearchPage;
