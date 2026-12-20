import type { Category } from './api';

/** The patterns geologists draw for each kind of rock. Here they tell categories apart without relying on colour. */
export type Lithology = 'sandstone' | 'shale' | 'limestone' | 'siltstone';

export interface Stratum { color: string; text: 'ink' | 'chalk'; lithology: Lithology }

/** Beds from youngest to oldest. The navigation, the landing page and the 3D rock share them. */
export const STRATA = [
  { color: '#f0b7a4', text: 'ink', lithology: 'sandstone' },
  { color: '#e0786f', text: 'ink', lithology: 'siltstone' },
  { color: '#a5325f', text: 'chalk', lithology: 'shale' },
  { color: '#5c1d55', text: 'chalk', lithology: 'limestone' },
  { color: '#2e4a6e', text: 'chalk', lithology: 'shale' },
  { color: '#5b9aa0', text: 'ink', lithology: 'siltstone' },
  { color: '#c4d6c5', text: 'ink', lithology: 'sandstone' },
  { color: '#e9d9a8', text: 'ink', lithology: 'limestone' },
] as const satisfies readonly Stratum[];

export const CATEGORY_STRATUM: Record<Category, Stratum> = {
  DEADLINE: STRATA[2],
  ELIGIBILITY: STRATA[4],
  PRICE: STRATA[7],
  AVAILABILITY: STRATA[5],
  POLICY: STRATA[3],
  GENERAL: { color: '#b3abb8', text: 'ink', lithology: 'sandstone' },
};
