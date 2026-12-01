/**
 * The JCRS (JasperReports Server) reports in the `/JCRS/RESULTS/Reports` folder that legacy Reports > JCRS Reports
 * opened (docs/legacy/screens.md "R Reports and printables"). They run in JCRS, not in RESULTS; the list is shown
 * so users know what the folder holds. Names are JCRS's own (typos included).
 */
export interface JcrsReport {
  name: string;
  output: 'PDF/HTML' | 'CSV';
  location: string;
}

/** The folder legacy appended to `jcrs-report-url` (menu.jsp). */
export const JCRS_FOLDER = '/JCRS/RESULTS/Reports';

/**
 * Legacy `jcrs-report-url + "&folderUri=/JCRS/RESULTS/Reports"`. A configured URL that already names a folder is
 * used as it is; one without a query string gets `?`. Empty when not configured.
 */
export function jcrsFolderUrl(base: string | undefined): string {
  const b = (base ?? '').trim();
  if (b === '') return '';
  if (b.includes('folderUri=')) return b;
  const sep = b.includes('?') ? (b.endsWith('?') || b.endsWith('&') ? '' : '&') : '?';
  return `${b}${sep}folderUri=${JCRS_FOLDER}`;
}

const r = (name: string, output: JcrsReport['output'], location: string): JcrsReport => ({
  name,
  output,
  location,
});

export const JCRS_REPORTS: JcrsReport[] = [
  r(
    'RLSTActivity02 - Silviculture Five Year Planning Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_5_YR_PLANNING.rpt',
  ),
  r('RLSTCore01-Opening Details_Report', 'PDF/HTML', 'JCRS/RESULTS/Reports/opening_summary_4'),
  r(
    'RLSTCore05-Achievement of Ministry Free Growing Obligations Under Forest Stand Management Fund',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_FG_OBLIG.rpt',
  ),
  r(
    'RLSTCore07-RESULTS FDP and FSP Stocking Standards Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RDD009-PDF',
  ),
  r(
    'RSLTActivity01 - Silviculture Five Year Complete Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_5_YR_COMPLETE.rpt',
  ),
  r(
    'RSLTActivity03 - Recipient Silviculture Accomplishment in RESULTS',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_REC_SIL_ACC.rpt',
  ),
  r(
    'RSLTCore02-Changes in the Not Satisfactorily Restored (NRS) to Crown Land',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/CI04',
  ),
  r(
    'RSLTCore03-% Permanent Access Structures - Summary Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_SUMMARY.rpt',
  ),
  r(
    'RSLTCore04-% Permanent Access Structures',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_OPENING.rpt',
  ),
  r(
    'RSLTCore06-Wildlife Tree Retention1',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_WLDLF_TREE_RTN1A.rpt',
  ),
  r('RSLTExtract01 - CSV - Opening Report', 'CSV', 'JCRS/RESULTS/Reports/RDD001'),
  r(
    'RSLTExtract02 - CSV-Standards Units and Milestones Report',
    'CSV',
    'JCRS/RESULTS/Reports/RDD002',
  ),
  r('RSLTExtract03 - CSV - Disturbance Report', 'CSV', 'JCRS/RESULTS/Reports/RDD003'),
  r('RSLTExtract04 - CSV - Activity Report', 'CSV', 'JCRS/RESULTS/Reports/RDD004'),
  r('RSLTExtract05 - CSV - Planting Report', 'CSV', 'JCRS/RESULTS/Reports/RDD005'),
  r('RSLTExtract06 - CSV - Forest Cover Inventory Report', 'CSV', 'JCRS/RESULTS/Reports/RDD006'),
  r('RSLTExtract07-CSV-Forest Cover Silviculture Report1', 'CSV', 'JCRS/RESULTS/Reports/RDD007'),
  r('RSLTExtract08-CSV-Forest Cover Tree Species Report1', 'CSV', 'JCRS/RESULTS/Reports/RDD008'),
  r(
    'RSLTExtract09-CSV-RESULTS FDP and FSP Stocking Standards Report1',
    'CSV',
    'JCRS/RESULTS/Reports/RDD009-CSV',
  ),
  r('RSLTExtract10-CSV-Milestone Report1', 'CSV', 'JCRS/RESULTS/Reports/RDD011'),
  r(
    'RSLTExtract11-CSV-Regeneration/Free Growing Assessment Report1',
    'CSV',
    'JCRS/RESULTS/Reports/ISSAWM01_CSV',
  ),
  r(
    'RSLTExtract12-CSV-Stocking Standards Unit Modifications Summary Report',
    'CSV',
    'JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_SUMMARY_CSV.rpt',
  ),
  r(
    'RSLTExtract13-CSV-Stocking Standards Unit Modifications Detail Report',
    'CSV',
    'JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_DETAIL_CSV.rpt',
  ),
  r(
    'RSLTExtract14-CSV-% Permanent Access Structures - Opening Report',
    'CSV',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_OPENING_CSV.rpt',
  ),
  r(
    'RSLTExtract15-CSV-Wildlife Tree Retention',
    'CSV',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV.rpt',
  ),
  r(
    'RSLTExtract16-CSV-Recipient Silviculture Accomplishments in RESULTS',
    'CSV',
    'JCRS/RESULTS/Reports/RSLTRPT_REC_SIL_ACC_CSV.rpt',
  ),
  r(
    'RSLTMilestone01-Regeneration/Free Growing Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/ISSAWM01',
  ),
  r(
    'RSLTMilestone02-Regeneration/Free Growing Assessment Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/ISSAWM01_PDF',
  ),
  r(
    'RSLTSU01-Stocking Standards Unit Modifications Summary Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_SUMMARY.rpt',
  ),
  r(
    'RSLTSU02-Stocking Standards Unit Modifications Detila Report',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_DETAIL.rpt',
  ),
  r(
    'RSLTSU03-Amendment Status Report (and Variance Status Report)',
    'PDF/HTML',
    'JCRS/RESULTS/Reports/RSLTRPT_RSLT_AMEND_STATUS.rpt',
  ),
];
