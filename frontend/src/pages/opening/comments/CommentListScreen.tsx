import {
  Button,
  InlineNotification,
  Pagination,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tile,
} from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import { extCodeDescription } from '@/services/codeLists';

import CommentHeaderView from './CommentHeaderView';
import { editorPath, useCommentNav, useCommentScope } from './commentNav';
import {
  A131_ADD,
  A131_DETAILS,
  A131_GO,
  listComments,
  newComment,
  type CommentListView,
} from './commentsApi';

const PAGE_SIZE = 10;

/**
 * RESULTS131 Comment List (legacy results131CommentList.jsp): the comments of
 * the owner, optionally of one type. Loads on entry with the type in the URL
 * (legacy bucket auto-refresh); Go reloads with the selected type; Add New
 * validates the type and opens a blank RESULTS132; Details opens a comment.
 */
const CommentListScreen: FC = () => {
  const nav = useCommentNav();
  const { openingId, canUpdate } = useCommentScope();
  const { can } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  const [params, setParams] = useSearchParams();
  const type = params.get('type') ?? '';
  const [selected, setSelected] = useState({ for: type, value: type });
  const selectedType = selected.for === type ? selected.value : type;
  const [result, setResult] = useState<{
    key: string;
    data: CommentListView | null;
    failure: Error | null;
  } | null>(null);
  const [actionFailure, setActionFailure] = useState<Error | null>(null);
  const [page, setPage] = useState({ key: '', page: 1 });
  const types = useCodeList('results.lookup.silvCommTypCodesFiltered', nav.owner.source);
  const message = (location.state as { message?: string } | null)?.message;

  const [tick, setTick] = useState(0);
  const loadKey = `${openingId ?? ''}|${type}|${tick}`;
  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    listComments(openingId, nav.owner, type || null)
      .then((data) => live && setResult({ key: loadKey, data, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setResult({
            key: loadKey,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          }),
      );
    return () => {
      live = false;
    };
  }, [openingId, nav.owner, type, loadKey]);

  const loading = result?.key !== loadKey;
  const data = loading ? null : (result?.data ?? null);
  const failure = actionFailure ?? (loading ? null : (result?.failure ?? null));

  const go = () => {
    setActionFailure(null);
    // Same criteria: run the search again.
    if (selectedType === type) setTick((t) => t + 1);
    else setParams(selectedType ? { type: selectedType } : {});
  };

  const addNew = async () => {
    if (openingId == null) return;
    setActionFailure(null);
    try {
      await newComment(openingId, nav.owner, selectedType || null);
      navigate(editorPath(nav, selectedType, 'new'));
    } catch (e) {
      setActionFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  // Legacy getSaveAllowed + verifySelection: not STOCKING, status not Retired/Amalgamate, the action.
  const addEnabled =
    can(A131_ADD) && canUpdate && selectedType !== 'STOCKING' && !(data?.statusLocked ?? true);

  const typeEntries = types.entries.filter((e) => !(nav.excludeMilestone && e.code === 'MILSTONE'));
  const rows = data?.rows ?? [];
  const currentPage = page.key === loadKey ? page.page : 1;
  const shown = rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);

  return (
    <section className="results-section results-comments">
      <div className="results-section__header">
        <h2 className="results-section__title">Comment List</h2>
        <div className="results-section__actions">
          {data && rows.length > 0 && (
            <span>
              <strong>{rows.length}</strong> rows returned
            </span>
          )}
          <Button
            size="sm"
            kind="secondary"
            onClick={() => navigate(nav.summary ? nav.base : nav.exitTo)}
          >
            Back
          </Button>
        </div>
      </div>
      {loading && !data ? (
        <SkeletonText paragraph lineCount={3} />
      ) : (
        data && (
          <CommentHeaderView
            header={data.header}
            source={nav.owner.source}
            activityTreatmentUnitId={nav.owner.activityTreatmentUnitId}
          />
        )
      )}
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}
      <RuleErrorNotification failure={failure} />
      <Tile className="results-criteria">
        <div className="results-form-grid">
          <ReadOnlyField label="Source">{nav.owner.source}</ReadOnlyField>
          <Select
            id="comment-type"
            labelText="Type"
            value={selectedType}
            invalid={!!fieldError(failure, 'type')}
            invalidText={fieldError(failure, 'type')}
            onChange={(e) => setSelected({ for: type, value: e.target.value })}
          >
            <SelectItem value="" text="" />
            {typeEntries.map((e) => (
              <SelectItem key={e.code} value={e.code} text={extCodeDescription(e)} />
            ))}
          </Select>
        </div>
        <div className="results-form-actions">
          <Button size="md" kind="secondary" disabled={!addEnabled} onClick={() => void addNew()}>
            Add New
          </Button>
          <Button size="md" kind="primary" disabled={!can(A131_GO)} onClick={go}>
            Go
          </Button>
        </div>
      </Tile>
      {data &&
        (rows.length === 0 ? (
          <NoRecords body="No comments have been recorded yet." />
        ) : (
          <>
            <Table size="sm" className="results-comments__table">
              <TableHead>
                <TableRow>
                  <TableHeader>Type</TableHeader>
                  <TableHeader>Date</TableHeader>
                  <TableHeader>Comment</TableHeader>
                  <TableHeader aria-label="Actions" />
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((r) => (
                  <TableRow key={r.commentId}>
                    <TableCell>{r.type}</TableCell>
                    <TableCell className="results-comments__date">{r.commentDate}</TableCell>
                    <TableCell className="results-comments__text">{r.commentText}</TableCell>
                    <TableCell>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!can(A131_DETAILS)}
                        onClick={() => navigate(editorPath(nav, r.type, r.commentId))}
                      >
                        Details
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            {rows.length > PAGE_SIZE && (
              <Pagination
                page={currentPage}
                pageSize={PAGE_SIZE}
                pageSizes={[PAGE_SIZE]}
                totalItems={rows.length}
                onChange={({ page: p }) => setPage({ key: loadKey, page: p })}
              />
            )}
          </>
        ))}
    </section>
  );
};

export default CommentListScreen;
