import DamageAgentSearchPanel from './DamageAgentSearchPanel';

/** Menu: Search > Code Table Search > Damage Agent Search (RESULTS125). */
const DamageAgentSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Damage Agent Search</h1>
        <p className="results-search__subtitle">Find damage agents by code or name.</p>
      </div>
    </div>
    <DamageAgentSearchPanel persistKey="results:damageAgentSearch" />
  </div>
);

export default DamageAgentSearchPage;
