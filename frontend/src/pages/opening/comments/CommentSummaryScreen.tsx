import {
  Button,
  Link,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import CommentHeaderView from './CommentHeaderView';
import { listPath, useCommentNav } from './commentNav';
import {
  A130_LIST,
  getCommentSummary,
  type CommentSummary,
  type CommentTypeIndicator,
} from './commentsApi';

/** Legacy layout: two comment types per row, each "Yes"/"No" link + description. */
function pairs(types: CommentTypeIndicator[]): CommentTypeIndicator[][] {
  const out: CommentTypeIndicator[][] = [];
  for (let i = 0; i < types.length; i += 2) out.push(types.slice(i, i + 2));
  return out;
}

const TypeCells: FC<{ t: CommentTypeIndicator; onOpen?: () => void }> = ({ t, onOpen }) => (
  <>
    <TableCell>
      {onOpen ? (
        <Link
          href="#"
          aria-label={`${t.description}: ${t.commentInd}`}
          onClick={(e) => {
            e.preventDefault();
            onOpen();
          }}
        >
          {t.commentInd}
        </Link>
      ) : (
        t.commentInd
      )}
    </TableCell>
    <TableCell>{t.description}</TableCell>
  </>
);

/**
 * RESULTS130 Comment Summary (legacy results130CommentSummary.jsp): every
 * opening comment type with whether the opening has comments of it; a type
 * opens RESULTS131 for source OPEN and that type.
 */
const CommentSummaryScreen: FC = () => {
  const nav = useCommentNav();
  const { openingId } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const [state, setState] = useState<{
    id: number;
    data: CommentSummary | null;
    failure: Error | null;
  } | null>(null);

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    getCommentSummary(openingId)
      .then((data) => live && setState({ id: openingId, data, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setState({
            id: openingId,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          }),
      );
    return () => {
      live = false;
    };
  }, [openingId]);

  const back = (
    <Button size="sm" kind="secondary" onClick={() => navigate(nav.exitTo)}>
      Back
    </Button>
  );

  if (state?.id !== openingId) return <SkeletonText paragraph lineCount={4} />;
  if (state.failure)
    return (
      <div className="results-comments">
        <RuleErrorNotification failure={state.failure} />
        {back}
      </div>
    );
  const data = state.data;
  if (!data) return null;
  const canOpen = can(A130_LIST);

  return (
    <section className="results-section results-comments">
      <div className="results-section__header">
        <h2 className="results-section__title">Comment Summary</h2>
        <div className="results-section__actions">{back}</div>
      </div>
      <CommentHeaderView header={data.header} />
      {data.types.length === 0 ? (
        <NoRecords body="No comments have been recorded yet." />
      ) : (
        <Table size="sm" className="results-comments__table">
          <TableHead>
            <TableRow>
              <TableHeader aria-label="Comments" />
              <TableHeader>Comment Type</TableHeader>
              <TableHeader aria-label="Comments" />
              <TableHeader>Comment Type</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {pairs(data.types).map((row) => (
              <TableRow key={row[0].type}>
                {row.map((t) => (
                  <TypeCells
                    key={t.type}
                    t={t}
                    onOpen={canOpen ? () => navigate(listPath(nav, t.type)) : undefined}
                  />
                ))}
                {row.length === 1 && <TableCell colSpan={2} />}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </section>
  );
};

export default CommentSummaryScreen;
