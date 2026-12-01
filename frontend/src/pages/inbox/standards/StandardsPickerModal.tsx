import {
  Button,
  InlineNotification,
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

import { NoRecords } from '@/components/EmptyState/NoResults';
import { Modal } from '@/components/Modal';

import { getOpeningStandards, type Std206List } from './standardsApi';

/**
 * Props of the RESULTS206 Standards popup (legacy results206StandardsAction.do?noStack=true&openingId=<id>, opened
 * from the inbox "Standards ID (+)" link of a multi-SU opening; docs/legacy/screens.md "RESULTS206 Standards").
 *
 * - `open`: shows the modal; the rows are (re)loaded each time it opens.
 * - `openingId`: the opening whose SUs are listed (`null` while none is chosen: nothing is loaded).
 * - `onClose`: the legacy Close button (and the modal's X / Escape).
 * - `onSelect(regimeId)`: optional. When given, each Standards ID is a link that calls it with the regime id (the
 *   inbox opens /inbox/standards/:regimeId). Legacy only displayed the ids; without `onSelect` they are plain text.
 *
 * Needs the RESULTS206STANDARDSACTION grant (every main role; the backend enforces it).
 */
export interface StandardsPickerModalProps {
  open: boolean;
  openingId: number | null;
  onClose: () => void;
  onSelect?: (regimeId: number) => void;
}

/** RESULTS206 - Standards: the SUs of an opening and their standards regime ids. */
export const StandardsPickerModal: FC<StandardsPickerModalProps> = ({
  open,
  openingId,
  onClose,
  onSelect,
}) => {
  const [data, setData] = useState<Std206List | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!open || openingId === null) return;
    let live = true;
    setLoading(true);
    setError(null);
    setData(null);
    getOpeningStandards(openingId)
      .then((d) => live && setData(d))
      .catch((e: unknown) => live && setError(e instanceof Error ? e.message : String(e)))
      .finally(() => live && setLoading(false));
    return () => {
      live = false;
    };
  }, [open, openingId]);

  return (
    <Modal
      open={open}
      passiveModal
      size="sm"
      modalHeading="RESULTS206 - Standards"
      onRequestClose={onClose}
      className="results-dialog standards-picker"
    >
      <p className="standards-picker__opening">
        <strong>Opening ID:</strong> {openingId ?? ''}
      </p>
      {loading && <SkeletonText paragraph lineCount={3} />}
      {error && <InlineNotification kind="error" lowContrast hideCloseButton title={error} />}
      {data && data.rows.length === 0 && (
        <NoRecords compact body="This opening has no standards units." />
      )}
      {data && data.rows.length > 0 && (
        <Table size="sm" aria-label="Standards units">
          <TableHead>
            <TableRow>
              <TableHeader>SU</TableHeader>
              <TableHeader>Standards ID</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {data.rows.map((r) => (
              <TableRow key={r.standardsUnitId}>
                <TableCell>{r.standardsUnitId}</TableCell>
                <TableCell>
                  {r.standardsRegimeId !== null && onSelect ? (
                    <Link
                      href="#"
                      onClick={(e) => {
                        e.preventDefault();
                        onSelect(r.standardsRegimeId as number);
                      }}
                    >
                      {r.standardsRegimeId}
                    </Link>
                  ) : (
                    (r.standardsRegimeId ?? '')
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
      {/* docs/legacy/screens.md "RESULTS206 Standards (popup)": Buttons, Close. */}
      <div className="results-dialog__actions">
        <Button kind="primary" onClick={onClose}>
          Close
        </Button>
      </div>
    </Modal>
  );
};

export default StandardsPickerModal;
