import 'leaflet/dist/leaflet.css';

import type { Feature, Geometry } from 'geojson';
import type { Layer, PathOptions } from 'leaflet';
import type { FC } from 'react';
import { GeoJSON, MapContainer, TileLayer } from 'react-leaflet';

import {
  BASEMAP_ATTRIBUTION,
  BASEMAP_MAX_ZOOM,
  BC_CENTER,
  BC_ZOOM,
  LAYER_STYLES,
  basemapUrl,
} from './mapConfig';
import type { MapExtent, MapLayer } from './mapsApi';

/** Leaflet bounds `[[south, west], [north, east]]` of a WGS84 extent. */
export const toBounds = (e: MapExtent): [[number, number], [number, number]] => [
  [e.minY, e.minX],
  [e.maxY, e.maxX],
];

/**
 * The live map (USER DECISION Q12, replacing the pre-rendered 700x600 map image): the layers over
 * the BC Government basemap, fitted to the features drawn (legacy RESULTS_MAP_BOUNDING_VALUES),
 * with the legacy legend's outlines and the SU / polygon labels.
 */
const LiveMap: FC<{ layers: MapLayer[]; extent: MapExtent | null }> = ({ layers, extent }) => {
  const view = extent
    ? { bounds: toBounds(extent), boundsOptions: { padding: [24, 24] as [number, number] } }
    : { center: BC_CENTER, zoom: BC_ZOOM };
  return (
    <MapContainer className="results-map__canvas" maxZoom={BASEMAP_MAX_ZOOM} {...view}>
      <TileLayer url={basemapUrl()} attribution={BASEMAP_ATTRIBUTION} maxZoom={BASEMAP_MAX_ZOOM} />
      {layers.map((l) => {
        const s = LAYER_STYLES[l.id];
        const style: PathOptions = {
          color: s.color,
          weight: s.weight,
          fillColor: s.color,
          fillOpacity: s.fillOpacity,
        };
        const label = s.label;
        const onEachFeature = label
          ? (f: Feature<Geometry, Record<string, string>>, layer: Layer) => {
              const text = f.properties?.[label];
              if (text) {
                layer.bindTooltip(text, {
                  permanent: true,
                  direction: 'center',
                  className: `results-map__label results-map__label--${l.id}`,
                });
              }
            }
          : undefined;
        return (
          <GeoJSON
            key={l.id}
            data={l.featureCollection}
            style={style}
            onEachFeature={onEachFeature}
          />
        );
      })}
    </MapContainer>
  );
};

export default LiveMap;
