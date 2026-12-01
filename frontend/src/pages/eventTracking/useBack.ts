import { useCallback } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

/**
 * Legacy Back (backButton / back stack): return to the page that opened this one. When the page was
 * opened directly (bookmark, e-mail link: no in-app history entry), go to `fallback` instead.
 */
export function useBack(fallback: string): () => void {
  const navigate = useNavigate();
  const location = useLocation();
  const hasPrevious = location.key !== 'default';
  return useCallback(() => {
    if (hasPrevious) navigate(-1);
    else navigate(fallback);
  }, [hasPrevious, navigate, fallback]);
}
