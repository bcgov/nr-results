import { ChevronDown, ChevronUp } from '@carbon/icons-react';
import { Button } from '@carbon/react';
import {
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type FC,
  type KeyboardEvent as ReactKeyboardEvent,
} from 'react';
import { useNavigate } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { mapViewUrl } from '@/pages/maps/mapConfig';
import { A335, sitePlanMapPath } from '@/pages/maps/mapPaths';
import { ADD, retireEnabled, SUMMARY_REPORT } from '@/pages/opening/inquiry/inquiryRules';
import { deleteAllowed, DeleteOpeningModal } from '@/pages/opening/inquiry/DeleteOpeningButton';
import { RetireOpeningModal } from '@/pages/opening/inquiry/RetireOpeningModal';
import { getSummaryReport, SUMMARY_REPORT_ID, type UiMessage } from '@/services/openingInquiry';
import { hasReport } from '@/services/reports';
import { triggerBrowserDownload } from '@/utils/download';

import { apiFailureMessages } from './openingFormat';

/** Legacy entry action for RESULTS610 Event Tracking History. */
const HISTORY_ACTION = 'RESULTS610EVENTTRACKHISTACTION';
/** Legacy entry action for RESULTS302 Add New Opening. */
const ADD_OPENING_ACTION = 'RESULTS302ADDOPENINGACTION';

type MenuItemDef = {
  id: string;
  label: string;
  danger?: boolean;
  href?: string;
  onSelect?: () => void;
};

/**
 * Shared Opening header combo button: `Download report` (tertiary, no icon) attached to the
 * chevron Actions menu (Inquiry-03). Shown on all 9 tabs once an opening is loaded; hidden on
 * `/openings` before an opening loads.
 *
 * Rules (confirmed with UX/PO — NO disabled menu items, NO orphan dividers):
 * - Omit any item the user lacks permission for or that does not apply to the opening status.
 * - FTA stays hidden until its external URL is configured.
 * - Map view is shown only when `VITE_MAPVIEW_URL` is configured (`mapViewUrl(null) !== null`).
 */
