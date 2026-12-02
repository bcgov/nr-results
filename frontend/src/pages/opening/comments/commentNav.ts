import { createContext, use } from 'react';

import { OpeningContext } from '@/context/opening/OpeningContext';

import type { CommentOwner } from './commentsApi';

/** Legacy `results.web.warning.save.success`. */
export const SAVE_SUCCESS = 'Save successful.';
/** Legacy `results.web.warning.delete.success`. */
export const DELETE_SUCCESS = 'Delete successful.';
/** Legacy confirmDelete.js. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';

/**
 * Where the comment screens live and what they are about, set by
 * `CommentRoutes` for its nested screens.
 *
 * @property base    absolute path of the comment routes (e.g. `/openings/42/inquiry/comments`)
 * @property owner   the comment owner besides the opening (source + keys)
 * @property exitTo  where Back from the first screen goes (legacy backAction)
 * @property summary the RESULTS130 summary is the first screen (opening comments)
 * @property excludeMilestone drop MILSTONE from the type list (legacy: entered from RESULTS310)
 * @property scope   outside the opening shell (project comments): the id the API calls take and whether
 *                   writes are allowed; inside the shell the opening's id and `canUpdate` are used
 */
export interface CommentNav {
  base: string;
  owner: CommentOwner;
  exitTo: string;
  summary: boolean;
  excludeMilestone: boolean;
  scope?: CommentScope;
}

/** The id the comment API calls take (the opening, or the project for PROJ) and the write fence. */
export interface CommentScope {
  openingId: number | null;
  canUpdate: boolean;
}

export const CommentNavContext = createContext<CommentNav | null>(null);

export function useCommentNav(): CommentNav {
  const nav = use(CommentNavContext);
  if (!nav) throw new Error('useCommentNav must be used inside CommentRoutes');
  return nav;
}

/** The comment screens' scope: the CommentRoutes `scope`, else the opening shell's opening. */
export function useCommentScope(): CommentScope {
  const nav = useCommentNav();
  const opening = use(OpeningContext);
  if (nav.scope) return nav.scope;
  if (!opening) throw new Error('Comment screens need the opening shell or a CommentRoutes scope');
  return { openingId: opening.openingId, canUpdate: opening.canUpdate };
}

/** Path of the RESULTS131 list for a type. */
export const listPath = (nav: CommentNav, type: string | null) =>
  `${nav.base}/list${type ? `?type=${encodeURIComponent(type)}` : ''}`;

/** Path of RESULTS132 for a comment (or `new`). */
export const editorPath = (nav: CommentNav, type: string, commentId: number | 'new') =>
  `${nav.base}/${commentId}?type=${encodeURIComponent(type)}`;
