import SilvSystemSearchPanel from './SilvSystemSearchPanel';

/** Menu: Search > Code Table Search > Silvicultural System Search (SIL35). */
const SilvSystemSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Silviculture System Search</h1>
        <p className="results-search__subtitle">
          Silviculture systems with their variants and cut phases.
        </p>
      </div>
    </div>
    <SilvSystemSearchPanel />
  </div>
);

export default SilvSystemSearchPage;
