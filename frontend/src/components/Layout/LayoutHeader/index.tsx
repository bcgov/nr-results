import { Header, HeaderMenuButton, HeaderName, SkipToContent } from '@carbon/react';
import type { FC } from 'react';
import { Link } from 'react-router-dom';
import { LayoutHeaderPanel } from '@/components/Layout/LayoutHeaderPanel';
import { LayoutSideNav } from '@/components/Layout/LayoutSideNav';
import { useLayout } from '@/context/layout/useLayout';
import { env } from '@/env';
import LayoutHeaderGlobalBar from './LayoutHeaderGlobalBar';
import './LayoutHeader.css';

const APP_NAME =
  env.VITE_APP_NAME || 'Reporting Silviculture Updates and Land Status Tracking System';

export const LayoutHeader: FC = () => {
  const { isSideNavExpanded, toggleSideNav } = useLayout();

  return (
    <Header aria-label={APP_NAME} className="bc-header" data-testid="bc-header__header">
      <SkipToContent />
      <HeaderMenuButton
        aria-label={isSideNavExpanded ? 'Close menu' : 'Open menu'}
        aria-expanded={isSideNavExpanded}
        isActive={isSideNavExpanded}
        onClick={toggleSideNav}
      />
      {/* "RESULTS" renders in Carbon's prefix style ahead of the app name, as
          in the FSPTS header. '/' redirects to the user's landing screen. */}
      <HeaderName as={Link} to="/" prefix="RESULTS">
        {APP_NAME}
      </HeaderName>

      <LayoutHeaderGlobalBar />
      <LayoutHeaderPanel />
      <LayoutSideNav />
    </Header>
  );
};
