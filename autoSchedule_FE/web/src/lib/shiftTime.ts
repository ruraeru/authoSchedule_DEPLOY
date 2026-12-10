import { fromMin, toMin } from './time';

/** 알바생 화면의 근무 시각 범위. 자정을 넘긴 끝("26:00")은 "다음날 02:00"으로 읽힌다(주고받는 값은 그대로 "26:00") */
export const rangeText = (start: string, end: string): string => {
  const over = toMin(end) - 1440;
  return over > 0 ? `${start}–다음날 ${fromMin(over)}` : `${start}–${end}`;
};
