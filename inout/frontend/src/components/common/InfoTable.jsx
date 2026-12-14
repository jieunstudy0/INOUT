/** 이름 | 값 표 (배송 상세·입고 요청 상세 왼쪽). rows: [이름, 값] — 비어 있는 줄(false·null)은 건너뛴다 */
export default function InfoTable({ rows }) {
  return (
    <table className="w-full border-t-2 border-slate-800 text-sm">
      <tbody>
        {rows.filter(Boolean).map(([label, value]) => (
          <tr key={label} className="border-b border-slate-200">
            <th scope="row" className="w-28 sm:w-32 bg-slate-50 px-4 py-3 text-left font-medium text-slate-600 align-top">{label}</th>
            <td className="px-4 py-3 text-slate-800 break-words">{value}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
