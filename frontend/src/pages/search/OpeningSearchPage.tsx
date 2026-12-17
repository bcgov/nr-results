import { useEffect } from 'react';

import OpeningSearchPanel from './OpeningSearchPanel';
import { OPENING_SEARCH_GUIDANCE } from './openingSearchGuidance';

/** Menu: Search > Openings (SIL56). */
const OpeningSearchPage = () => {
  useEffect(() => {
    const previous = document.title;
    document.title = 'Opening search';
    return () => {
      document.title = previous;
    };
  }, []);

  return (
    <div className="results-search-page">
      <div className="results-search__header">
        <div>
          <h1>Opening search</h1>
          <p className="results-search__subtitle">{OPENING_SEARCH_GUIDANCE}</p>
        </div>
      </div>
      <OpeningSearchPanel persistKey="results:openingSearch" />
    </div>
  );
};

export default OpeningSearchPage;
