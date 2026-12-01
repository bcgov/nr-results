import ProjectSearchPanel from './ProjectSearchPanel';

/** Menu: Projects > Projects Search (RESULTS520). Details and Add New open RESULTS525. */
const ProjectSearchRoutes = () => (
  <div className="results-search-page">
    <div className="results-search__header">
      <div>
        <h1>Projects Search</h1>
        <p className="results-search__subtitle">
          Silviculture projects by Project ID, contractor, or org unit and one other criterion.
        </p>
      </div>
    </div>
    <ProjectSearchPanel persistKey="results:projectSearch" />
  </div>
);

export default ProjectSearchRoutes;
