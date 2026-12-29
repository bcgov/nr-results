import { CaretLeft, CaretRight } from '@carbon/icons-react';
import {
  Button,
  DataTable,
  Dropdown,
  IconButton,
  Link,
  Modal,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextArea,
} from '@carbon/react';
import { useEffect, useMemo, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { openingPath } from '@/routes/openingTabs';

import EventHeader from './EventHeader';
import {
  detailPath,
  getEventDescription,
  getEventHistory,
  type EventHistory,
  type EventHistoryRow,
  type EventOwner,
} from './eventTrackingApi';
import './eventTracking.scss';

/** RESULTS610 actions (webade-action-grants.csv). */
const A610 = 'RESULTS610EVENTTRACKHISTACTION';
const A610_DETAILS = `${A610}/Details`;
const A610_DETAILS_314 = `${A610}/Details314`;
const A610_DESCRIPTION = 'RESULTS610EVENTTRACKHISTDESCRACTION';
const A615 = 'RESULTS615EVENTTRACKDETACTION';
const A314 = 'RESULTS314STDSHISTORYDETAILACTION';

const DEFAULT_PAGE_SIZE = 10;
const PAGE_SIZES = [10, 20, 50, 100];

type SortKey =
  | 'amendmentNumber'
  | 'eventDateTime'
  | 'userName'
  | 'event'
  | 'description'
  | 'xmlFileName'
  | 'emailSentInd'
  | 'sentTo';

type SortDir = 'ASC' | 'DESC';

const DEFAULT_SORT_KEY: SortKey = 'eventDateTime';
const DEFAULT_SORT_DIR: SortDir = 'DESC';

const OPENING_HEADERS: { key: SortKey; header: string }[] = [
  { key: 'amendmentNumber', header: 'Amend' },
  { key: 'eventDateTime', header: 'Event date/time' },
  { key: 'userName', header: 'User' },
  { key: 'event', header: 'Event' },
  { key: 'description', header: 'Description' },
  { key: 'xmlFileName', header: 'Submission ID' },
  { key: 'emailSentInd', header: 'Email sent' },
  { key: 'sentTo', header: 'Sent to' },
];

const STANDARDS_HEADERS = OPENING_HEADERS.filter((h) => h.key !== 'amendmentNumber');

const EmptyCell: FC = () => (
  <span>
    <span aria-hidden="true">—</span>
    <span className="cds--visually-hidden">No value</span>
  </span>
);

const textOrEmpty = (value: string) => (value.trim() !== '' ? value : <EmptyCell />);

/** Parses Evt610Dao's `YYYY-MM-DD HH:MIAM` format to UTC epoch ms for chronological sorting. */
const parseEventDateTime = (raw: string): number | null => {
  const m = raw.trim().match(/^(\d{4})-(\d{2})-(\d{2})\s+(\d{1,2}):(\d{2})\s*([AP]M)$/i);
  if (!m) return null;
  const [, y, mo, d, hStr, mi, ap] = m;
  let hour = Number(hStr) % 12;
  if (ap.toUpperCase() === 'PM') hour += 12;
  return Date.UTC(Number(y), Number(mo) - 1, Number(d), hour, Number(mi));
};

const compareRows = (
  a: EventHistoryRow,
  b: EventHistoryRow,
  key: SortKey,
  dir: SortDir,
): number => {
  const av = a[key].trim();
  const bv = b[key].trim();
  if (av === '' && bv === '') return 0;
  if (av === '') return 1;
  if (bv === '') return -1;

  let cmp = 0;
  if (key === 'eventDateTime') {
    const at = parseEventDateTime(av);
    const bt = parseEventDateTime(bv);
    cmp = at != null && bt != null ? at - bt : av.localeCompare(bv);
  } else if (key === 'amendmentNumber') {
    const an = Number(av);
    const bn = Number(bv);
    cmp = Number.isFinite(an) && Number.isFinite(bn) ? an - bn : av.localeCompare(bv);
  } else {
    cmp = av.localeCompare(bv, undefined, { numeric: true, sensitivity: 'base' });
  }
  return dir === 'ASC' ? cmp : -cmp;
};

interface HistoryPaginationProps {
  page: number;
  pageSize: number;
  totalItems: number;
  onPageChange: (nextPageOneBased: number) => void;
  onPageSizeChange: (nextSize: number) => void;
}

const HistoryPagination: FC<HistoryPaginationProps> = ({
  page,
  pageSize,
  totalItems,
  onPageChange,
  onPageSizeChange,
}) => {
  const totalPages = Math.max(Math.ceil(totalItems / pageSize), 1);
  const startItem = Math.min(pageSize * (page - 1) + 1, totalItems);
  const endItem = Math.min(page * pageSize, totalItems);
  const backDisabled = page <= 1;
  const forwardDisabled = page >= totalPages;

  return (
    <div className="cds--pagination cds--pagination--md cds--layout--size-md results-search__pagination">
      <div className="cds--pagination__left">
        <Dropdown<number>
          id="evt610-page-size"
          className="results-search__page-size-dropdown"
          type="inline"
          size="md"
          direction="top"
          titleText="Items per page:"
          label={String(pageSize)}
          items={PAGE_SIZES}
          selectedItem={pageSize}
          itemToString={(n) => (n != null ? String(n) : '')}
          onChange={({ selectedItem }) => {
            if (selectedItem != null && selectedItem !== pageSize) {
              onPageSizeChange(selectedItem);
            }
          }}
        />
        <span className="cds--pagination__text cds--pagination__items-count">
          {`${startItem}–${endItem} of ${totalItems} items`}
        </span>
      </div>
      <div className="cds--pagination__right">
        <Select
          id="evt610-page-number"
          className="cds--select__page-number"
          labelText={`Page of ${totalPages} ${totalPages === 1 ? 'page' : 'pages'}`}
          inline
          hideLabel
          value={page}
          disabled={totalPages <= 1}
          onChange={(e) => {
            const nextPage = Number(e.target.value);
            if (nextPage >= 1 && nextPage <= totalPages && nextPage !== page) {
              onPageChange(nextPage);
            }
          }}
        >
          {Array.from({ length: totalPages }, (_, idx) => idx + 1).map((p) => (
            <SelectItem key={p} value={p} text={String(p)} />
          ))}
        </Select>
        <span className="cds--pagination__text">
          {`of ${totalPages} ${totalPages === 1 ? 'page' : 'pages'}`}
        </span>
        <div className="cds--pagination__control-buttons">
          <IconButton
            align="top"
            disabled={backDisabled}
            kind="ghost"
            className={`cds--pagination__button cds--pagination__button--backward${
              backDisabled ? ' cds--pagination__button--no-index' : ''
            }`}
            label="Previous page"
            aria-label="Previous page"
            onClick={() => onPageChange(page - 1)}
          >
            <CaretLeft />
          </IconButton>
          <IconButton
            align="top"
            disabled={forwardDisabled}
            kind="ghost"
            className={`cds--pagination__button cds--pagination__button--forward${
              forwardDisabled ? ' cds--pagination__button--no-index' : ''
            }`}
            label="Next page"
            aria-label="Next page"
            onClick={() => onPageChange(page + 1)}
          >
            <CaretRight />
          </IconButton>
        </div>
      </div>
    </div>
  );
};

/**
 * The RESULTS610 Event Description popup (results610EventTrackHistDescr.jsp): the full text in a
 * read-only 50x24 text area, and Close.
 */
const DescriptionModal: FC<{
  owner: EventOwner;
  row: EventHistoryRow | null;
  onClose: () => void;
}> = ({ owner, row, onClose }) => {
  const [text, setText] = useState<{
    row: EventHistoryRow;
    text: string | null;
    failure: Error | null;
  } | null>(null);

  useEffect(() => {
    if (!row) return;
    let live = true;
    getEventDescription(owner, row)
      .then((t) => {
        if (live) setText({ row, text: t, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setText({ row, text: null, failure: e instanceof Error ? e : new Error(String(e)) });
      });
    return () => {
      live = false;
    };
  }, [owner, row]);

  const current = text && text.row === row ? text : null;
  return (
    <Modal
      open={row != null}
      passiveModal
      modalHeading="Event Description"
      onRequestClose={onClose}
      size="sm"
      className="results-dialog"
    >
      {row != null && current == null && <SkeletonText paragraph lineCount={4} />}
      {current?.failure && <RuleErrorNotification failure={current.failure} inline />}
      {current?.text != null && (
        <TextArea
          id="evt610-description"
          labelText="Description"
          hideLabel
          readOnly
          rows={24}
          cols={50}
          value={current.text}
        />
      )}
      <div className="results-dialog__actions">
        <Button kind="primary" onClick={onClose}>
          Close
        </Button>
      </div>
    </Modal>
  );
};

/**
 * RESULTS610 Event Tracking History (legacy results610EventTrackHist.jsp, docs/legacy/screens.md
 * "E610"): the opening's (type O) or standards regime's (type S) events.
 * R88: Modernized to title `History`, breadcrumb, 6-field Opening summary card, `Total events: {n}`,
 * client-side column sorting (default newest first), `—` empty cells, and FDS pagination
 * `[10, 20, 50, 100]` (default 10). Event links (RESULTS314 / RESULTS615) and 50-char description
 * truncation + Comments modal preserve legacy behaviour.
 */
const EventHistoryScreen: FC<{ owner: EventOwner }> = ({ owner }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const loadKey = owner.type === 'O' ? `O|${owner.openingId}` : `S|${owner.standardsId}`;
  const [result, setResult] = useState<{
    key: string;
    history: EventHistory | null;
    failure: Error | null;
  } | null>(null);
  const [viewState, setViewState] = useState<{
    key: string;
    page: number;
    pageSize: number;
    sortKey: SortKey;
    sortDir: SortDir;
    /** False until the user clicks a header, so initial load keeps exact backend order. */
    sortedByUser: boolean;
  }>({
    key: loadKey,
    page: 0,
    pageSize: DEFAULT_PAGE_SIZE,
    sortKey: DEFAULT_SORT_KEY,
    sortDir: DEFAULT_SORT_DIR,
    sortedByUser: false,
  });
  const [popup, setPopup] = useState<EventHistoryRow | null>(null);

  useEffect(() => {
    let live = true;
    getEventHistory(owner)
      .then((history) => {
        if (live) setResult({ key: loadKey, history, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            history: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [owner, loadKey]);

  const activeState =
    viewState.key === loadKey
      ? viewState
      : {
          key: loadKey,
          page: 0,
          pageSize: DEFAULT_PAGE_SIZE,
          sortKey: DEFAULT_SORT_KEY,
          sortDir: DEFAULT_SORT_DIR,
          sortedByUser: false,
        };

  const rows = result?.key === loadKey && result.history ? result.history.rows : [];
  const sortedRows = useMemo(() => {
    if (!activeState.sortedByUser) return rows;
    return rows
      .map((item, idx) => ({ item, idx }))
      .sort(
        (a, b) =>
          compareRows(a.item, b.item, activeState.sortKey, activeState.sortDir) || a.idx - b.idx,
      )
      .map((entry) => entry.item);
  }, [rows, activeState.sortedByUser, activeState.sortKey, activeState.sortDir]);

  if (result?.key !== loadKey) return <SkeletonText paragraph lineCount={6} />;
  if (result.failure || !result.history) {
    return (
      <section className="event-tracking">
        <RuleErrorNotification failure={result.failure} />
      </section>
    );
  }

  const { history } = result;
  const typeO = owner.type === 'O';
  const tableHeaders = typeO ? OPENING_HEADERS : STANDARDS_HEADERS;
  const totalPages = Math.max(Math.ceil(sortedRows.length / activeState.pageSize), 1);
  const page = Math.min(activeState.page, totalPages - 1);
  const shown = sortedRows.slice(page * activeState.pageSize, (page + 1) * activeState.pageSize);

  const handleSort = (key: SortKey) => {
    const nextDir: SortDir =
      activeState.sortKey === key && activeState.sortDir === 'ASC' ? 'DESC' : 'ASC';
    setViewState({
      ...activeState,
      key: loadKey,
      page: 0,
      sortKey: key,
      sortDir: nextDir,
      sortedByUser: true,
    });
  };

  const eventLink = (r: EventHistoryRow) => {
    if (r.stockingEventHistoryId != null && owner.type === 'O') {
      const sehId = r.stockingEventHistoryId;
      const enabled = can(A610_DETAILS_314) && can(A314);
      return (
        <Link
          href="#"
          disabled={!enabled}
          onClick={(e) => {
            e.preventDefault();
            if (enabled)
              navigate(`${openingPath(owner.openingId, 'stocking-standards')}/history/${sehId}`);
          }}
        >
          {r.event}
        </Link>
      );
    }
    const eventId = r.auditEventId;
    const enabled = eventId != null && can(A610_DETAILS) && can(A615);
    return (
      <Link
        href="#"
        disabled={!enabled}
        onClick={(e) => {
          e.preventDefault();
          if (enabled) navigate(detailPath(owner, eventId));
        }}
      >
        {r.event}
      </Link>
    );
  };

  return (
    <div className="event-tracking">
      <EventHeader opening={history.opening} standards={history.standards} variant="summary" />
      {sortedRows.length === 0 ? (
        // Legacy `results.web.error.usr.noRecord` ("No records found.").
        <NoRecords
          body={
            typeO
              ? 'No events have been recorded for this opening.'
              : 'No events have been recorded for this standards regime.'
          }
        />
      ) : (
        <div className="results-search__results-fullbleed event-tracking__results">
          <div className="results-search__results">
            <div className="results-search__results-header">
              <span className="results-search__results-count">
                Total events: {sortedRows.length.toLocaleString()}
              </span>
            </div>
            <div className="results-search__table-container">
              <div className="results-search__table results-search__table--opening">
                {(() => {
                  const rowEntries = shown.map((r, i) => ({
                    id: `${r.auditEventId ?? ''}-${r.stockingEventHistoryId ?? ''}-${i}`,
                    data: r,
                  }));
                  const rowById = new Map(rowEntries.map((entry) => [entry.id, entry.data]));
                  return (
                    <DataTable
                      rows={rowEntries.map((entry) => ({ id: entry.id, ...entry.data }))}
                      headers={tableHeaders}
                    >
                      {({ rows: dtRows, headers, getTableProps, getHeaderProps, getRowProps }) => (
                        <TableContainer>
                          <Table {...getTableProps()} size="md" isSortable aria-label="Events">
                            <TableHead>
                              <TableRow>
                                {headers.map((h) => {
                                  const sortKey = h.key as SortKey;
                                  const isActive = sortKey === activeState.sortKey;
                                  const { key, ...headerProps } = getHeaderProps({
                                    header: h,
                                    isSortable: true,
                                  });
                                  return (
                                    <TableHeader
                                      key={key}
                                      {...headerProps}
                                      isSortable
                                      isSortHeader={isActive}
                                      sortDirection={isActive ? activeState.sortDir : 'NONE'}
                                      onClick={() => handleSort(sortKey)}
                                      ref={(node: HTMLTableCellElement | null) => {
                                        if (node && !isActive) node.removeAttribute('aria-sort');
                                      }}
                                    >
                                      {h.header}
                                    </TableHeader>
                                  );
                                })}
                              </TableRow>
                            </TableHead>
                            <TableBody>
                              {dtRows.map((dtRow) => {
                                const r = rowById.get(dtRow.id);
                                if (!r) return null;
                                const { key: rowKey, ...rowProps } = getRowProps({ row: dtRow });
                                return (
                                  <TableRow key={rowKey} {...rowProps}>
                                    {typeO && (
                                      <TableCell>{textOrEmpty(r.amendmentNumber)}</TableCell>
                                    )}
                                    <TableCell>{textOrEmpty(r.eventDateTime)}</TableCell>
                                    <TableCell>{textOrEmpty(r.userName)}</TableCell>
                                    <TableCell>
                                      {r.event.trim() !== '' ? eventLink(r) : <EmptyCell />}
                                    </TableCell>
                                    <TableCell>
                                      {r.descriptionTruncated ? (
                                        <>
                                          {r.description}...{' '}
                                          <Link
                                            href="#"
                                            disabled={!can(A610_DESCRIPTION)}
                                            onClick={(e) => {
                                              e.preventDefault();
                                              if (can(A610_DESCRIPTION)) setPopup(r);
                                            }}
                                          >
                                            Comments
                                          </Link>
                                        </>
                                      ) : (
                                        textOrEmpty(r.description)
                                      )}
                                    </TableCell>
                                    <TableCell>{textOrEmpty(r.xmlFileName)}</TableCell>
                                    <TableCell>{textOrEmpty(r.emailSentInd)}</TableCell>
                                    <TableCell>{textOrEmpty(r.sentTo)}</TableCell>
                                  </TableRow>
                                );
                              })}
                            </TableBody>
                          </Table>
                        </TableContainer>
                      )}
                    </DataTable>
                  );
                })()}
              </div>
            </div>
            <HistoryPagination
              page={page + 1}
              pageSize={activeState.pageSize}
              totalItems={sortedRows.length}
              onPageChange={(nextOneBased) =>
                setViewState({ ...activeState, key: loadKey, page: nextOneBased - 1 })
              }
              onPageSizeChange={(nextSize) =>
                setViewState({ ...activeState, key: loadKey, page: 0, pageSize: nextSize })
              }
            />
          </div>
        </div>
      )}
      <DescriptionModal owner={owner} row={popup} onClose={() => setPopup(null)} />
    </div>
  );
};

export default EventHistoryScreen;
