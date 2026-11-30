import { Asleep, Light, Logout } from '@carbon/icons-react';
import { SideNavLink } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import AvatarImage from '@/components/Layout/AvatarImage';
import { useAuth } from '@/context/auth/useAuth';
import { useOrg } from '@/context/org/useOrg';
import { useTheme } from '@/context/theme/useTheme';
import { getClientName } from '@/services/clients';
import { ROLE_LABEL } from '@/context/auth/roleLabels';
import './HeaderPanelProfile.css';

// idpProvider is normalised to all-caps (authUtils.parseIdpProvider). Turn the
// values we care about into the labels the user actually expects to
// see in their profile. Anything we don't recognise falls back to the
// raw claim so we don't accidentally lie about the IDP.
const PROVIDER_LABEL: Record<string, string> = {
  IDIR: 'IDIR',
  BCEIDBUSINESS: 'Business BCeID',
};

const HeaderPanelProfile: FC = () => {
  const { theme, toggleTheme } = useTheme();
  const { user, logout } = useAuth();
  const { activeOrgClientNumber } = useOrg();
  const [orgName, setOrgName] = useState<string | null>(null);

  // Look up the active org's forest-client name once. The picker page
  // does this same enrichment via getClientName; we duplicate the call
  // here so the profile panel stays self-contained (no shared cache).
  // Bounded — one request per client number per mount.
  useEffect(() => {
    if (!activeOrgClientNumber) {
      setOrgName(null);
      return;
    }
    let cancelled = false;
    getClientName(activeOrgClientNumber)
      .then((name) => {
        if (!cancelled) setOrgName(name);
      })
      .catch(() => {
        if (!cancelled) setOrgName(null);
      });
    return () => {
      cancelled = true;
    };
  }, [activeOrgClientNumber]);

  const fullName =
    [user?.firstName, user?.lastName].filter(Boolean).join(' ').trim() || user?.displayName || '';

  const providerLabel = user?.idpProvider
    ? (PROVIDER_LABEL[user.idpProvider] ?? user.idpProvider)
    : 'IDIR';

  const roleLabel = user?.effectiveRole ? ROLE_LABEL[user.effectiveRole] : null;
  const nameWithRole = roleLabel ? `${fullName || 'User'} (${roleLabel})` : fullName || 'User';

  return (
    <div className="my-profile-container">
      <div className="user-info-section">
        <div className="user-image">
          <AvatarImage userName={fullName} size="large" />
        </div>
        <div className="user-data">
          <p className="user-name">{nameWithRole}</p>
          {user?.userName ? <p>{`${providerLabel}: ${user.userName}`}</p> : null}
          {activeOrgClientNumber ? (
            <p>{`Organization: ${activeOrgClientNumber}${orgName ? ` — ${orgName}` : ''}`}</p>
          ) : null}
          {user?.email ? <p>{`Email: ${user.email}`}</p> : null}
        </div>
      </div>
      <hr className="divisory" />
      <nav className="account-nav">
        <ul>
          <SideNavLink
            className="cursor-pointer"
            renderIcon={theme === 'g100' ? Light : Asleep}
            onClick={toggleTheme}
          >
            Change theme
          </SideNavLink>
          <SideNavLink className="cursor-pointer" renderIcon={Logout} onClick={logout}>
            Log out
          </SideNavLink>
        </ul>
      </nav>
    </div>
  );
};

export default HeaderPanelProfile;
