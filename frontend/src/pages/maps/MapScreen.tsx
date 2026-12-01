import { Button, InlineNotification, Link as CarbonLink, SkeletonText } from '@carbon/react';
import { lazy, Suspense, useEffect, useRef, useState, type FC, type ReactNode } from 'react';
import { useLocation, useSearchParams } from 'react-router-dom';

import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import PageLayout from '@/pages/PageLayout';

import { LAYER_STYLES, mapViewUrl } from './mapConfig';
import type { MapHeader, MapView } from './mapsApi';
import './Maps.scss';

const LiveMap = lazy(() => import('./LiveMap'));

/** Legacy "print this form" link text and the printer view's button (results3xx*.jsp). */
export const PRINT_LINK = 'Printer friendly version';
export const PRINT_BUTTON = 'Click to Print This Page';
/** Shown instead of the legacy "missing map" image when no geometry exists for the map. */
export const NO_GEOMETRY = 'No spatial data exists for this map.';

/** Loads a map view once per key; `null` while loading. */
export function useMapView(load: () => Promise<MapView>, key: string) {
  const [state, setState] = useState<{ key: string; view: MapView | null; failure: Error | null }>({
    key,
    view: null,
    failure: null,
  });
  // The key identifies the request; `load` is a new closure on every render.
  const loaderRef = useRef(load);
  loaderRef.current = load;
  useEffect(() => {
    let live = true;
    loaderRef
      .current()
      .then((view) => live && setState({ key, view, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setState({ key, view: null, failure: e instanceof Error ? e : new Error(String(e)) }),
      );
    return () => {
      live = false;
    };
  }, [key]);
  return state.key === key ? state : { key, view: null, failure: null };
}

/** A page title without its legacy screen code ("RESULTS335 - Site Plan Map" -> "Site Plan Map"). */
export const plainTitle = (title: string) => title.replace(/^RESULTS\d+\s*-\s*/i, '');

/** The legacy read-only header: District, Licence, Opening Num, ... Date (+ 337 fields). */
const MapHeaderFields: FC<{ header: MapHeader; activity: boolean }> = ({ header: h, activity }) => (
  <div className="results-form-grid" data-testid="map-header">
    <ReadOnlyField compact label="District">
      {h.orgUnitName}
    </ReadOnlyField>
    <ReadOnlyField compact label="Licence">
      {h.forestFileId}
    </ReadOnlyField>
    <ReadOnlyField compact label="Opening Num">
      {h.openingNumber}
    </ReadOnlyField>
    <ReadOnlyField compact label="Location">
      {h.openingLocnName}
    </ReadOnlyField>
    <ReadOnlyField compact label="CP/Mark">
      {h.cpTm}
    </ReadOnlyField>
    <ReadOnlyField compact label="Opening Id">
      {h.openingId}
    </ReadOnlyField>
    <ReadOnlyField compact label="Client">
      {h.clientName}
    </ReadOnlyField>
    <ReadOnlyField compact label="Block">
      {h.cutBlockId}
    </ReadOnlyField>
    <ReadOnlyField compact label="Gross Area">
      {h.grossArea}
    </ReadOnlyField>
    <ReadOnlyField compact label="Operation">
      {h.clientLocnCode}
    </ReadOnlyField>
    <ReadOnlyField compact label="Date">
      {h.date}
    </ReadOnlyField>
    {activity && (
      <>
        <ReadOnlyField compact label="Completion Date">
          {h.atuCompletionDate}
        </ReadOnlyField>
        <ReadOnlyField compact label="Area Treated">
          {h.activityArea}
        </ReadOnlyField>
      </>
    )}
  </div>
);

/** The legend of the layers drawn (legacy static legend image; the basemap carries the rest). */
const Legend: FC<{ view: MapView }> = ({ view }) => (
  <ul className="results-map__legend" aria-label="Legend">
    {view.layers.map((l) => (
      <li key={l.id}>
        <span
          className="results-map__swatch"
          style={{ borderColor: LAYER_STYLES[l.id].color }}
          aria-hidden="true"
        />
        {l.title}
      </li>
    ))}
  </ul>
);

/**
 * The shared map screen (docs/legacy/screens.md "O335 / O336 / O337 / O342"): title, header,
 * the live map with its legend, the screen's table, "print this form" (legacy
 * `openMapPrinterFriendly(<action>?mode=printer)`: a new window without tabs / Back that shows
 * "Click to Print This Page"), "Map View" (when configured) and Back.
 */
const MapScreen: FC<{
  state: { view: MapView | null; failure: Error | null };
  title: string;
  onBack: () => void;
  activity?: boolean;
  children?: (view: MapView) => ReactNode;
}> = ({ state, title, onBack, activity = false, children }) => {
  const [params] = useSearchParams();
  const location = useLocation();
  const printer = params.get('mode') === 'printer';
  const { view, failure } = state;

  // Printer view: hide the application shell (legacy mode=printer hid the tabs and Back).
  useEffect(() => {
    if (!printer) return;
    document.body.classList.add('results-map-printing');
    return () => document.body.classList.remove('results-map-printing');
  }, [printer]);

  const openPrinterView = () => {
    const p = new URLSearchParams(location.search);
    p.set('mode', 'printer');
    window.open(`${location.pathname}?${p.toString()}`, '_blank', 'noopener');
  };
  const mapView = view ? mapViewUrl(view.albersExtent) : null;
  const hasGeometry = !!view?.layers.some((l) => l.featureCollection.features.length > 0);

  const actions = printer ? (
    <Button size="md" kind="tertiary" onClick={() => window.print()}>
      {PRINT_BUTTON}
    </Button>
  ) : (
    <div className="results-map__links">
      <CarbonLink
        href="#"
        onClick={(e) => {
          e.preventDefault();
          openPrinterView();
        }}
      >
        {PRINT_LINK}
      </CarbonLink>
      {mapView && (
        <CarbonLink href={mapView} target="_blank" rel="noopener noreferrer">
          Map View
        </CarbonLink>
      )}
      <Button size="md" kind="secondary" onClick={onBack}>
        Back
      </Button>
    </div>
  );

  return (
    <PageLayout title={plainTitle(view?.title ?? title)} actions={actions}>
      <div className={`results-map${printer ? ' results-map--printer' : ''}`}>
        <RuleErrorNotification failure={failure} />
        {!view && !failure && <SkeletonText paragraph lineCount={4} />}
        {view && (
          <>
            <MapHeaderFields header={view.header} activity={activity} />
            {!hasGeometry && (
              <InlineNotification kind="info" lowContrast hideCloseButton title={NO_GEOMETRY} />
            )}
            <div className="results-map__body">
              <Suspense fallback={<div className="results-map__canvas" aria-busy="true" />}>
                <LiveMap layers={view.layers} extent={view.extent} />
              </Suspense>
              <Legend view={view} />
            </div>
            {children?.(view)}
          </>
        )}
      </div>
    </PageLayout>
  );
};

export default MapScreen;
