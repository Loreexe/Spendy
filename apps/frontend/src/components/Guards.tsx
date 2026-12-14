import type { ReactNode } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../auth";
import { RouteSkeleton } from "./PageSkeletons";

export function ProtectedRoute({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth();
  const location = useLocation();

  if (loading) return <RouteSkeleton />;
  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  return <>{children}</>;
}

export function AdminRoute({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth();

  if (loading) return <RouteSkeleton />;
  if (!user) return <Navigate to="/login" replace />;
  if (!user.is_global_admin) return <Navigate to="/" replace />;
  return <>{children}</>;
}

export function ProfileRoute({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth();

  if (loading) return <RouteSkeleton />;
  if (!user) return <Navigate to="/login" replace />;
  if (user.is_global_admin) return <Navigate to="/admin" replace />;
  return <>{children}</>;
}
