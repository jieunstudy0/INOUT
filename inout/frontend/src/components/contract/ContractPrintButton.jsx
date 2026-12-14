import { createPortal } from 'react-dom';
import ContractDocument from './ContractDocument';

/**
 * 계약서만 A4로 인쇄하거나 PDF로 저장한다.
 * index.css의 인쇄 규칙은 80mm 영수증용이라, 인쇄하는 동안만 A4 규칙을 넣었다가 뺀다.
 */
const PRINT_CSS = `@media print {
  @page { size: A4; margin: 16mm; }
  body > *:not(.contract-print) { display: none !important; }
  body > .contract-print { display: block !important; }
  .contract-print, .contract-print * { visibility: visible !important; }
}`;

export default function ContractPrintButton({ contract, className }) {
  const print = () => {
    const style = document.createElement('style');
    style.textContent = PRINT_CSS;
    document.head.appendChild(style);
    window.addEventListener('afterprint', () => style.remove(), { once: true });
    window.print();
  };
  return (
    <>
      <button type="button" onClick={print} className={className}>인쇄 · PDF 저장</button>
      {createPortal(<div className="contract-print hidden" aria-hidden="true"><ContractDocument contract={contract} /></div>, document.body)}
    </>
  );
}
