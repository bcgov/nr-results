import OpeningSearchPanel from '@/pages/search/OpeningSearchPanel';
import { OPENING_SEARCH_GUIDANCE } from '@/pages/search/openingSearchGuidance';

/**
 * Menu: Event Tracking > Opening Tenure Search. Legacy opened the same SIL56 screen
 * (`results56OpenTenSrchAction.do?isMenuPick=true`, docs/legacy/screens.md "Event Tracking"); the
 * row History action (RESULTS56OPENTENSRCHACTION/History) opens RESULTS610 for the opening. Its
 * criteria and results are kept apart from Search > Opening Tenure Search.
 */
const EventTrackingOpeningsPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Opening search</h1>
        <p className="results-search__subtitle">
          {OPENING_SEARCH_GUIDANCE} Then use History to see its event tracking.
        </p>
      </div>
    </div>
    <OpeningSearchPanel persistKey="results:eventTrackingOpeningSearch" showHistory />
  </div>
);

export default EventTrackingOpeningsPage;
