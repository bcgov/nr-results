import { Button, InlineNotification, SkeletonText } from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import ReadOnlyField from '@/components/ReadOnlyField';
import ScreenUnavailable from '@/components/ScreenUnavailable';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { env } from '@/env';
import PageLayout from '@/pages/PageLayout';
import { triggerBrowserDownload } from '@/utils/download';

import HeaderSection from './HeaderSection';
import {
  AttachmentsSection,
  BgcSection,
  LayerSection,
  SpeciesSection,
  type Act,
} from './Std505Sections';
import {
  convertLayers,
  copyLayers,
  copyRegime,
  deleteAttachment,
  deleteBgc,
  deleteLayer,
  deleteRegime,
  deleteSpecies,
  downloadAttachment,
  getNewRegime,
  getRegime,
  saveAttachment,
  saveBgc,
  saveLayer,
  saveRegime,
  saveSpecies,
  submitRegime,
  type Std505Result,
  type Std505Screen,
} from './std505Api';
import { headerRequest } from './std505Model';
import { DELETE_TEXT, TITLE_505, backPath, inUseText } from './std505Texts';
import './standards505.scss';

/** A bad URL id: shown as an error snackbar (a stable value, so it is raised once). */

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/** Navigation state: where the screen was entered from, and messages carried over a re-route. */
export interface Std505NavState {
  from?: string;
  messages?: string[];
}

interface Pending {
  heading: string;
  text: string[];
  danger: boolean;
  run: () => Promise<void>;
}

/**
 * RESULTS505 Standards Proposal (docs/legacy/screens.md "S505 Standards Proposal"): create a regime (`/standards/new`)
 * or maintain one (`/standards/:regimeId`): header, org units and clients, then attachments, BGC site series, the
 * layer tabs and preferred / acceptable species, and Copy / Submit / Delete. Every button's state comes from the
 * server (StandardsButtonManager), which enforces it again on the action.
 *
 * Legacy `confirmSaveStandards` was meant to warn before changing a regime used by stocking standards but raised a
 * JavaScript error (confirmAccept was commented out), so nothing could be saved on such a regime; the warning is a
 * working modal here.
 */
