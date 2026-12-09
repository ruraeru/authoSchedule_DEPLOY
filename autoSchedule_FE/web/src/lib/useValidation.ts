import { useMemo } from 'react';
import type { Schedule, Staff, Store } from '../types';
import { validate } from './rules';
import { datesBetween } from './time';

export function useValidation(schedule?: Schedule | null, staff?: Staff[], store?: Store, minimumWage?: number) {
  return useMemo(
    () => (schedule && staff && store ? validate(schedule, staff, minimumWage ? { ...store, minimumWage } : store, datesBetween(schedule.periodStart, schedule.periodEnd)) : null),
    [schedule, staff, store, minimumWage],
  );
}
