import React from 'react';
import { createRoot } from 'react-dom/client';

import App from './App';
import { AuthProvider } from './context/auth/AuthProvider';
import { NotificationProvider } from './context/notification/NotificationProvider';
import MeProvider from './context/me/MeProvider';
import OrgProvider from './context/org/OrgProvider';
import ThemeProvider from './context/theme/ThemeProvider';

import './index.scss';

const container = document.getElementById('root');
if (!container) throw new Error('Root container #root not found');

createRoot(container).render(
  <React.StrictMode>
    <AuthProvider>
      <OrgProvider>
        <MeProvider>
          <ThemeProvider>
            <NotificationProvider>
              <App />
            </NotificationProvider>
          </ThemeProvider>
        </MeProvider>
      </OrgProvider>
    </AuthProvider>
  </React.StrictMode>,
);
