import { useEffect, useRef } from 'react';
import JsBarcode from 'jsbarcode';

export function BarcodeSymbol({ value }: { value: string }) {
  const svgRef = useRef<SVGSVGElement>(null);
  useEffect(() => {
    if (svgRef.current) {
      JsBarcode(svgRef.current, value, { format: 'CODE128', displayValue: true, height: 56, margin: 4, fontSize: 12 });
    }
  }, [value]);
  return <svg ref={svgRef} aria-label={`Barcode ${value}`} />;
}
