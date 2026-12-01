import {
  Button,
  InlineNotification,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import { use, useEffect, useState, type FC, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import { Modal } from '@/components/Modal';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { NotificationContext } from '@/context/notification/NotificationContext';
import { useOpening } from '@/context/opening/useOpening';
import { env } from '@/env';

import AdditionalStandardsModal from './AdditionalStandardsModal';
import {
  checkChangeMode,
  createAmendment,
  getStockingStandards,
  getSuLayers,
  submitAmendment,
  type ChangeMode,
  type Ssu310Layer,
  type Ssu310Screen,
  type Ssu310Unit,
} from './stockingApi';
import {
  A310_AMENDMENT_REQUEST,
  A310_SEE_COMMENTS,
  A313,
  FSP_LINK_ACTION,
  amendmentPath,
  buttonStates,
  commentIsLink,
  commentsPath,
  editPath,
  initialIndex,
  showAmendmentProposed,
} from './stockingButtons';
import './StockingStandards.scss';

/** `results.web.error.usr.noRecord`. */
/** `sil.web.usr.database.recordSet.modified.no.params`: the pager pointed past the (shorter) list. */
export const RECORD_SET_MODIFIED = 'Data has modified, please reload data before making changes.';

/** confirm310AmendmentNoApproval.htm / confirm310AmendmentWithApproval.htm (same text). */
export const AMENDMENT_ATTESTATION = [
  'I wish to change information in a RESULTS opening record. These updates will conform:',
  'for silviculture prescriptions and site plans previously approved under the Forest Practices Code of British Columbia Act, to the requirements of the Forest Practices Code of British Columbia Act section 42.1 and Operational and Site Planning Regulation sections 7.1 and 7.3; and/or the Forest and Range Practices Act sections 189, 191, 192, and/or 197; or,',
  'for site plans developed under the Forest and Range Practices Act, to the requirements of the Forest and Range Practices Act sections 5, 8, 16 and 20, and Forest Planning and Practices Regulation sections 22.1, 29, and 30.',
  'Where discrepancies are identified between RESULTS data and an approved paper document, the approved paper document will be deemed to be the official document.',
  'I attest that the changes I am about to make were prepared by a qualified professional who is fully conversant with the legislative requirements for making amendments, and wish to proceed.',
];

/** confirm310SubmitAmendment.htm. */
export const SUBMIT_ATTESTATION =
  'I hereby confirm that I have the appropriate professional certification and authorization of the agreement holder or the person holding the silviculture obligations for this block to make the following stocking standards amendment proposal.';

/** The 311 mode buttons in legacy order, with their labels. */
const MODE_BUTTONS: readonly { mode: ChangeMode; label: string }[] = [
  { mode: 'variation', label: 'Approved Variation' },
  { mode: 'siteplan', label: 'Site Plan Amendment' },
  { mode: 'correction', label: 'Correction' },
  { mode: 'minor', label: 'Minor Amendment' },
];

type Pending = { kind: 'mode'; mode: ChangeMode } | { kind: 'amendment' } | { kind: 'submit' };

const Field: FC<{ label: string; children: ReactNode; testId?: string }> = ({
  label,
  children,
  testId,
}) => (
  <ReadOnlyField label={label} compact data-testid={testId}>
    {children}
  </ReadOnlyField>
);

/** "FSP ID:" (FSPLinks.getFsp_Ids_As_Links): one link per id to the FSP Tracking System. */
const FspLinks: FC<{ unit: Ssu310Unit; linked: boolean }> = ({ unit, linked }) => {
  const base = env.VITE_FSPTS_URL;
  return (
    <>
      {unit.fspLinks
        .map((l, slot) => ({ ...l, slot }))
        .map((l) => (
          <span key={l.slot}>
            {l.slot > 0 && ','}
            {linked && base ? (
              <a
                href={`${base}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
                target="_blank"
                rel="noreferrer"
              >
                {l.fspId}
              </a>
            ) : (
              l.fspId
            )}
          </span>
        ))}
    </>
  );
};

/** The obligation radio images of legacy (radio_selected.gif / radio_unselected.gif). */
const Radio: FC<{ on: boolean; label: string }> = ({ on, label }) => (
  <span role="img" aria-label={`${label}: ${on ? 'selected' : 'not selected'}`}>
    {on ? '◉' : '○'}
  </span>
);

/** Legacy pg:vcrNavigator: "n of m" with |< < > >|, one SU per page. */
const Vcr: FC<{ index: number; count: number; onMove: (i: number) => void }> = ({
  index,
  count,
  onMove,
}) => (
  <nav className="stocking-standards__pager" aria-label="Standards units">
    <span data-testid="pager-position">
      {count === 0 ? 0 : index + 1} of {count}
    </span>
    <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => onMove(0)}>
      |&lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => onMove(index - 1)}>
      &lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index >= count - 1} onClick={() => onMove(index + 1)}>
      &gt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index >= count - 1} onClick={() => onMove(count - 1)}>
      &gt;|
    </Button>
  </nav>
);

/**
 * RESULTS310 Stocking Standards (legacy results310StockingStds.jsp, docs/legacy/screens.md "S310"):
 * read-only, one SU per page with the VCR pager, its layers, and the buttons that open RESULTS311
 * (Approved Variation / Site Plan Amendment / Correction / Minor Amendment), RESULTS312
 * (Amendment), Submit Amendment, the SU comments (RESULTS131), SU History (RESULTS313) and the
 * RESULTS506 Additional Standards popup.
 */
const StockingStandardsScreen: FC = () => {
  const { openingId, tombstone, saveEnabled, keyCheck, reload } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const notifier = use(NotificationContext);
  const loadedId = tombstone?.keys.openingId;

  // Every load (entry, Go, pager move, after a write) re-reads the list, as legacy handleGet did.
  const [tick, setTick] = useState(0);
  const openingKey = `${openingId ?? ''}|${loadedId ?? ''}`;
  const loadKey = `${openingKey}|${tick}`;
  const [result, setResult] = useState<{
    key: string;
    data: Ssu310Screen | null;
    failure: Error | null;
  } | null>(null);
  /** The pager offset asked for (null: from the URL on entry); `paged` when a VCR move asked. */
  const [pos, setPos] = useState<{ key: string; index: number | null; paged: boolean }>({
    key: '',
    index: null,
    paged: false,
  });
  const [layers, setLayers] = useState<{
    key: string;
    rows: Ssu310Layer[] | null;
    failure: Error | null;
  }>({ key: '', rows: null, failure: null });
  // A screen that navigates back here (e.g. 312 Discard) may pass a success message.
  const location = useLocation();
  const backMessage = (location.state as { message?: unknown } | null)?.message;
  const [flash, setFlash] = useState<{ messages: string[]; failure: Error | null }>(() => ({
    messages: typeof backMessage === 'string' ? [backMessage] : [],
    failure: null,
  }));
  const [pending, setPending] = useState<Pending | null>(null);
  const [busy, setBusy] = useState(false);
  const [showAdditional, setShowAdditional] = useState(false);

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    getStockingStandards(openingId)
      .then((data) => {
        if (live) setResult({ key: loadKey, data, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [openingId, loadKey]);

  const loading = openingId != null && result?.key !== loadKey;
  const data = loading ? null : (result?.data ?? null);
  const failure = loading ? null : (result?.failure ?? null);
  const units = data?.units ?? [];

  // Legacy: an offset past the end resets to the first SU with "Data has modified..." (paging only).
  const asked = pos.key === openingKey ? pos : { index: null, paged: false };
  let index = asked.index ?? initialIndex(units, params.get('suId'), params.get('su'));
  const pastEnd = units.length > 0 && index > units.length - 1;
  if (pastEnd || index < 0) index = 0;
  const unit = units[index] ?? null;

  const layerKey = `${loadKey}|${unit?.stockingStandardUnitId ?? ''}`;
  useEffect(() => {
    if (openingId == null || !unit) return;
    let live = true;
    getSuLayers(openingId, unit.stockingStandardUnitId)
      .then((rows) => {
        if (live) setLayers({ key: layerKey, rows, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setLayers({
            key: layerKey,
            rows: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [openingId, unit, layerKey]);

  // "Data has modified..." is an error snackbar (inline only without a NotificationProvider).
  const recordSetModified = pastEnd && asked.paged;
  useEffect(() => {
    if (!notifier || !recordSetModified) return;
    const handle = notifier.display({ kind: 'error', title: RECORD_SET_MODIFIED, timeout: 0 });
    return () => notifier.clear(handle);
  }, [notifier, recordSetModified]);

  if (loading) return <SkeletonText paragraph lineCount={8} />;
  if (failure) return <RuleErrorNotification failure={failure} />;
  if (!data || openingId == null) return null;

  const tab = `/openings/${openingId}/stocking-standards`;
  const layerRows = layers.key === layerKey ? (layers.rows ?? []) : [];
  const status = data.openingStatusCode;
  const states = buttonStates({
    status,
    unit,
    spatialRequired: data.spatialRequiredInd === 'Y',
    saveEnabled,
  });

  const move = (i: number) => {
    setFlash({ messages: [], failure: null });
    setPos({ key: openingKey, index: i, paged: true });
    setTick((t) => t + 1);
  };

  const fail = (e: unknown) =>
    setFlash({ messages: [], failure: e instanceof Error ? e : new Error(String(e)) });

  /** Accept on a confirm popup (or the Amendment of a non-APP opening, which had none). */
  const run = async (p: Pending) => {
    setPending(null);
    setBusy(true);
    setFlash({ messages: [], failure: null });
    try {
      if (p.kind === 'mode') {
        await checkChangeMode(openingId, p.mode);
        navigate(`${tab}/${editPath(p.mode, unit)}`);
      } else if (p.kind === 'amendment') {
        const r = await createAmendment(openingId, keyCheck());
        r.messages.forEach((m) =>
          notifier?.display({ kind: 'success', title: m.text, timeout: 5000 }),
        );
        if (r.written) await reload();
        navigate(`${tab}/${amendmentPath(unit)}`);
      } else {
        const r = await submitAmendment(openingId, keyCheck(), data.openingRevisionCount);
        await reload();
        setFlash({ messages: r.messages.map((m) => m.text), failure: null });
        setTick((t) => t + 1);
      }
    } catch (e) {
      fail(e);
      // Legacy re-read the screen after a refused mode button.
      if (p.kind === 'mode') setTick((t) => t + 1);
    } finally {
      setBusy(false);
    }
  };

  const onAmendment = () => {
    // confirmAmendment(): the attestation popup only for an APP opening.
    if (status === 'APP') setPending({ kind: 'amendment' });
    else void run({ kind: 'amendment' });
  };

  return (
    <section className="results-section stocking-standards">
      <div className="results-section__header">
        <h2 className="results-section__title">Stocking Standards</h2>
        <div className="results-section__actions">
          {showAmendmentProposed(status) && can(A310_AMENDMENT_REQUEST) && (
            <Link to={`${tab}/${amendmentPath(unit)}`}>Amendment Proposed</Link>
          )}
          {can(A313) && <Link to={`${tab}/history`}>SU History</Link>}
          <Vcr index={index} count={units.length} onMove={move} />
        </div>
      </div>

      {recordSetModified && !notifier && (
        <InlineNotification kind="error" lowContrast hideCloseButton title={RECORD_SET_MODIFIED} />
      )}
      {data && units.length === 0 && (
        <NoRecords body="No standards units have been recorded for this opening." />
      )}
      {flash.messages.map((m) => (
        <InlineNotification key={m} kind="success" lowContrast hideCloseButton title={m} />
      ))}
      <RuleErrorNotification failure={flash.failure} />

      <div className="results-form-grid" role="group" aria-label="Standards unit">
        <Field label="SU" testId="su">
          {unit?.standardsUnitId}
        </Field>
        <Field label="Net Area To Be Reforested (ha)" testId="nar">
          {unit?.netArea}
        </Field>
        <Field label="Max Soil Disturbance" testId="max-soil">
          {unit?.maxAllowSoilDistPct ? `${unit.maxAllowSoilDistPct}%` : ''}
        </Field>
        <Field label="Comment" testId="comment">
          {unit && commentIsLink(unit, status) && can(A310_SEE_COMMENTS) ? (
            <Link to={`${tab}/${commentsPath(unit)}`}>{unit.commentYn}</Link>
          ) : (
            unit?.commentYn
          )}
        </Field>
        <Field label="Attachment" testId="attachment">
          {/* Legacy linked 'Y' to the regime in RESULTS205 (not yet ported). */}
          {unit?.attachmentsYn}
        </Field>
        <Field label="Amendment #" testId="amendment-number">
          {unit?.openingAmendmentNumber}
        </Field>
      </div>

      <Table size="sm" className="stocking-standards__bec" aria-label="BEC">
        <TableHead>
          <TableRow>
            <TableHeader>BGC Zone</TableHeader>
            <TableHeader>BGC Subzone</TableHeader>
            <TableHeader>Variant</TableHeader>
            <TableHeader>Phase</TableHeader>
            <TableHeader>Site Series</TableHeader>
            <TableHeader>Site Phase</TableHeader>
            <TableHeader>Seral</TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          <TableRow>
            <TableCell>{unit?.bgcZoneCode}</TableCell>
            <TableCell>{unit?.bgcSubzoneCode}</TableCell>
            <TableCell>{unit?.bgcVariant}</TableCell>
            <TableCell>{unit?.bgcPhase}</TableCell>
            <TableCell>{unit?.becSiteSeries}</TableCell>
            <TableCell>{unit?.becSiteType}</TableCell>
            <TableCell>{unit?.becSeral}</TableCell>
          </TableRow>
        </TableBody>
      </Table>

      <section className="results-section" aria-label="Standards Regime">
        <h3 className="results-section__subtitle">Standards Regime</h3>
        <div className="results-form-grid">
          <Field label="Standards ID" testId="regime-id">
            {unit?.standardsRegimeId}
          </Field>
          <Field label="Standards Name">{unit?.standardsRegimeName}</Field>
          <Field label="Expiry Date">{unit?.expiryDate}</Field>
          <Field label="FSP ID" testId="fsp">
            {unit && <FspLinks unit={unit} linked={can(FSP_LINK_ACTION)} />}
          </Field>
        </div>
      </section>

      <Table size="sm" className="stocking-standards__obligations" aria-label="Obligations">
        <TableHead>
          <TableRow>
            <TableHeader />
            <TableHeader />
            <TableHeader>Regen</TableHeader>
            <TableHeader colSpan={2}>Free Growing</TableHeader>
          </TableRow>
          <TableRow>
            <TableHeader />
            <TableHeader />
            <TableHeader>Delay</TableHeader>
            <TableHeader>Early</TableHeader>
            <TableHeader>Late</TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          <TableRow>
            <TableCell className="stocking-standards__row-label">Regen Obligations</TableCell>
            <TableCell>
              <Radio on={unit?.regenObligationInd === 'Y'} label="Regen Obligation" />
            </TableCell>
            <TableCell data-testid="regen-delay">{unit?.regenDelayOffsetYrs}</TableCell>
            <TableCell>{unit?.freeGrowingEarlyOffsetYrs}</TableCell>
            <TableCell>{unit?.freeGrowingLateOffsetYrs}</TableCell>
          </TableRow>
          <TableRow>
            <TableCell className="stocking-standards__row-label">No Regen Obligations</TableCell>
            <TableCell>
              <Radio on={unit?.regenObligationInd !== 'Y'} label="No Regen Obligation" />
            </TableCell>
            <TableCell />
            <TableCell>{unit?.noRegenEarlyOffsetYrs}</TableCell>
            <TableCell>{unit?.noRegenLateOffsetYrs}</TableCell>
          </TableRow>
          <TableRow>
            <TableCell className="stocking-standards__row-label">Additional Standards</TableCell>
            <TableCell colSpan={4} data-testid="additional-yn">
              {unit?.additionalStandardsYn === 'Yes' ? (
                <Button kind="ghost" size="sm" onClick={() => setShowAdditional(true)}>
                  Yes
                </Button>
              ) : (
                unit?.additionalStandardsYn
              )}
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>

      {layerRows.length > 0 ? (
        <div className="stocking-standards__table-wrap">
          <Table size="sm" className="stocking-standards__layers" aria-label="Layers">
            <TableHead>
              <TableRow>
                <TableHeader />
                <TableHeader colSpan={2}>Species Ht(m)</TableHeader>
                <TableHeader colSpan={4}>Well Spaced Trees (st/ha)</TableHeader>
                <TableHeader />
                <TableHeader colSpan={2}>Post Spacing Density(st/ha)</TableHeader>
                <TableHeader colSpan={2} />
              </TableRow>
              <TableRow>
                <TableHeader>Layer</TableHeader>
                <TableHeader>Preferred</TableHeader>
                <TableHeader>Acceptable</TableHeader>
                <TableHeader>Target</TableHeader>
                <TableHeader>Min</TableHeader>
                <TableHeader>Min Pref</TableHeader>
                <TableHeader>Min Hz(m)</TableHeader>
                <TableHeader>Basal Area</TableHeader>
                <TableHeader>Min</TableHeader>
                <TableHeader>Max</TableHeader>
                <TableHeader>Max Conif (st/ha)</TableHeader>
                <TableHeader>Ht To Comp</TableHeader>
              </TableRow>
            </TableHead>
            <TableBody>
              {layerRows.map((l) => (
                <TableRow key={l.layer}>
                  <TableCell>{l.layer === 'I - Inventory Layer' ? '' : l.layer}</TableCell>
                  <TableCell>{l.preferredSpecies}</TableCell>
                  <TableCell>{l.acceptableSpecies}</TableCell>
                  <TableCell className="num">{l.targetStocking}</TableCell>
                  <TableCell className="num">{l.minStockingStandard}</TableCell>
                  <TableCell className="num">{l.minPrefStockingStandard}</TableCell>
                  <TableCell className="num">{l.minHorizontalDistance}</TableCell>
                  <TableCell className="num">{l.residualBasalArea}</TableCell>
                  <TableCell className="num">{l.minPostSpacing}</TableCell>
                  <TableCell className="num">{l.maxPostSpacing}</TableCell>
                  <TableCell className="num">{l.maxConifer}</TableCell>
                  <TableCell className="num">{l.htToComp}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      ) : (
        layers.key === layerKey &&
        layers.rows != null && (
          <NoRecords compact body="This standards unit has no layers or species." />
        )
      )}
      {layers.key === layerKey && <RuleErrorNotification failure={layers.failure} />}

      <div className="results-form-actions">
        {MODE_BUTTONS.filter((b) => states[b.mode].shown).map((b) => (
          <Button
            key={b.mode}
            size="sm"
            kind="secondary"
            title="No Approval Required"
            disabled={busy || !states[b.mode].enabled}
            onClick={() => setPending({ kind: 'mode', mode: b.mode })}
          >
            {b.label}
          </Button>
        ))}
        <Button
          size="sm"
          kind="secondary"
          title="Approval Required"
          disabled={busy || !states.amendment.enabled}
          onClick={onAmendment}
        >
          Amendment
        </Button>
        {states.submit.shown && (
          <Button
            size="sm"
            kind="primary"
            disabled={busy || !states.submit.enabled}
            onClick={() => setPending({ kind: 'submit' })}
          >
            Submit Amendment
          </Button>
        )}
      </div>

      <Modal
        open={pending != null}
        size="md"
        modalHeading="Accept Confirmation"
        passiveModal
        className="results-dialog"
        preventCloseOnClickOutside
        onRequestClose={() => setPending(null)}
      >
        {pending?.kind === 'submit' ? (
          <p>{SUBMIT_ATTESTATION}</p>
        ) : (
          <div className="stocking-standards__attestation">
            {AMENDMENT_ATTESTATION.map((t) => (
              <p key={t}>{t}</p>
            ))}
          </div>
        )}
        <div className="results-dialog__actions">
          <Button kind="tertiary" onClick={() => setPending(null)}>
            Don't Accept
          </Button>
          <Button
            kind="primary"
            onClick={() => {
              if (pending) void run(pending);
            }}
          >
            Accept
          </Button>
        </div>
      </Modal>

      {unit && (
        <AdditionalStandardsModal
          open={showAdditional}
          text={unit.additionalStandards}
          onClose={() => setShowAdditional(false)}
        />
      )}
    </section>
  );
};

export default StockingStandardsScreen;
