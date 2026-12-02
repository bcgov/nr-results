import ClientSearchPanel from './ClientSearchPanel';

/** Menu: Search > Code Table Search > Client Search (SIL21). */
const ClientSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Client Search</h1>
        <p className="results-search__subtitle">Find forest clients by acronym, number or name.</p>
      </div>
    </div>
    <ClientSearchPanel persistKey="results:clientSearch" />
  </div>
);

export default ClientSearchPage;
