import { env } from '@/env';

import type { MapExtent, MapLayerId } from './mapsApi';

/**
 * The public BC Government web mercator basemap (DataBC, "Government of British Columbia,
 * DataBC"; anonymous, max zoom 17). Override with VITE_BASEMAP_URL (a Leaflet `{z}/{y}/{x}` or
 * `{z}/{x}/{y}` template); its host must be allowed by the Caddyfile CSP `img-src`
 * (`https://*.gov.bc.ca` already is).
 */
export const DEFAULT_BASEMAP_URL =
  'https://maps.gov.bc.ca/arcserver/rest/services/province/web_mercator_cache/MapServer/tile/{z}/{y}/{x}';
export const BASEMAP_ATTRIBUTION = 'Base map &copy; Government of British Columbia, DataBC';
export const BASEMAP_MAX_ZOOM = 17;

export const basemapUrl = (): string => env.VITE_BASEMAP_URL?.trim() || DEFAULT_BASEMAP_URL;

/** Centre and zoom when there is no geometry to fit (the province). */
export const BC_CENTER: [number, number] = [54.5, -125.5];
export const BC_ZOOM = 5;

/**
 * Legacy "Map View" (mapviewurl.jsp): the configured MapView URL (web.xml `mapview-url`,
 * e.g. `https://arcmaps.gov.bc.ca/ess/hm/mapview/?runWorkflow=Startup&layerTheme=1`) with
 * `&extent=minX,minY,maxX,maxY` in BC Albers metres, or the plain URL without an extent. Empty
 * VITE_MAPVIEW_URL hides the link.
 */
export function mapViewUrl(albersExtent: MapExtent | null): string | null {
  const url = env.VITE_MAPVIEW_URL?.trim();
  if (!url) return null;
  if (!albersExtent) return url;
  const sep = url.includes('?') ? '&' : '?';
  const e = [
    Math.floor(albersExtent.minX),
    Math.floor(albersExtent.minY),
    Math.ceil(albersExtent.maxX),
    Math.ceil(albersExtent.maxY),
  ].join(',');
  return `${url}${sep}extent=${e}`;
}

/** Legend styling (legacy results335/336/337MapLegend.jpg): outlines, no fill. */
export const LAYER_STYLES: Record<
  MapLayerId,
  { color: string; weight: number; fillOpacity: number; label?: string }
> = {
  // "Silviculture Opening": red outline.
  opening: { color: '#e00000', weight: 3, fillOpacity: 0 },
  // "Stocking Standards Unit": yellow outline, labelled with the SU id.
  standardsUnits: { color: '#e6c700', weight: 2, fillOpacity: 0, label: 'standardsUnitId' },
  // "Silviculture Forest Cover": black outline, labelled with the polygon number.
  forestCover: { color: '#000000', weight: 1.5, fillOpacity: 0, label: 'silvPolygonNo' },
  // "Activity": black outline.
  activity: { color: '#000000', weight: 2.5, fillOpacity: 0.08 },
};
