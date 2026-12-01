/**
 * Routes and legacy entry actions of the live map screens (RESULTS335 / 336 / 337 / 342). Kept
 * free of the map library so the screens that link here (tombstone, 301, 315, 317, 320, 329, 210)
 * do not load it.
 */
export const A335 = 'RESULTS335SPMAPACTION';
export const A336 = 'RESULTS336MAPACTION';
export const A337 = 'RESULTS337ACTIVITYMAPACTION';
export const A342 = 'RESULTS342SPFCOVERLAYMAPACTION';

/** RESULTS335 Site Plan Map (tombstone "SP Map", 210 / 345 "SP Map"). */
export const sitePlanMapPath = (openingId: number | string) =>
  `/maps/site-plan/${encodeURIComponent(String(openingId))}`;

/**
 * RESULTS336 Forest Cover Map: the current forest cover (320 "Forest Cover Map"), or the land
 * status day's (329 Map; `YYYY-MM-DD`).
 */
export const forestCoverMapPath = (openingId: number | string, landStatusDate?: string | null) => {
  const base = `/maps/forest-cover/${encodeURIComponent(String(openingId))}`;
  return landStatusDate
    ? `${base}?landStatusDate=${encodeURIComponent(landStatusDate.slice(0, 10))}`
    : base;
};

/** RESULTS337 Activity Map (315 / 317 Map link). */
export const activityMapPath = (openingId: number | string, atuId: number | string) =>
  `/maps/activity/${encodeURIComponent(String(openingId))}/${encodeURIComponent(String(atuId))}`;

/** RESULTS342 Site Plan And Forest Cover Overlay (301 map list "Y"). */
export const overlayMapPath = (openingId: number | string) =>
  `/maps/overlay/${encodeURIComponent(String(openingId))}`;
