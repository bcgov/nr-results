import {
  Button,
  InlineNotification,
  SkeletonText,
  Tab,
  TabList,
  Tabs,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import ScreenUnavailable from '@/components/ScreenUnavailable';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { downloadAttachment, type RegimeSpecies } from '@/pages/inbox/standards/standardsApi';
import PageLayout from '@/pages/PageLayout';
import { triggerBrowserDownload } from '@/utils/download';

import { A205, copyFromReview, getReview, saveReviewDates, type Std205Review } from './std505Api';
import { tabEnabled } from './std505Model';
import { LAYER_TABS, TITLE_205, backPath } from './std505Texts';
import type { Std505NavState } from './StandardsEditorScreen';
import './standards505.scss';

/** A bad URL id: shown as an error snackbar (a stable value, so it is raised once). */

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

const Field: FC<{ label: string; children: ReactNode }> = ({ label, children }) => (
  <ReadOnlyField label={label} compact>
    {children}
  </ReadOnlyField>
);

const Species: FC<{ title: string; rows: RegimeSpecies[] }> = ({ title, rows }) =>
  rows.length === 0 ? (
    <NoRecords
      compact
      title={`No ${title.toLowerCase()}`}
      body={`No ${title.toLowerCase()} are listed for this layer.`}
    />
  ) : (
    <Table size="sm" aria-label={title}>
      <TableHead>
        <TableRow>
          <TableHeader>{title}</TableHeader>
          <TableHeader>Min Height</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {rows.map((s) => (
          <TableRow key={s.silvTreeSpeciesCode}>
            <TableCell>{s.speciesDescription}</TableCell>
            <TableCell>{s.minHeight}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );

/**
 * RESULTS205 Standards Proposal entered from RESULTS501 Details (a regime with an FSP, or not in Draft;
 * docs/legacy/screens.md "RESULTS205 Standards Proposal"): the read-only regime with Add New, Edit (sysadmin,
 * to RESULTS505), Copy (the copy opens on RESULTS505) and Save of the editable Effective / Expiry dates.
 */
const StandardsReviewScreen: FC<{ regimeId: number }> = ({ regimeId }) => {
  const navigate = useNavigate();
  const location = useLocation();
  const nav = (location.state as Std505NavState | null) ?? {};
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const [screen, setScreen] = useState<Std205Review | null>(null);
  const [dates, setDates] = useState({ effectiveDate: '', expiryDate: '' });
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const show = (s: Std205Review) => {
    setScreen(s);
    setDates({
      effectiveDate: s.regime.header.effectiveDate,
      expiryDate: s.regime.header.expiryDate,
    });
  };

  const load = useCallback(
    (layer?: string, keepDates = false) => {
      setBusy(true);
      getReview(regimeId, layer)
        .then((s) => {
          if (keepDates) setScreen(s);
          else show(s);
          setFailure(null);
        })
        .catch((e: unknown) => setFailure(toError(e)))
        .finally(() => setBusy(false));
    },
    [regimeId],
  );

  useEffect(() => {
    if (Number.isFinite(regimeId)) load();
  }, [regimeId, load]);

  const h = screen?.regime.header;
  useDirtyForm(
    'std205-dates',
    !!h && (dates.effectiveDate !== h.effectiveDate || dates.expiryDate !== h.expiryDate),
  );

  const back = () =>
    confirmDiscard(() => navigate(backPath(nav.from, null), { state: { from: nav.from } }));

  if (!Number.isFinite(regimeId)) {
    return <ScreenUnavailable title="Standards not found" message="No standards id." />;
  }
  if (!screen || !h) {
    return (
      <PageLayout title={TITLE_205}>
        <div className="std505">
          <RuleErrorNotification failure={failure} />
          {!failure && <SkeletonText paragraph lineCount={6} />}
          <div className="results-form-actions">
            <Button kind="secondary" onClick={back}>
              Back
            </Button>
          </div>
        </div>
      </PageLayout>
    );
  }

  const { regime, buttons } = screen;
  const layer = regime.layer;
  const selectedIndex = Math.max(
    0,
    LAYER_TABS.findIndex((t) => t.code === regime.layerSelected),
  );

  const save = async () => {
    setBusy(true);
    setMessages([]);
    try {
      const r = await saveReviewDates(regimeId, { ...dates, revisionCount: h.revisionCount });
      show(r.screen);
      setMessages(r.messages);
      setFailure(null);
    } catch (e) {
      setFailure(toError(e));
    } finally {
      setBusy(false);
    }
  };

  const copy = async () => {
    setBusy(true);
    try {
      const r = await copyFromReview(regimeId);
      navigate(`/standards/${r.standardsRegimeId}`, {
        state: { from: 'review', messages: r.messages },
      });
    } catch (e) {
      setFailure(toError(e));
      setBusy(false);
    }
  };

  return (
    <PageLayout
      title={TITLE_205}
      actions={
        <>
          <Button kind="secondary" onClick={back}>
            Back
          </Button>
          {buttons.addNew && (
            <Button
              kind="tertiary"
              onClick={() =>
                confirmDiscard(() => navigate('/standards/new', { state: { from: nav.from } }))
              }
            >
              Add New
            </Button>
          )}
          {can(`${A205}/Edit`) && (
            <Button
              kind="tertiary"
              disabled={!buttons.editEnabled}
              onClick={() =>
                confirmDiscard(() =>
                  navigate(`/standards/${regimeId}`, { state: { from: 'review' } }),
                )
              }
            >
              Edit
            </Button>
          )}
        </>
      }
    >
      <div className="std505">
        {messages.length > 0 && (
          <InlineNotification kind="success" lowContrast title={messages.join(' ')} />
        )}
        <RuleErrorNotification failure={failure} />

        <div className="results-form-grid">
          <Field label="Standards ID">{h.standardsRegimeId}</Field>
          <Field label="FSP ID">{regime.fspLinks.map((l) => l.fspId).join(',')}</Field>
          <Field label="Name">{h.standardsRegimeName}</Field>
          <Field label="Ministry Default Standard">
            {h.mofDefaultStandardInd === 'Y' ? 'Yes' : 'No'}
          </Field>
          <Field label="Objective">{h.standardsObjective}</Field>
          <Field label="Regulation">
            {h.regulationCode && `${h.regulationCode} - ${h.regulationDescription}`}
          </Field>
          <Field label="Geographic">{h.geographicDescription}</Field>
          <Field label="Status">
            {h.standardsRegimeStatusCode} - {h.statusDescription}
          </Field>
          <Field label="Submitted By User">{h.submittedByUserId}</Field>
          <Field label="Regen Delay / Early / Late">
            {[h.regenDelayOffsetYrs, h.freeGrowingEarlyOffsetYrs, h.freeGrowingLateOffsetYrs].join(
              ' / ',
            )}
          </Field>
          <Field label="No Regen Early / Late">
            {[h.noRegenEarlyOffsetYrs, h.noRegenLateOffsetYrs].join(' / ')}
          </Field>
          <Field label="Additional Standards">{h.additionalStandards}</Field>
          <Field label="Org Unit(s)">{regime.orgUnits.map((o) => o.orgUnitName).join(', ')}</Field>
          <Field label="Client(s)">{regime.clients.map((c) => c.clientName).join(', ')}</Field>
        </div>

        {regime.attachments.length === 0 ? (
          <NoRecords
            compact
            title="No attachments"
            body="No files are attached to this standards regime."
          />
        ) : (
          <Table size="sm" aria-label="Attachments">
            <TableHead>
              <TableRow>
                <TableHeader>Description</TableHeader>
                <TableHeader>File Name</TableHeader>
                <TableHeader>File Size</TableHeader>
                <TableHeader />
              </TableRow>
            </TableHead>
            <TableBody>
              {regime.attachments.map((a) => (
                <TableRow key={a.standardsRegimeAttachId}>
                  <TableCell>{a.attachmentDescription}</TableCell>
                  <TableCell>{a.attachmentName}</TableCell>
                  <TableCell>{a.fileSize} KB</TableCell>
                  <TableCell>
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => {
                        downloadAttachment(regimeId, a.standardsRegimeAttachId)
                          .then((b) => triggerBrowserDownload(b, a.attachmentName))
                          .catch((e: unknown) => setFailure(toError(e)));
                      }}
                    >
                      View
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}

        {regime.bgcZones.length === 0 ? (
          <NoRecords
            compact
            title="No BGC site series"
            body="No BGC site series are listed for this standards regime."
          />
        ) : (
          <Table size="sm" aria-label="BGC">
            <TableHead>
              <TableRow>
                {[
                  'BGC Zone',
                  'BGC Subzone',
                  'Variant',
                  'Phase',
                  'Site Series',
                  'Site Phase',
                  'Seral',
                ].map((c) => (
                  <TableHeader key={c}>{c}</TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {regime.bgcZones.map((b) => (
                <TableRow key={b.standardRegimeSiteSeriesId}>
                  <TableCell>{b.bgcZoneCode}</TableCell>
                  <TableCell>{b.bgcSubzoneCode}</TableCell>
                  <TableCell>{b.bgcVariant}</TableCell>
                  <TableCell>{b.bgcPhase}</TableCell>
                  <TableCell>{b.becSiteSeriesCd}</TableCell>
                  <TableCell>{b.becSiteSeriesPhaseCd}</TableCell>
                  <TableCell>{b.becSeral}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}

        <Tabs
          selectedIndex={selectedIndex}
          onChange={({ selectedIndex: i }) => {
            const t = LAYER_TABS[i];
            if (t && t.code !== regime.layerSelected) load(t.code, true);
          }}
        >
          <TabList aria-label="Layers">
            {LAYER_TABS.map((t) => (
              <Tab key={t.code} disabled={busy || !tabEnabled(regime, t.code)}>
                {t.label}
              </Tab>
            ))}
          </TabList>
        </Tabs>
        <div className="results-form-grid">
          <Field label="Target">{layer.targetStocking}</Field>
          <Field label="Min Horiz (m)">{layer.minHorizontalDistance}</Field>
          <Field label="Min Pref">{layer.minPrefStockingStandard}</Field>
          <Field label="Min">{layer.minStockingStandard}</Field>
          <Field label="Residual Basal Area (m2ha)">{layer.residualBasalArea}</Field>
          <Field label="Post Spacing Density Min / Max (st/ha)">
            {[layer.minPostSpacing, layer.maxPostSpacing].join(' / ')}
          </Field>
          <Field label="Max Coniferous (st/ha)">{layer.maxConifer}</Field>
          <Field label="Height Relative to Comp(cm/%)">
            {layer.hghtRelativeToComp} {layer.treeSizeUnitCode}
          </Field>
        </div>
        <div className="std505__species">
          <Species title="Preferred Species" rows={regime.preferred} />
          <Species title="Acceptable Species" rows={regime.acceptable} />
        </div>

        <div className="results-form-grid">
          <TextInput
            id="std205-effective"
            labelText="Effective (YYYY-MM-DD)"
            value={dates.effectiveDate}
            maxLength={10}
            invalid={!!fieldError(failure, 'effectiveDate')}
            invalidText={fieldError(failure, 'effectiveDate')}
            onChange={(e) => setDates({ ...dates, effectiveDate: e.target.value })}
          />
          <TextInput
            id="std205-expiry"
            labelText="Expiry (YYYY-MM-DD)"
            value={dates.expiryDate}
            maxLength={10}
            invalid={!!fieldError(failure, 'expiryDate')}
            invalidText={fieldError(failure, 'expiryDate')}
            onChange={(e) => setDates({ ...dates, expiryDate: e.target.value })}
          />
        </div>
        <Field label="Reject Note">{h.rejectNote}</Field>

        <div className="results-form-actions">
          <Button
            kind="tertiary"
            disabled={busy || !buttons.copyEnabled}
            onClick={() => confirmDiscard(() => void copy())}
          >
            Copy
          </Button>
          <Button disabled={busy || !buttons.saveEnabled} onClick={() => void save()}>
            Save
          </Button>
        </div>
      </div>
    </PageLayout>
  );
};

export default StandardsReviewScreen;