const StandardsEditorScreen: FC<{ regimeId: number | null }> = ({ regimeId }) => {
  const navigate = useNavigate();
  const location = useLocation();
  const nav = (location.state as Std505NavState | null) ?? {};
  const { confirmDiscard } = useUnsavedChanges();

  const [screen, setScreen] = useState<Std505Screen | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<string[]>(nav.messages ?? []);
  const [busy, setBusy] = useState(false);
  const [pending, setPending] = useState<Pending | null>(null);

  const load = useCallback(
    (layer?: string) => {
      setBusy(true);
      (regimeId === null ? getNewRegime() : getRegime(regimeId, layer))
        .then((s) => {
          setScreen(s);
          setFailure(null);
        })
        .catch((e: unknown) => setFailure(toError(e)))
        .finally(() => setBusy(false));
    },
    [regimeId],
  );

  useEffect(() => {
    load();
  }, [load]);

  const apply = (r: Std505Result) => {
    setScreen(r.screen);
    setMessages(r.messages);
    setFailure(null);
  };

  /** Runs a write; a failure stays on the page with the legacy messages. */
  const run = async (write: () => Promise<Std505Result>) => {
    setBusy(true);
    setMessages([]);
    try {
      apply(await write());
    } catch (e) {
      setFailure(toError(e));
    } finally {
      setBusy(false);
    }
  };

  /** The legacy confirmations: confirmDelete for deletes, then confirmSaveStandards (in use) for writes. */
  const act: Act = (kind, work) => {
    const used = screen?.usedBySsu ?? '0';
    const inUse = used !== '' && used !== '0';
    const withInUse = () =>
      inUse && kind !== 'plain'
        ? setPending({
            heading: 'Confirm Standards Proposal Save',
            text: inUseText(used),
            danger: false,
            run: work,
          })
        : void work();
    if (kind === 'delete') {
      setPending({
        heading: 'Delete',
        text: [DELETE_TEXT],
        danger: true,
        run: async () => {
          withInUse();
        },
      });
    } else {
      withInUse();
    }
  };

  if (regimeId !== null && !Number.isFinite(regimeId)) {
    return <ScreenUnavailable title="Standards not found" message="No standards id." />;
  }

  const back = () =>
    confirmDiscard(() => navigate(backPath(nav.from, regimeId), { state: { from: nav.from } }));

  if (!screen) {
    return (
      <PageLayout title={TITLE_505}>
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

  const regime = screen.regime;
  const b = screen.buttons;
  const id = regime?.header.standardsRegimeId ?? null;
  const rc = regime?.header.revisionCount ?? 0;
  const layer = regime?.layer ?? null;
  const code = regime?.layerSelected ?? 'I';
  const layerId = layer?.standardsRegimeLayerId ?? null;
  const fspBase = env.VITE_FSPTS_URL;

  const goTo = (newId: number, msgs: string[]) =>
    navigate(`/standards/${newId}`, { replace: true, state: { from: nav.from, messages: msgs } });

  const saveHeader = (form: Parameters<typeof headerRequest>[0]) =>
    act('save', async () => {
      setBusy(true);
      setMessages([]);
      try {
        const r = await saveRegime(id, headerRequest(form, regime ? rc : null));
        const saved = r.screen.regime?.header.standardsRegimeId;
        if (id === null && saved !== undefined) goTo(saved, r.messages);
        else apply(r);
      } catch (e) {
        setFailure(toError(e));
      } finally {
        setBusy(false);
      }
    });

  return (
    <PageLayout title={TITLE_505}>
      <div className="std505">
        {messages.length > 0 && (
          <InlineNotification kind="success" lowContrast title={messages.join(' ')} />
        )}
        <RuleErrorNotification failure={failure} />

        {regime && regime.fspLinks.length > 0 && (
          <ReadOnlyField label="FSP ID" compact>
            {regime.fspLinks.map((l, i) => (
              <span key={`${i}-${l.fspId}`}>
                {i > 0 && ','}
                {fspBase ? (
                  <a
                    href={`${fspBase}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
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
          </ReadOnlyField>
        )}

        <HeaderSection screen={screen} busy={busy} failure={failure} onSave={saveHeader} />

        {regime && id !== null && (
          <>
            <AttachmentsSection
              regime={regime}
              buttons={b}
              busy={busy}
              failure={failure}
              act={act}
              onSave={(attachId, description, arc, file) =>
                run(() => saveAttachment(id, attachId, description, arc, rc, file))
              }
              onDelete={(a) =>
                run(() =>
                  deleteAttachment(id, a.standardsRegimeAttachId, {
                    revisionCount: a.revisionCount,
                    standardsRevisionCount: rc,
                  }),
                )
              }
              onView={(a) => {
                downloadAttachment(id, a.standardsRegimeAttachId)
                  .then((blob) => triggerBrowserDownload(blob, a.attachmentName))
                  .catch((e: unknown) => setFailure(toError(e)));
              }}
            />
            <BgcSection
              regime={regime}
              buttons={b}
              busy={busy}
              failure={failure}
              act={act}
              onSave={(ssId, bec, brc) =>
                run(() =>
                  saveBgc(id, ssId, { ...bec, revisionCount: brc, standardsRevisionCount: rc }),
                )
              }
              onDelete={(row) =>
                run(() =>
                  deleteBgc(id, row.standardRegimeSiteSeriesId, {
                    revisionCount: row.revisionCount ?? 0,
                    standardsRevisionCount: rc,
                  }),
                )
              }
            />
            <LayerSection
              key={`${code}-${layerId ?? ''}-${layer?.revisionCount ?? ''}-${rc}`}
              regime={regime}
              buttons={b}
              busy={busy}
              failure={failure}
              act={act}
              onTab={(c) => confirmDiscard(() => load(c))}
              onSave={(c, form, lrc) =>
                run(() =>
                  saveLayer(id, c, { ...form, revisionCount: lrc, standardsRevisionCount: rc }),
                )
              }
              onDelete={(c, lrc) =>
                run(() => deleteLayer(id, c, { revisionCount: lrc, standardsRevisionCount: rc }))
              }
              onConvert={() => run(() => convertLayers(id, rc))}
              onCopy={(c, targets) => run(() => copyLayers(id, c, targets))}
            />
            <div className="std505__species">
              {([true, false] as const).map((preferred) => (
                <SpeciesSection
                  key={String(preferred)}
                  preferred={preferred}
                  rows={preferred ? regime.preferred : regime.acceptable}
                  layerId={layerId}
                  buttons={b}
                  busy={busy}
                  failure={failure}
                  act={act}
                  onSave={(species, old, height, src) =>
                    run(() =>
                      saveSpecies(id, code, preferred, {
                        silvTreeSpeciesCodeNew: species,
                        silvTreeSpeciesCodeOld: old,
                        minHeight: height,
                        revisionCount: src,
                        standardsRevisionCount: rc,
                      }),
                    )
                  }
                  onDelete={(s) =>
                    run(() =>
                      deleteSpecies(id, code, preferred, s.silvTreeSpeciesCode, {
                        revisionCount: s.revisionCount,
                        standardsRevisionCount: rc,
                      }),
                    )
                  }
                />
              ))}
            </div>

            {layerId !== null && (
              <ReadOnlyField label="Reject Note" compact className="std505__reject">
                {regime.header.rejectNote}
              </ReadOnlyField>
            )}
          </>
        )}

        <div className="results-form-actions">
          <Button kind="secondary" onClick={back}>
            Back
          </Button>
          {regime && id !== null && (
            <>
              <Button
                kind="tertiary"
                disabled={busy || !b.copy}
                onClick={() =>
                  confirmDiscard(() => {
                    setBusy(true);
                    copyRegime(id)
                      .then((r) => goTo(r.standardsRegimeId, r.messages))
                      .catch((e: unknown) => setFailure(toError(e)))
                      .finally(() => setBusy(false));
                  })
                }
              >
                Copy
              </Button>
              <Button
                kind="danger"
                disabled={busy || !b.delete}
                onClick={() =>
                  act('delete', async () => {
                    setBusy(true);
                    try {
                      const r = await deleteRegime(id, rc);
                      navigate('/standards/new', {
                        replace: true,
                        state: { from: nav.from, messages: r.messages },
                      });
                    } catch (e) {
                      setFailure(toError(e));
                    } finally {
                      setBusy(false);
                    }
                  })
                }
              >
                Delete
              </Button>
              <Button
                disabled={busy || !b.submit}
                onClick={() => confirmDiscard(() => void run(() => submitRegime(id, rc)))}
              >
                Submit
              </Button>
            </>
          )}
        </div>

        <ConfirmationModal
          open={pending !== null}
          onClose={() => setPending(null)}
          heading={pending?.heading ?? ''}
          confirmLabel="Yes"
          cancelLabel="No"
          danger={pending?.danger}
          onConfirm={() => {
            // Run after the modal closes, so a chained prompt (in use, after delete) can open.
            const p = pending;
            if (p) window.setTimeout(() => void p.run(), 0);
          }}
        >
          {(pending?.text ?? []).map((t) => (
            <p key={t}>{t}</p>
          ))}
        </ConfirmationModal>
      </div>
    </PageLayout>
  );
};

export default StandardsEditorScreen;
