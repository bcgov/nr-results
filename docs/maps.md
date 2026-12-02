# Maps (phase 10): RESULTS335 / 336 / 337 / 342 as live web maps

User decision Q12: the map screens are **live web maps**. Legacy showed a JPEG rendered after each
submission (OPENING_MAP_IMAGE / FOREST_COVER_MAP_IMAGE / ACTIVITY_TU_MAP_IMAGE, bytes in S3). The new
app draws the stored geometry over a BC Government basemap instead. There is no render queue, and the
existing `*_MAP_IMAGE` rows and objects are not shown.

Spec: `legacy/screens.md` "O335 / O336 / O337 / O342", `legacy/plsql-catalog.md` §2.14 and
RESULTS_336_FC_HIST_MAP.

## API (`backend/.../maps`, `controller/v1/MapGeoController`)

| Path (`/api/v1/results/maps`) | Gate | Layers (legend) | Table |
|---|---|---|---|
| `GET /site-plan/{openingId}` | RESULTS335SPMAPACTION | Silviculture Opening (red), Stocking Standards Unit (yellow, labelled with the SU id) | SUs: id, net area, BGC zone, Total |
| `GET /forest-cover/{openingId}?landStatusDate=YYYY-MM-DD` | RESULTS336MAPACTION | Silviculture Forest Cover (black, labelled with the polygon number) | the polygon/layer/species table, blanked as legacy |
| `GET /activity/{openingId}/{atuId}` | RESULTS337ACTIVITYMAPACTION | Activity | – (header + Completion Date, Area Treated) |
| `GET /overlay/{openingId}` | RESULTS342SPFCOVERLAYMAPACTION | forest cover, SUs, opening | – |

Every read calls `TombstoneService.requireViewable` first. The response (`MapGeoView`) carries the
legacy header, the table, one GeoJSON FeatureCollection per layer and two extents: WGS84 to fit the
map, and BC Albers for the MapView link.

- **Geometry never leaves Oracle as SDO objects.** The stored SRID is the legacy 1000003005 (BC Albers).
  SQL relabels it as EPSG 3005, then `SDO_CS.TRANSFORM(..., 4326)` and `SDO_UTIL.TO_GEOJSON` (Oracle
  12.2+) convert it. If `TO_GEOJSON` is missing, the fallback is `SDO_UTIL.TO_WKTGEOMETRY` plus a WKT
  parser in the frontend. The bounding boxes come from `SDO_GEOM.SDO_MIN/MAX_MBR_ORDINATE`. **The SQL is
  unverified** (there is no Oracle in the build).
- **336:** with no date it shows the current forest cover. With a date it shows that land status day,
  archived or current according to `RESULTS_GET_FOREST_COVER_IND`, exactly as RESULTS321 decides
  (FOREST_COVER_ARCHIVE + _GEOMETRY of the same `archive_date`, rows updated that day). The header's
  Gross Area, Operation and Date come from that day's OPENING_LAND_STATUS row, or from the latest row.
- **Errors:** a missing header gives `record.noRecord` (335, 336, 342) or
  `record.invalid:RESULTS_337_ACTIVITY_MAP,GET,<tables>` (337). Several 'A' clients give `record.toomany`.

## Frontend (`frontend/src/pages/maps`)

- Leaflet 1.9 + react-leaflet 5 (`LiveMap`, lazy-loaded). The basemap is the public BC Gov web mercator
  tile cache
  (`https://maps.gov.bc.ca/arcserver/rest/services/province/web_mercator_cache/MapServer/tile/{z}/{y}/{x}`,
  "Government of British Columbia, DataBC", max zoom 17). `VITE_BASEMAP_URL` overrides it. The Caddyfile
  CSP `img-src https://*.gov.bc.ca` already allows it.
- "Printer friendly version" opens `?mode=printer` in a new window. That view hides the shell and
  Back, and shows "Click to Print This Page", as legacy `mode=printer` did.
- **Map View** (legacy `mapviewurl.jsp`: `mapview-url` + `&extent=minX,minY,maxX,maxY` in BC Albers):
  the link appears when `VITE_MAPVIEW_URL` is set. Legacy prod used
  `https://arcmaps.gov.bc.ca/ess/hm/mapview/?runWorkflow=Startup&layerTheme=1`. The tombstone's Map View
  button is still not ported, because it needs an extent without loading a map.
- Back: 336 always returns to 320, as legacy did. 335, 337 and 342 return to the previous screen, or to
  the opening when the map was opened directly.
- The links into the maps are the tombstone SP Map, 320 Forest Cover Map, the 329 Map column, the 315
  / 316 / 317 Map "Y", the "Y" in the 301 map list (342), and 210 SP Map. Paths: `pages/maps/mapPaths.ts`.
