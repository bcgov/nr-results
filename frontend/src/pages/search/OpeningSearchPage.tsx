import OpeningSearchPanel from './OpeningSearchPanel';
import { OPENING_SEARCH_GUIDANCE } from './openingSearchGuidance';

/** Menu: Search > Opening Tenure Search (SIL56). */
const OpeningSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Opening Tenure Search</h1>
        <p className="results-search__subtitle">{OPENING_SEARCH_GUIDANCE}</p>
      </div>
    </div>
    <OpeningSearchPanel persistKey="results:openingSearch" />
  </div>
);

export default OpeningSearchPage;
