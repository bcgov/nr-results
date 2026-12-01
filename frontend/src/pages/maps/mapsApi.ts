import type { FeatureCollection, Geometry } from 'geojson';

import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Header of the map screens (backend maps.MapGeoHeader); '' = NULL. */
export interface MapHeader {
  orgUnitName: string;
  forestFileId: string;
  openingNumber: string;
  openingLocnName: string;
  cpTm: string;
  openingId: string;
  clientName: string;
  cutBlockId: string;
  grossArea: string;
  clientLocnCode: string;
  date: string;
  atuCompletionDate: string;
  activityArea: string;
}

/** One RESULTS335 SU row (backend Map335Unit). */
export interface Map335Unit {
  standardsUnitId: string;
  netArea: string;
  bgcZoneCode: string;
}

/** One RESULTS336 polygon table row (backend Map336Row), blanked as legacy. */
export interface Map336Row {
  standardsUnitId: string;
  silvPolygonNo: string;
  silvPolygonArea: string;
  referenceYear: string;
  siteIndex: string;
  stockingStatusCode: string;
  stockingTypeCode: string;
  forestCoverId: string;
  forestCoverLayerCode: string;
  totalStemsPerHa: string;
  totalWellSpacedStemsPerHa: string;
  wellSpacedStemsPerHa: string;
  freeGrowingStemsPerHa: string;
  treeSpeciesCode: string;
  avgAge: string;
  avgHeight: string;
  treeSpeciesPct: string;
}

export type MapLayerId = 'opening' | 'standardsUnits' | 'forestCover' | 'activity';

/** One layer (backend MapGeoLayer): a GeoJSON FeatureCollection in WGS84 and its legend label. */
export interface MapLayer {
  id: MapLayerId;
  title: string;
  featureCollection: FeatureCollection<Geometry, Record<string, string>>;
}

/** A bounding box: WGS84 lon/lat, or BC Albers metres. */
export interface MapExtent {
  minX: number;
  minY: number;
  maxX: number;
  maxY: number;
}

/** One live map screen (backend maps.MapGeoView). */
export interface MapView {
  screen: string;
  title: string;
  header: MapHeader;
  standardsUnits: Map335Unit[];
  totalNar: string;
  polygons: Map336Row[];
  landStatusDate: string;
  historical: boolean;
  layers: MapLayer[];
  extent: MapExtent | null;
  albersExtent: MapExtent | null;
}

const BASE = '/v1/results/maps';

async function load(path: string, fallback: string): Promise<MapView> {
  const res = await apiFetch(`${BASE}${path}`);
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as MapView;
}

const id = (v: number | string) => encodeURIComponent(String(v));

export const getSitePlanMap = (openingId: number) =>
  load(`/site-plan/${id(openingId)}`, 'The site plan map could not be loaded.');

export const getForestCoverMap = (openingId: number, landStatusDate: string | null) =>
  load(
    `/forest-cover/${id(openingId)}${
      landStatusDate ? `?landStatusDate=${encodeURIComponent(landStatusDate)}` : ''
    }`,
    'The forest cover map could not be loaded.',
  );

export const getActivityMap = (openingId: number, atuId: number) =>
  load(`/activity/${id(openingId)}/${id(atuId)}`, 'The activity map could not be loaded.');

export const getOverlayMap = (openingId: number) =>
  load(`/overlay/${id(openingId)}`, 'The overlay map could not be loaded.');
