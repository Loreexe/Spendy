import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { ApiError, api, type LoginResult, type User } from "./api";
import { syncThemeFromProfile } from "./theme";

const AUTH_ERROR_CODES = new Set([
  "session_expired",
  "authentication_failed",
  "not_authenticated",
  "authentication_required",
]);

/** Solo un errore di autenticazione esplicito invalida l'utente corrente. */
function isAuthLoss(err: unknown): boolean {
  if (!(err instanceof ApiError)) return false;
  if (err.status === 401) return true;
  if (err.status === 403 && err.code === "permission_denied") return true;
  return typeof err.code === "string" && AUTH_ERROR_CODES.has(err.code);
}

interface AuthContextValue {
  user: User | null;
  loading: boolean;
  refresh: () => Promise<void>;
  login: (identifier: string, password: string) => Promise<LoginResult>;
  completeTwoFactor: (challenge: string, code: string) => Promise<void>;
  logout: () => Promise<void>;
  setUser: (user: User | null) => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const authSeq = useRef(0);

  const refresh = useCallback(async () => {
    const seq = ++authSeq.current;
    try {
      const data = await api.me();
      // Risposta arrivata dopo logout, login o un refresh più recente.
      if (authSeq.current !== seq) return;
      setUser(data.user);
      if (data.user && !data.user.is_global_admin) {
        await syncThemeFromProfile();
      }
    } catch (err) {
      if (authSeq.current !== seq) return;
      // Rete assente o 5xx non devono cancellare l'utente già autenticato.
      if (isAuthLoss(err)) setUser(null);
    }
  }, []);

  useEffect(() => {
    let active = true;
    refresh().finally(() => {
      if (active) setLoading(false);
    });
    return () => {
      active = false;
    };
  }, [refresh]);

  const login = useCallback(async (identifier: string, password: string) => {
    const data = await api.login(identifier, password);
    if ("two_factor_required" in data && data.two_factor_required) {
      return data;
    }
    authSeq.current += 1;
    setUser(data.user);
    if (!data.user.is_global_admin) {
      await syncThemeFromProfile();
    }
    return data;
  }, []);

  const completeTwoFactor = useCallback(
    async (challenge: string, code: string) => {
      const data = await api.verifyTwoFactor(challenge, code);
      authSeq.current += 1;
      setUser(data.user);
      if (!data.user.is_global_admin) {
        await syncThemeFromProfile();
      }
    },
    [],
  );

  const logout = useCallback(async () => {
    // Invalida subito eventuali refresh in volo.
    authSeq.current += 1;
    try {
      await api.logout();
    } finally {
      authSeq.current += 1;
      setUser(null);
    }
  }, []);

  const updateUser = useCallback((next: User | null) => {
    authSeq.current += 1;
    setUser(next);
  }, []);

  const value = useMemo(
    () => ({
      user,
      loading,
      refresh,
      login,
      completeTwoFactor,
      logout,
      setUser: updateUser,
    }),
    [user, loading, refresh, login, completeTwoFactor, logout, updateUser],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth deve essere usato dentro AuthProvider");
  }
  return context;
}
