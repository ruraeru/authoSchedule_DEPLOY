// CSV 만들기 공통 조각(급여 내보내기, 출퇴근 기록). 엑셀이 한글을 바로 읽고 수식으로 오해하지 않게 한다

const cell = (v: string | number) => {
  if (typeof v === 'number') return String(v);
  // = + - @ 탭 CR 로 시작하면 엑셀이 수식으로 읽는다(CSV 주입). 작은따옴표를 붙여 글자로 만든다
  const s = /^[=+\-@\t\r]/.test(v) ? `'${v}` : v;
  return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
};

/** 엑셀(윈도·맥)이 한글을 바로 읽도록 UTF-8 BOM + CRLF */
export const csv = (rows: (string | number)[][]) => '\uFEFF' + rows.map((row) => row.map(cell).join(',') + '\r\n').join('');

/** 급여_2027-01_매장이름.csv */
export const csvFileName = (prefix: string, month: string, storeName: string) => {
  const safe = storeName.replace(/[\\/:*?"<>|\u0000-\u001f]/g, '').trim().replace(/\s+/g, '_').replace(/^\.+|\.+$/g, '').slice(0, 40);
  return `${prefix}_${month}_${safe || '매장'}.csv`;
};

export const downloadCsv = (fileName: string, text: string) => {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  a.click();
  // 바로 지우면 사파리가 내려받기를 취소하는 일이 있다
  setTimeout(() => URL.revokeObjectURL(url), 1000);
};
