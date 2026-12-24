import { Email } from '@carbon/icons-react';
import { SideNav, SideNavItems, SideNavLink, SideNavMenu, SideNavMenuItem } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { hasAuthority } from '@/context/auth/authUtils';
import type { ROLE_TYPE } from '@/context/auth/types';
import { useAuth } from '@/context/auth/useAuth';
import { useMe } from '@/context/me/useMe';
import { useLayout } from '@/context/layout/useLayout';
import {
  getMenuSections,
  sectionIdForPath,
  type MenuLeaf,
  type MenuSection,
} from '@/routes/routePaths';
import './LayoutSideNav.css';

import { env } from '@/env';

/** Support mailbox behind the nav's "Report an issue" link (runtime config; empty hides it). */
const SUPPORT_EMAIL = env.VITE_SUPPORT_EMAIL ?? '';

/**
 * The application's side navigation, in nr-fta's shape (one source of truth,
 * routes/routePaths.ts):
 *
 * - Expanded: each section is a collapsible SideNavMenu with an icon, holding
 *   its destinations as plain labels. The section containing the current page
 *   opens on load; the rest stay closed.
 * - Collapsed: a 48px rail with one icon per section. The icons do not
 *   navigate: clicking one expands the nav and opens that section. Hovering
 *   or focusing names the section.
 *
 * Highlighting, as nr-fta: a destination is highlighted (grey fill, blue bar,
 * bold label) only on its own page. Detail pages reached from a list (an
 * opening's tabs, an inbox item) highlight nothing. In the rail, the icon of
 * the section holding the current page is marked active.
 */
export const LayoutSideNav: FC = () => {
  const { isSideNavExpanded, openSideNav } = useLayout();
  const location = useLocation();
  const { user } = useAuth();
  const { can } = useMe();
  const hasRole = (r: string) => hasAuthority(user, r as ROLE_TYPE);

  const sections = getMenuSections(can, hasRole, user?.idpProvider === 'IDIR');

  // The section the user opened from the rail, if any. It takes precedence
  // over the route's own section so the nav expands showing what was clicked,
  // then falls back to the current page's section on the next navigation.
  const [railSectionId, setRailSectionId] = useState<string | undefined>(undefined);
  const routeSectionId = sectionIdForPath(sections, location.pathname);
  const activeSectionId = railSectionId ?? routeSectionId;

  // Once the nav is closed again, forget the rail choice so reopening follows
  // the current route rather than a stale click.
  useEffect(() => {
    if (!isSideNavExpanded) setRailSectionId(undefined);
  }, [isSideNavExpanded]);

  const renderRailSection = (section: MenuSection) => (
    <SideNavLink
      data-testid={`side-nav-rail-${section.id}`}
      key={section.id}
      as="button"
      type="button"
      onClick={() => {
        setRailSectionId(section.id);
        openSideNav();
      }}
      isActive={section.id === routeSectionId}
      renderIcon={section.icon}
    >
      {section.label}
    </SideNavLink>
  );

  const renderItem = (item: MenuLeaf) =>
    item.href !== undefined ? (
      // Another application (legacy menu links opened a new window).
      <SideNavMenuItem
        data-testid={`side-nav-link-${item.id}`}
        key={item.id}
        href={item.href}
        target="_blank"
        rel="noopener noreferrer"
      >
        <span className="side-nav-item__label" title={`${item.label} (opens in a new window)`}>
          {item.label}
        </span>
      </SideNavMenuItem>
    ) : (
      <SideNavMenuItem
        data-testid={`side-nav-link-${item.id}`}
        key={item.id}
        as={Link}
        to={item.path}
        isActive={item.path === location.pathname}
      >
        <span className="side-nav-item__label" title={item.label}>
          {item.label}
        </span>
      </SideNavMenuItem>
    );

  const renderSection = (section: MenuSection) => (
    <SideNavMenu
      data-testid={`side-nav-menu-${section.id}`}
      key={section.id}
      title={section.label}
      renderIcon={section.icon}
      defaultExpanded={section.id === activeSectionId}
      className={`side-nav-section side-nav-section--${section.id}`}
    >
      {section.items.map(renderItem)}
    </SideNavMenu>
  );

  return (
    <SideNav
      expanded
      isPersistent={false}
      isChildOfHeader
      className={`side-nav-drawer${isSideNavExpanded ? ' side-nav-drawer--open' : ''}`}
      aria-label="Main navigation"
    >
      <SideNavItems>
        {isSideNavExpanded ? sections.map(renderSection) : sections.map(renderRailSection)}
        {/* Support — pinned to the bottom of the nav regardless of how many
            role-dependent sections render above it (see the flex rules in
            LayoutSideNav.css). A plain mailto: rather than a route: it opens
            the user's own mail client with the shared mailbox pre-addressed.
            The heading is hidden in the collapsed rail, where the link's
            hover/focus tooltip carries the label instead. */}
        {SUPPORT_EMAIL ? (
          <>
            <li className="side-nav-support-heading" aria-hidden="true">
              Support
            </li>
            <SideNavLink
              data-testid="side-nav-link-email-support"
              href={`mailto:${SUPPORT_EMAIL}`}
              renderIcon={Email}
            >
              Report an issue
            </SideNavLink>
          </>
        ) : null}
      </SideNavItems>
    </SideNav>
  );
};
