import {
  Button,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import { Launch } from '@carbon/icons-react';
import type { FC } from 'react';
import { Link } from 'react-router-dom';

import { env } from '@/env';

import { JCRS_REPORTS, jcrsFolderUrl } from './jcrsReports';
import './reports.scss';

/** Printables inside RESULTS itself (docs/legacy/screens.md "In-application printables / exports"). */
const PRINTABLES: { what: string; where: string; link?: { to: string; label: string } }[] = [
  {
    what: 'Opening Summary Report (JCRS Opening Details report for one opening)',
    where: 'Opening Inquiry: "Opening Summary Report"',
    link: { to: '/search/openings', label: 'Find an opening' },
  },
  {
    what: 'Site plan, forest cover, activity and overlay maps',
    where: 'The map pages of an opening: print with the browser',
  },
  {
    what: 'Stocking standards amendment request',
    where: 'Amendment request: "Print"',
  },
];

/**
 * Reports (legacy menu Reports > JCRS Reports, docs/legacy/screens.md "R Reports and printables"). Legacy opened the
 * JCRS folder `/JCRS/RESULTS/Reports` in a new window; every extract (CSV) and report runs there, none inside
 * RESULTS. The page links the folder (VITE_JCRS_REPORTS_URL), lists what it holds, and points to the printables
 * RESULTS screens offer themselves. Ungated, as legacy.
 */
const ReportsPage: FC = () => {
  const url = jcrsFolderUrl(env.VITE_JCRS_REPORTS_URL);
  const pdf = JCRS_REPORTS.filter((r) => r.output === 'PDF/HTML');
  const csv = JCRS_REPORTS.filter((r) => r.output === 'CSV');

  const table = (caption: string, rows: typeof JCRS_REPORTS) => (
    <div className="reports__group">
      <h3 className="results-section__subtitle">{caption}</h3>
      <div className="reports__table-wrap">
        <Table size="md" aria-label={caption}>
          <TableHead>
            <TableRow>
              <TableHeader>Report</TableHeader>
              <TableHeader>JCRS location</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((r) => (
              <TableRow key={r.location}>
                <TableCell>{r.name}</TableCell>
                <TableCell className="reports__location">{r.location}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
    </div>
  );

  return (
    <div className="results-search-page reports">
      <div className="results-search__header">
        <div>
          <h1>Reports</h1>
          <p className="results-search__subtitle">
            RESULTS reports and CSV extracts run in JCRS (JasperReports Server).
          </p>
        </div>
      </div>

      <section className="results-section" aria-labelledby="reports-jcrs">
        <div className="results-section__header">
          <h2 className="results-section__title" id="reports-jcrs">
            JCRS Reports
          </h2>
          {url && (
            <div className="results-section__actions">
              <Button
                href={url}
                target="_blank"
                rel="noopener noreferrer"
                renderIcon={Launch}
                size="md"
              >
                Open JCRS Reports
              </Button>
            </div>
          )}
        </div>
        {!url && (
          <InlineNotification
            kind="info"
            lowContrast
            hideCloseButton
            title="JCRS reports are not configured for this environment."
          />
        )}
        <p>
          The <code>/JCRS/RESULTS/Reports</code> folder opens in a new window. Choose a report there
          and enter its parameters.
        </p>
        {table('Reports (PDF or HTML)', pdf)}
        {table('Extracts (CSV)', csv)}
      </section>

      <section className="results-section" aria-labelledby="reports-printables">
        <div className="results-section__header">
          <h2 className="results-section__title" id="reports-printables">
            Printables in RESULTS
          </h2>
        </div>
        <div className="reports__table-wrap">
          <Table size="md" aria-label="Printables in RESULTS">
            <TableHead>
              <TableRow>
                <TableHeader>What</TableHeader>
                <TableHeader>Where</TableHeader>
              </TableRow>
            </TableHead>
            <TableBody>
              {PRINTABLES.map((p) => (
                <TableRow key={p.what}>
                  <TableCell>{p.what}</TableCell>
                  <TableCell>
                    {p.where}
                    {p.link && (
                      <>
                        {' '}
                        (<Link to={p.link.to}>{p.link.label}</Link>)
                      </>
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      </section>
    </div>
  );
};

export default ReportsPage;
