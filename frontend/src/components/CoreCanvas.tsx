import { useEffect, useRef, useState } from 'react';
import { useReducedMotion } from 'motion/react';
import type { Layer, Pose, StrataCore } from '../three/StrataCore';
import { FlatStrata } from './Rock';

interface Props {
  layers: Layer[];
  pose?: Partial<Pose>;
  sway?: boolean;
  interactive?: boolean;
  className?: string;
  /** Gives the parent the engine once it runs, and null when it is gone. */
  onReady?: (core: StrataCore | null) => void;
  onHover?: (index: number | null) => void;
  onSelect?: (index: number) => void;
}

/**
 * Hosts the 3D rock. The engine is a separate download that starts after the page is usable. Without WebGL the same
 * beds are drawn flat. The canvas is decoration or a second way to reach what the page also says in text.
 */
export function CoreCanvas({ layers, pose, sway, interactive, className = '', onReady, onHover, onSelect }: Props) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const core = useRef<StrataCore | null>(null);
  const still = useReducedMotion() ?? false;
  const [failed, setFailed] = useState(false);
  const latest = useRef({ layers, pose, onReady, onHover, onSelect });
  useEffect(() => { latest.current = { layers, pose, onReady, onHover, onSelect }; });
  const key = JSON.stringify(layers);

  useEffect(() => {
    let cancelled = false;
    void Promise.all([import('../three/StrataCore'), document.fonts.load('800 100px "Mona Sans Variable"').catch(() => [])]).then(([engine]) => {
      if (cancelled || !canvas.current) return;
      if (!engine.hasWebGL()) {
        setFailed(true);
        return;
      }
      try {
        const instance = new engine.StrataCore(canvas.current, { still, sway, interactive });
        instance.onHover = (i) => latest.current.onHover?.(i);
        instance.onSelect = (i) => latest.current.onSelect?.(i);
        if (latest.current.pose) instance.setPose(latest.current.pose, true);
        instance.setLayers(latest.current.layers, true);
        core.current = instance;
        latest.current.onReady?.(instance);
      } catch {
        setFailed(true);
      }
    }, () => setFailed(true));
    return () => {
      cancelled = true;
      latest.current.onReady?.(null);
      core.current?.dispose();
      core.current = null;
    };
  }, [still, sway, interactive]);

  useEffect(() => {
    core.current?.setLayers(latest.current.layers, true);
  }, [key]);

  if (failed) return <FlatStrata colors={[...layers].reverse().map((l) => l.color)} className={className} />;
  return <canvas ref={canvas} aria-hidden className={`block touch-pan-y ${className}`} />;
}
