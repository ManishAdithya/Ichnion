import { animate, useReducedMotion } from 'motion/react';
import { useEffect, useRef } from 'react';

/** A number that rolls up to its value, and from the old value to the new one when it changes. */
export function Count({ value }: { value: number }) {
  const node = useRef<HTMLSpanElement>(null);
  const shown = useRef(0);
  const still = useReducedMotion();
  useEffect(() => {
    const write = (n: number) => {
      shown.current = n;
      if (node.current) node.current.textContent = Math.round(n).toLocaleString();
    };
    if (still) {
      write(value);
      return;
    }
    const run = animate(shown.current, value, { duration: 0.9, ease: [0.22, 1, 0.36, 1], onUpdate: write });
    return () => run.stop();
  }, [value, still]);
  return <span ref={node}>{value.toLocaleString()}</span>;
}