const OpeningHeaderActions: FC = () => {
  const navigate = useNavigate();
  const { me, can } = useMe();
  const { confirmDiscard, dirtyForms, setDirty } = useUnsavedChanges();
  const { openingId, tombstone, tab, saveEnabled, setHeaderNotice, clearHeaderNotice } =
    useOpening();

  const [summaryAvailable, setSummaryAvailable] = useState(false);
  const [summaryBusy, setSummaryBusy] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [retireOpen, setRetireOpen] = useState(false);

  const wrapperRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLUListElement>(null);
  const retireDirtySnapshotRef = useRef<string[]>([]);
  const menuId = useId();
  const focusEdgeRef = useRef<'first' | 'last'>('first');
  const focusSeqRef = useRef(0);
  const nextFocusKey = () => {
    focusSeqRef.current += 1;
    return focusSeqRef.current;
  };

  const canSummary = can(SUMMARY_REPORT);
  useEffect(() => {
    if (!canSummary || !tombstone) {
      setSummaryAvailable(false);
      return;
    }
    let live = true;
    void hasReport(SUMMARY_REPORT_ID)
      .then((has) => {
        if (live) setSummaryAvailable(has);
      })
      .catch(() => {
        if (live) setSummaryAvailable(false);
      });
    return () => {
      live = false;
    };
  }, [canSummary, tombstone?.keys.openingId]);

  // Close menu when clicking outside.
  useEffect(() => {
    if (!menuOpen) return;
    const onPointerDown = (e: MouseEvent) => {
      if (!wrapperRef.current?.contains(e.target as Node)) {
        setMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', onPointerDown);
    return () => document.removeEventListener('mousedown', onPointerDown);
  }, [menuOpen]);

  // Focus first/last item when menu opens via trigger click or arrow key.
  useEffect(() => {
    if (!menuOpen) return;
    const raf = requestAnimationFrame(() => {
      const items = menuRef.current?.querySelectorAll<HTMLElement>('[role="menuitem"]');
      if (!items || items.length === 0) return;
      const target = focusEdgeRef.current === 'last' ? items[items.length - 1] : items[0];
      target.focus();
    });
    return () => cancelAnimationFrame(raf);
  }, [menuOpen]);

  // Close menu whenever the opening or active tab changes.
  useEffect(() => {
    setMenuOpen(false);
  }, [openingId, tab?.slug]);

  const mapViewHref = mapViewUrl(null);
  const showDownload = !!tombstone && openingId !== null && canSummary && summaryAvailable;

  const menuGroups = useMemo<MenuItemDef[][]>(() => {
    if (!tombstone || openingId === null) return [];

    const navGroup: MenuItemDef[] = [];
    if (can(A335)) {
      navGroup.push({
        id: 'site-plan-map',
        label: 'Site plan map',
        onSelect: () => confirmDiscard(() => navigate(sitePlanMapPath(openingId))),
      });
    }
    if (mapViewHref !== null) {
      navGroup.push({
        id: 'map-view',
        label: 'Map view',
        href: mapViewHref,
      });
    }
    // FTA stays hidden until an external URL is configured.
    if (tab && can(`${tab.action}/History`) && can(HISTORY_ACTION)) {
      navGroup.push({
        id: 'history',
        label: 'History',
        onSelect: () =>
          confirmDiscard(() => navigate(`/event-tracking/history?type=O&openingId=${openingId}`)),
      });
    }

    const createGroup: MenuItemDef[] = [];
    if (saveEnabled(ADD) && can(ADD_OPENING_ACTION)) {
      createGroup.push({
        id: 'create-opening',
        label: 'Create an opening',
        onSelect: () => confirmDiscard(() => navigate('/openings/new')),
      });
    }

    const dangerGroup: MenuItemDef[] = [];
    if (deleteAllowed(tombstone, me, can)) {
      dangerGroup.push({
        id: 'delete',
        label: 'Delete',
        danger: true,
        onSelect: () => setDeleteOpen(true),
      });
    }
    if (retireEnabled(tombstone, me, can)) {
      dangerGroup.push({
        id: 'retire',
        label: 'Retire',
        danger: true,
        // Preserve legacy multiformSaveCheck (docs/legacy/screens.md C0); exempt the inquiry form itself.
        // UnsavedChangesProvider clears dirty flags when Continue is clicked, so restore them until Retire succeeds.
        onSelect: () => {
          const snapshot = [...dirtyForms];
          confirmDiscard(
            () => {
              for (const id of snapshot) setDirty(id, true);
              retireDirtySnapshotRef.current = snapshot;
              setRetireOpen(true);
            },
            tab?.slug === 'inquiry' ? 'opening-inquiry' : undefined,
          );
        },
      });
    }

    return [navGroup, createGroup, dangerGroup].filter((g) => g.length > 0);
  }, [
    tombstone,
    openingId,
    tab,
    me,
    can,
    saveEnabled,
    confirmDiscard,
    dirtyForms,
    setDirty,
    navigate,
    mapViewHref,
  ]);

  const hasMenuItems = menuGroups.length > 0;
  if (!tombstone || openingId === null || (!showDownload && !hasMenuItems)) {
    return null;
  }

  const downloadReport = async () => {
    setSummaryBusy(true);
    clearHeaderNotice();
    try {
      const file = await getSummaryReport(openingId);
      triggerBrowserDownload(file.blob, file.filename);
    } catch (e) {
      const err = e instanceof Error ? e : new Error('The summary report is not available.');
      setHeaderNotice({
        kind: 'error',
        title: "Report couldn't be downloaded.",
        messages: apiFailureMessages(err),
        closable: true,
        focusKey: nextFocusKey(),
      });
    } finally {
      setSummaryBusy(false);
    }
  };

  const handleTriggerKeyDown = (e: ReactKeyboardEvent<HTMLButtonElement>) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      focusEdgeRef.current = 'first';
      setMenuOpen(true);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      focusEdgeRef.current = 'last';
      setMenuOpen(true);
    } else if (e.key === 'Escape' && menuOpen) {
      e.preventDefault();
      setMenuOpen(false);
      triggerRef.current?.focus();
    }
  };

  const handleMenuKeyDown = (e: ReactKeyboardEvent<HTMLUListElement>) => {
    const items = Array.from(
      menuRef.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [],
    );
    if (items.length === 0) return;
    const currentIndex = items.indexOf(document.activeElement as HTMLElement);

    if (e.key === 'Escape') {
      e.preventDefault();
      setMenuOpen(false);
      triggerRef.current?.focus();
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      items[(currentIndex + 1) % items.length].focus();
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      items[(currentIndex - 1 + items.length) % items.length].focus();
    } else if (e.key === 'Home') {
      e.preventDefault();
      items[0].focus();
    } else if (e.key === 'End') {
      e.preventDefault();
      items[items.length - 1].focus();
    } else if (e.key === 'Tab') {
      setMenuOpen(false);
    }
  };

  const handleDeleteRefused = (error: Error, id: number) => {
    setHeaderNotice({
      kind: 'error',
      title: `Opening ${id} can't be deleted.`,
      messages: apiFailureMessages(error),
      closable: true,
      focusKey: nextFocusKey(),
    });
  };

  const handleRetireRefused = (error: Error, id: number) => {
    setHeaderNotice({
      kind: 'error',
      title: `Opening ${id} couldn't be retired.`,
      messages: apiFailureMessages(error),
      closable: true,
      focusKey: nextFocusKey(),
    });
  };

  const handleRetired = (messages: UiMessage[]) => {
    for (const id of retireDirtySnapshotRef.current) setDirty(id, false);
    retireDirtySnapshotRef.current = [];
    const errors = messages.filter((m) => m.kind === 'ERROR').map((m) => m.text);
    const warnings = messages.filter((m) => m.kind !== 'ERROR').map((m) => m.text);
    if (errors.length > 0) {
      setHeaderNotice({
        kind: 'error',
        title: `Opening ${openingId} was retired with issues.`,
        messages: errors,
        closable: true,
        focusKey: nextFocusKey(),
      });
    } else if (warnings.length > 0) {
      setHeaderNotice({
        kind: 'warning',
        title: 'Notification note',
        messages: warnings,
        closable: true,
      });
    } else {
      clearHeaderNotice();
    }
  };

  const ChevronIcon = menuOpen ? ChevronUp : ChevronDown;

  return (
    <>
      <div className="results-opening-actions" ref={wrapperRef}>
        <div
          className={`results-opening-actions__combo${
            showDownload && hasMenuItems ? ' results-opening-actions__combo--joined' : ''
          }`}
        >
          {showDownload && (
            <Button
              kind="tertiary"
              size="md"
              className="results-opening-actions__download"
              disabled={summaryBusy}
              onClick={() => void downloadReport()}
            >
              {summaryBusy ? 'Downloading…' : 'Download report'}
            </Button>
          )}
          {hasMenuItems &&
            (showDownload ? (
              <Button
                ref={triggerRef}
                kind="tertiary"
                size="md"
                hasIconOnly
                className="results-opening-actions__chevron"
                iconDescription="Opening actions"
                tooltipPosition="bottom"
                aria-haspopup="menu"
                aria-expanded={menuOpen}
                aria-controls={menuOpen ? menuId : undefined}
                renderIcon={ChevronIcon}
                onClick={() => {
                  focusEdgeRef.current = 'first';
                  setMenuOpen((prev) => !prev);
                }}
                onKeyDown={handleTriggerKeyDown}
              />
            ) : (
              <Button
                ref={triggerRef}
                kind="tertiary"
                size="md"
                className="results-opening-actions__menu-btn"
                aria-haspopup="menu"
                aria-expanded={menuOpen}
                aria-controls={menuOpen ? menuId : undefined}
                renderIcon={ChevronIcon}
                onClick={() => {
                  focusEdgeRef.current = 'first';
                  setMenuOpen((prev) => !prev);
                }}
                onKeyDown={handleTriggerKeyDown}
              >
                Actions
              </Button>
            ))}
        </div>

        {menuOpen && hasMenuItems && (
          <ul
            ref={menuRef}
            id={menuId}
            role="menu"
            aria-label="Opening actions"
            className="results-opening-actions__menu"
            onKeyDown={handleMenuKeyDown}
          >
            {menuGroups.map((group, groupIndex) => (
              <li key={group[0].id} role="none" className="results-opening-actions__group">
                {groupIndex > 0 && (
                  <hr role="separator" className="results-opening-actions__divider" />
                )}
                {group.map((item) =>
                  item.href ? (
                    <a
                      key={item.id}
                      role="menuitem"
                      tabIndex={-1}
                      href={item.href}
                      target="_blank"
                      rel="noopener noreferrer"
                      className={`results-opening-actions__item${
                        item.danger ? ' results-opening-actions__item--danger' : ''
                      }`}
                      onClick={() => setMenuOpen(false)}
                    >
                      {item.label}
                    </a>
                  ) : (
                    <button
                      key={item.id}
                      type="button"
                      role="menuitem"
                      tabIndex={-1}
                      className={`results-opening-actions__item${
                        item.danger ? ' results-opening-actions__item--danger' : ''
                      }`}
                      onClick={() => {
                        setMenuOpen(false);
                        item.onSelect?.();
                      }}
                    >
                      {item.label}
                    </button>
                  ),
                )}
              </li>
            ))}
          </ul>
        )}
      </div>

      <DeleteOpeningModal
        open={deleteOpen}
        onClose={() => setDeleteOpen(false)}
        onRefused={handleDeleteRefused}
        triggerRef={triggerRef}
      />
      <RetireOpeningModal
        open={retireOpen}
        onClose={() => setRetireOpen(false)}
        onRetired={handleRetired}
        onRefused={handleRetireRefused}
        triggerRef={triggerRef}
      />
    </>
  );
};

export default OpeningHeaderActions;
