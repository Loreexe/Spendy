import { Fragment, useEffect, useState, type ReactNode } from "react";
import {
  BrowserRouter,
  Navigate,
  Route,
  Routes,
  useLocation,
  useParams,
} from "react-router-dom";
import { api } from "./api";
import { AuthProvider } from "./auth";
import { ToastProvider } from "./components/Toast";
import {
  AdminRoute,
  ProfileRoute,
  ProtectedRoute,
} from "./components/Guards";
import { RouteSkeleton } from "./components/PageSkeletons";
import { Layout } from "./components/Layout";
import { AdminPage } from "./pages/AdminPage";
import { AccountPage } from "./pages/AccountPage";
import { SettingsPage } from "./pages/SettingsPage";
import { AccountsPage } from "./pages/AccountsPage";
import { AutomationsPage } from "./pages/AutomationsPage";
import { DashboardPage } from "./pages/DashboardPage";
import { GroupCashPage } from "./pages/GroupCashPage";
import { GroupCreatePage } from "./pages/GroupCreatePage";
import { GroupDetailPage } from "./pages/GroupDetailPage";
import { GroupExpensePage } from "./pages/GroupExpensePage";
import { GroupMembersPage } from "./pages/GroupMembersPage";
import { GroupsPage } from "./pages/GroupsPage";
import { GroupSettlementsPage } from "./pages/GroupSettlementsPage";
import { ImportPage } from "./pages/ImportPage";
import { InvestmentsPage } from "./pages/InvestmentsPage";
import { LoginPage } from "./pages/LoginPage";
import { MovementsPage } from "./pages/MovementsPage";
import { NotFoundPage } from "./pages/NotFoundPage";
import { PendingPage } from "./pages/PendingPage";
import { RegisterPage } from "./pages/RegisterPage";
import { SavingsPage } from "./pages/SavingsPage";
import { SetupPage } from "./pages/SetupPage";
import { TrashPage } from "./pages/TrashPage";

/**
 * Cambiando gruppo la pagina si rimonta: i form non trascinano ID o valori
 * del gruppo precedente. Il Fragment con `key` non aggiunge nodi al DOM.
 */
function GroupRoute({ children }: { children: ReactNode }) {
  const { groupId } = useParams();
  return <Fragment key={groupId}>{children}</Fragment>;
}

function SetupGate({ children }: { children: ReactNode }) {
  const location = useLocation();
  const [setupRequired, setSetupRequired] = useState<boolean | null>(null);

  useEffect(() => {
    let active = true;
    api
      .setupStatus()
      .then((status) => {
        if (active) setSetupRequired(status.setup_required);
      })
      .catch(() => {
        // Backend non raggiungibile: le pagine mostrano il proprio errore.
        if (active) setSetupRequired(false);
      });
    return () => {
      active = false;
    };
  }, []);

  if (setupRequired === null) {
    return <RouteSkeleton />;
  }
  if (setupRequired && location.pathname !== "/setup") {
    return <Navigate to="/setup" replace />;
  }
  return <>{children}</>;
}

export function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <ToastProvider>
          <Layout>
          <SetupGate>
            <Routes>
              <Route path="/setup" element={<SetupPage />} />
              <Route path="/login" element={<LoginPage />} />
              <Route path="/register" element={<RegisterPage />} />
              <Route path="/pending" element={<PendingPage />} />
              <Route
                path="/"
                element={
                  <ProfileRoute>
                    <DashboardPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/accounts"
                element={
                  <ProfileRoute>
                    <AccountsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/savings"
                element={
                  <ProfileRoute>
                    <SavingsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/investments"
                element={
                  <ProfileRoute>
                    <InvestmentsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/automations"
                element={
                  <ProfileRoute>
                    <AutomationsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/movements"
                element={
                  <ProfileRoute>
                    <MovementsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups"
                element={
                  <ProfileRoute>
                    <GroupsPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/new"
                element={
                  <ProfileRoute>
                    <GroupCreatePage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupDetailPage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId/expenses/new"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupExpensePage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId/expenses/:expenseId/edit"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupExpensePage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId/settlements"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupSettlementsPage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId/cash"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupCashPage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/groups/:groupId/members"
                element={
                  <ProfileRoute>
                    <GroupRoute>
                      <GroupMembersPage />
                    </GroupRoute>
                  </ProfileRoute>
                }
              />
              <Route
                path="/import"
                element={
                  <ProfileRoute>
                    <ImportPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/trash"
                element={
                  <ProfileRoute>
                    <TrashPage />
                  </ProfileRoute>
                }
              />
              <Route
                path="/account"
                element={
                  <ProtectedRoute>
                    <AccountPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/settings"
                element={
                  <ProtectedRoute>
                    <SettingsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin"
                element={
                  <AdminRoute>
                    <AdminPage />
                  </AdminRoute>
                }
              />
              <Route path="*" element={<NotFoundPage />} />
            </Routes>
          </SetupGate>
          </Layout>
        </ToastProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}
