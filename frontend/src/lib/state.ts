import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { create } from 'zustand';
import { persist } from 'zustand/middleware';
import { ApiError, api, type Config, type Profile } from './api';

type Theme = 'light' | 'dark' | 'system';

export const useTheme = create<{ theme: Theme; setTheme: (theme: Theme) => void }>()(
  persist((set) => ({ theme: 'system', setTheme: (theme) => set({ theme }) }), { name: 'ichnion-theme' }),
);

/** Keeps the document in step with the chosen theme and, for "system", with the operating system. */
export function useApplyTheme() {
  const theme = useTheme((s) => s.theme);
  useEffect(() => {
    const media = matchMedia('(prefers-color-scheme: dark)');
    const apply = () => document.documentElement.classList.toggle('dark', theme === 'dark' || (theme === 'system' && media.matches));
    apply();
    media.addEventListener('change', apply);
    return () => media.removeEventListener('change', apply);
  }, [theme]);
}

export interface Toast { id: number; text: string; tone: 'success' | 'error' }

export const useToasts = create<{ toasts: Toast[]; show: (text: string, tone?: Toast['tone']) => void; dismiss: (id: number) => void }>((set) => ({
  toasts: [],
  show: (text, tone = 'success') => {
    const id = Date.now() + Math.random();
    set((s) => ({ toasts: [...s.toasts.slice(-2), { id, text, tone }] }));
    setTimeout(() => set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) })), tone === 'error' ? 8000 : 4000);
  },
  dismiss: (id) => set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) })),
}));

export const toast = (text: string) => useToasts.getState().show(text);
export const toastError = (error: unknown) =>
  useToasts.getState().show(error instanceof Error ? error.message : 'Something went wrong', 'error');

/** The signed-in user, or null for a visitor. */
export function useProfile() {
  return useQuery({
    queryKey: ['me'],
    queryFn: () => api.get<Profile>('/me').catch((e: unknown) => {
      if (e instanceof ApiError && e.status === 401) return null;
      throw e;
    }),
    staleTime: 5 * 60_000,
  });
}

export const useConfig = () => useQuery({ queryKey: ['config'], queryFn: () => api.get<Config>('/config'), staleTime: Infinity });

/** Returns a function that refreshes everything on screen after a change. */
export function useRefresh() {
  const client = useQueryClient();
  return () => client.invalidateQueries();
}
