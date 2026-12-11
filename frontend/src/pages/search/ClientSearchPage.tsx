import ClientSearchPanel from './ClientSearchPanel';

/** Menu: Search > Code Table Search > Client Search (SIL21). */
const ClientSearchPage = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Client Search</h1>
        <p className="results-search__subtitle">
          Fill in at least one of: Client Acronym, Client Number, Last Name, First Name, or Middle
          Name.
        </p>
      </div>
    </div>
    <ClientSearchPanel persistKey="results:clientSearch" />
  </div>
);

export default ClientSearchPage;
