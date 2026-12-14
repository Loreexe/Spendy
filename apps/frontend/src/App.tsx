import {
  Fragment,
  Suspense,
  lazy,
  useEffect,
  useState,
  type ReactNode,
} from "react";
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
const AdminPage = lazy(() =>
  import("./pages/AdminPage").then((module) => ({ default: module.AdminPage })),
);
const AccountPage = lazy(() =>
  import("./pages/AccountPage").then((module) => ({ default: module.AccountPage })),
);
const SettingsPage = lazy(() =>
  import("./pages/SettingsPage").then((module) => ({ default: module.SettingsPage })),
);
const AccountsPage = lazy(() =>
  import("./pages/AccountsPage").then((module) => ({ default: module.AccountsPage })),
);
const AutomationsPage = lazy(() =>
  import("./pages/AutomationsPage").then((module) => ({ default: module.AutomationsPage })),
);
const DashboardPage = lazy(() =>
  import("./pages/DashboardPage").then((module) => ({ default: module.DashboardPage })),
);
const GroupCashPage = lazy(() =>
  import("./pages/GroupCashPage").then((module) => ({ default: module.GroupCashPage })),
);
const GroupCreatePage = lazy(() =>
  import("./pages/GroupCreatePage").then((module) => ({ default: module.GroupCreatePage })),
);
const GroupDetailPage = lazy(() =>
  import("./pages/GroupDetailPage").then((module) => ({ default: module.GroupDetailPage })),
);
const GroupExpensePage = lazy(() =>
  import("./pages/GroupExpensePage").then((module) => ({ default: module.GroupExpensePage })),
);
const GroupMembersPage = lazy(() =>
  import("./pages/GroupMembersPage").then((module) => ({ default: module.GroupMembersPage })),
);
const GroupsPage = lazy(() =>
  import("./pages/GroupsPage").then((module) => ({ default: module.GroupsPage })),
);
const GroupSettlementsPage = lazy(() =>
  import("./pages/GroupSettlementsPage").then((module) => ({
    default: module.GroupSettlementsPage,
  })),
);
const ImportPage = lazy(() =>
  import("./pages/ImportPage").then((module) => ({ default: module.ImportPage })),
);
const InvestmentsPage = lazy(() =>
  import("./pages/InvestmentsPage").then((module) => ({ default: module.InvestmentsPage })),
);
const LoginPage = lazy(() =>
  import("./pages/LoginPage").then((module) => ({ default: module.LoginPage })),
);
const MovementsPage = lazy(() =>
  import("./pages/MovementsPage").then((module) => ({ default: module.MovementsPage })),
);
const NotFoundPage = lazy(() =>
  import("./pages/NotFoundPage").then((module) => ({ default: module.NotFoundPage })),
);
const PendingPage = lazy(() =>
  import("./pages/PendingPage").then((module) => ({ default: module.PendingPage })),
);
const RegisterPage = lazy(() =>
  import("./pages/RegisterPage").then((module) => ({ default: module.RegisterPage })),
);
const SavingsPage = lazy(() =>
  import("./pages/SavingsPage").then((module) => ({ default: module.SavingsPage })),
);
const SetupPage = lazy(() =>
  import("./pages/SetupPage").then((module) => ({ default: module.SetupPage })),
);
const TrashPage = lazy(() =>
  import("./pages/TrashPage").then((module) => ({ default: module.TrashPage })),
);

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
            <Suspense fallback={<RouteSkeleton />}>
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
            </Suspense>
          </SetupGate>
          </Layout>
        </ToastProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}
