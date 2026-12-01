import { useLocation, useNavigate } from 'react-router-dom';

/**
 * Legacy Back returned to the calling screen (335: `resultsFrameAction`, 337: `p_processRequest`,
 * 342: 301). In the SPA that is the previous history entry; a map opened directly (no history in
 * this app, e.g. a bookmarked or printer-view tab) falls back to `fallback`.
 */
export function useBack(fallback: () => void): () => void {
  const navigate = useNavigate();
  const location = useLocation();
  return () => {
    if (location.key && location.key !== 'default') navigate(-1);
    else fallback();
  };
}
