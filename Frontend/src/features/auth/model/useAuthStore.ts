// src/features/auth/model/useAuthStore.ts
import { create } from "zustand";
import { persist } from "zustand/middleware";

export type AuthUser = {
  userId: number;
  nickname?: string | null;
  userCode?: string;
  totalExp?: number;
  email?: string;
};

export type AuthState = {
  user: AuthUser | null;
  accessToken: string | null;
  accessTokenExpiresAt: string | null;
  setUser: (user: AuthUser) => void;
  setSession: (user: AuthUser, accessToken: string, accessTokenExpiresAt: string) => void;
  clear: () => void;
};

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      user: null,
      accessToken: null,
      accessTokenExpiresAt: null,
      setUser: (user) => set({ user }),
      setSession: (user, accessToken, accessTokenExpiresAt) =>
        set({ user, accessToken, accessTokenExpiresAt }),
      clear: () => set({ user: null, accessToken: null, accessTokenExpiresAt: null }),
    }),
    { name: "auth" },
  ),
);

export function getValidAccessToken(): string | null {
  const state = useAuthStore.getState();
  const expiresAt = state.accessTokenExpiresAt
    ? Date.parse(state.accessTokenExpiresAt)
    : Number.NaN;
  if (!state.user || !state.accessToken || !Number.isFinite(expiresAt) || expiresAt <= Date.now()) {
    if (state.user || state.accessToken || state.accessTokenExpiresAt) state.clear();
    return null;
  }
  return state.accessToken;
}

export const useIsAuthenticated = () =>
  useAuthStore((state) => {
    const expiresAt = state.accessTokenExpiresAt
      ? Date.parse(state.accessTokenExpiresAt)
      : Number.NaN;
    return Boolean(
      state.user && state.accessToken && Number.isFinite(expiresAt) && expiresAt > Date.now(),
    );
  });
