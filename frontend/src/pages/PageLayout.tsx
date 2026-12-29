import type { ReactNode } from 'react';
import './PageLayout.css';

interface PageLayoutProps {
  title: ReactNode;
  /** Optional breadcrumb trail rendered above the page title. */
  breadcrumb?: ReactNode;
  /** Supporting line under the title, where the screen needs one. */
  subtitle?: string;
  /** Screen-level buttons, laid out level with the title. */
  actions?: ReactNode;
  children: ReactNode;
}

/**
 * The frame a screen renders inside: the page heading (same size and spacing
 * as the search screens' headers), then the screen's own sections beneath it.
 * Ported from nr-fta's PageLayout/PageTitle. The inline padding belongs to
 * Carbon's `<Content>` (`.cds--content` in styles/_overrides.scss), so this
 * adds none, and colours come from Carbon tokens so the page follows the theme.
 */
export default function PageLayout({
  title,
  breadcrumb,
  subtitle,
  actions,
  children,
}: PageLayoutProps) {
  return (
    // A div: Carbon's <Content> (components/Layout) already renders the page's <main>.
    <div className="page-layout">
      <div className="page-layout__title-block">
        {breadcrumb ? <div className="page-layout__breadcrumb">{breadcrumb}</div> : null}
        <div className="page-layout__heading">
          <h1 className="page-layout__title">{title}</h1>
          {actions ? <div className="page-layout__actions">{actions}</div> : null}
        </div>
        {subtitle ? <p className="page-layout__subtitle">{subtitle}</p> : null}
      </div>
      <div className="page-layout__body">{children}</div>
    </div>
  );
}
