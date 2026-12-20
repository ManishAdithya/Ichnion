import {
  BufferAttribute, BufferGeometry, CanvasTexture, Color, DirectionalLight, Group, HemisphereLight, Mesh, MeshStandardMaterial,
  NeutralToneMapping, PCFShadowMap, PerspectiveCamera, PlaneGeometry, Raycaster, Scene, ShadowMaterial, SRGBColorSpace, Vector2,
  Vector3, WebGLRenderer,
} from 'three';
import type { Lithology } from '../lib/strata';

/** One bed of rock. */
export interface Layer {
  color: string;
  /** Relative to the other layers. */
  thickness: number;
  lithology: Lithology;
  /** Lines of text pressed into the top surface. */
  engraving?: string[];
}

/** Where the camera is and how far the layers are pulled apart. Offsets are fractions of the canvas. */
export interface Pose {
  yaw: number;
  pitch: number;
  distance: number;
  gap: number;
  offsetX: number;
  offsetY: number;
  /** Layer pulled out towards the viewer, and how far. */
  drawn: number | null;
  reach: number;
}

export const REST: Pose = { yaw: 0.6, pitch: 0.42, distance: 8.2, gap: 0, offsetX: 0, offsetY: 0, drawn: null, reach: 0 };

const WIDTH = 3.5;
const DEPTH = 2.5;
const HEIGHT = 2.7;
const NX = 56;
const NZ = 40;
const ROWS = 7;

class Spring {
  velocity = 0;
  target = 0;
  value: number;
  private readonly stiffness: number;
  private readonly damping: number;

  constructor(value = 0, stiffness = 110, damping = 15) {
    this.value = value;
    this.target = value;
    this.stiffness = stiffness;
    this.damping = damping;
  }

  step(dt: number): boolean {
    this.velocity += ((this.target - this.value) * this.stiffness - this.velocity * this.damping) * dt;
    this.value += this.velocity * dt;
    return Math.abs(this.velocity) > 0.0004 || Math.abs(this.target - this.value) > 0.0004;
  }

  settle() {
    this.value = this.target;
    this.velocity = 0;
  }
}

function hash(x: number, y: number): number {
  const s = Math.sin(x * 127.1 + y * 311.7) * 43758.5453;
  return s - Math.floor(s);
}

/** Smooth value noise in [-1, 1]. */
function noise(x: number, y: number): number {
  const ix = Math.floor(x);
  const iy = Math.floor(y);
  const fx = x - ix;
  const fy = y - iy;
  const u = fx * fx * (3 - 2 * fx);
  const v = fy * fy * (3 - 2 * fy);
  const top = hash(ix, iy) * (1 - u) + hash(ix + 1, iy) * u;
  const bottom = hash(ix, iy + 1) * (1 - u) + hash(ix + 1, iy + 1) * u;
  return (top * (1 - v) + bottom * v) * 2 - 1;
}

/** The folding shared by every boundary, so a layer always fits the one beneath it. */
const fold = (x: number, z: number) => 0.13 * noise(x * 0.6 + 3.1, z * 0.6 + 1.7) + 0.04 * noise(x * 1.9, z * 1.9 + 8);

/** Pushes points near the cut faces in and out, so the block looks quarried instead of extruded. */
function weather(x: number, z: number, y: number, inset: number): [number, number] {
  const ex = Math.abs(x) / (WIDTH / 2);
  const ez = Math.abs(z) / (DEPTH / 2);
  const rough = 0.05 * noise(x * 2.1 + z * 3.3, y * 5) + 0.02 * noise(x * 9 + z * 8, y * 16) + inset;
  return [x + Math.sign(x) * ex ** 10 * rough, z + Math.sign(z) * ez ** 10 * rough];
}

function buildLayer(y0: number, y1: number, r0: number, r1: number, inset: number): BufferGeometry {
  const positions: number[] = [];
  const uvs: number[] = [];
  const within: number[] = [];
  const index: number[] = [];
  const add = (x: number, y: number, z: number, u: number, v: number, t: number) => {
    const [wx, wz] = weather(x, z, y, inset);
    positions.push(wx, y, wz);
    uvs.push(u, v);
    within.push(t);
  };
  const grid = (cols: number, rows: number, flip: boolean, point: (a: number, b: number) => void) => {
    const start = positions.length / 3;
    for (let b = 0; b <= rows; b++) for (let a = 0; a <= cols; a++) point(a / cols, b / rows);
    for (let b = 0; b < rows; b++) {
      for (let a = 0; a < cols; a++) {
        const i = start + b * (cols + 1) + a;
        const j = i + cols + 1;
        if (flip) index.push(i, j, i + 1, i + 1, j, j + 1);
        else index.push(i, i + 1, j, i + 1, j + 1, j);
      }
    }
  };
  const surface = (a: number, b: number, y: number, r: number): [number, number, number] => {
    const x = (a - 0.5) * WIDTH;
    const z = (b - 0.5) * DEPTH;
    return [x, y + fold(x, z) * r, z];
  };
  grid(NX, NZ, true, (a, b) => { const [x, y, z] = surface(a, b, y1, r1); add(x, y, z, a, 1 - b, 2); });
  grid(NX / 2, NZ / 2, false, (a, b) => { const [x, y, z] = surface(a, b, y0, r0); add(x, y, z, 0, 0, 0); });
  const wall = (edge: (a: number) => [number, number], cols: number, flip: boolean) => grid(cols, ROWS, flip, (a, t) => {
    const [u, v] = edge(a);
    const [x, low, z] = surface(u, v, y0, r0);
    const high = surface(u, v, y1, r1)[1];
    add(x, low + (high - low) * t, z, 0, 0, t);
  });
  wall((a) => [a, 1], NX, false);
  wall((a) => [a, 0], NX, true);
  wall((a) => [1, a], NZ, true);
  wall((a) => [0, a], NZ, false);

  const geometry = new BufferGeometry();
  geometry.setAttribute('position', new BufferAttribute(new Float32Array(positions), 3));
  geometry.setAttribute('uv', new BufferAttribute(new Float32Array(uvs), 2));
  geometry.setAttribute('within', new BufferAttribute(new Float32Array(within), 1));
  geometry.setIndex(index);
  geometry.computeVertexNormals();
  return geometry;
}

/** Presses text into rock. The colour map fills the letters with a contrasting mineral; the bump map gives them depth. */
function engrave(lines: string[], rockColor: string, letterColor: string, blur: number): CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 2048;
  canvas.height = Math.round((2048 * DEPTH) / WIDTH);
  const g = canvas.getContext('2d') as CanvasRenderingContext2D;
  g.fillStyle = rockColor;
  g.fillRect(0, 0, canvas.width, canvas.height);
  g.filter = `blur(${blur}px)`;
  g.fillStyle = letterColor;
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  const step = canvas.height / (lines.length + 1);
  lines.forEach((line, i) => {
    let size = Math.min(330, step * 0.95);
    do {
      g.font = `800 ${size}px "Mona Sans Variable", sans-serif`;
      size -= 8;
    } while (g.measureText(line).width > canvas.width * 0.86 && size > 40);
    g.fillText(line, canvas.width / 2, step * (i + 1));
  });
  const texture = new CanvasTexture(canvas);
  texture.colorSpace = SRGBColorSpace;
  texture.anisotropy = 8;
  return texture;
}

const LITHOLOGY_INDEX: Record<Lithology, number> = { sandstone: 0, shale: 1, limestone: 2, siltstone: 3 };

function rock(layer: Layer, seed: number): MeshStandardMaterial {
  const material = new MeshStandardMaterial({ color: new Color(layer.color), roughness: 0.86, metalness: 0 });
  if (layer.engraving) {
    const { r, g, b } = new Color(layer.color);
    const dark = 0.21 * r + 0.72 * g + 0.07 * b < 0.2;
    material.color.set('#ffffff');
    material.map = engrave(layer.engraving, layer.color, dark ? '#f6cdbd' : '#3a1b35', 0.6);
    material.bumpMap = engrave(layer.engraving, '#ffffff', '#202020', 3);
    material.bumpScale = 7;
  }
  material.onBeforeCompile = (shader) => {
    shader.uniforms.uKind = { value: LITHOLOGY_INDEX[layer.lithology] };
    shader.uniforms.uSeed = { value: seed };
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nattribute float within;\nvarying float vWithin;\nvarying vec3 vRock;')
      .replace('#include <begin_vertex>', '#include <begin_vertex>\nvWithin = within;\nvRock = position;');
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', `#include <common>
        varying float vWithin;
        varying vec3 vRock;
        uniform float uKind;
        uniform float uSeed;
        float h3(vec3 p) { p = fract(p * vec3(.1031, .1030, .0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
        float n3(vec3 p) {
          vec3 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f);
          return mix(mix(mix(h3(i), h3(i + vec3(1,0,0)), f.x), mix(h3(i + vec3(0,1,0)), h3(i + vec3(1,1,0)), f.x), f.y),
                     mix(mix(h3(i + vec3(0,0,1)), h3(i + vec3(1,0,1)), f.x), mix(h3(i + vec3(0,1,1)), h3(i + vec3(1,1,1)), f.x), f.y), f.z);
        }`)
      .replace('#include <color_fragment>', `#include <color_fragment>
        {
          vec3 p = vRock + uSeed * 7.3;
          float shade = (n3(p * 2.2) - .5) * .16;                     // weathering
          shade += (h3(floor(p * 150.)) - .5) * .13;                  // grain
          if (vWithin < 1.5) {
            float along = vRock.x + vRock.z;
            float t = vWithin + (n3(vec3(along * 1.5, uSeed, 0.)) - .5) * .35;
            if (uKind < .5) {                                         // sandstone: coarse grains
              shade += smoothstep(.73, .8, n3(p * 26.)) * .2 - smoothstep(.75, .82, n3(p * 19. + 9.)) * .16;
            } else if (uKind < 1.5) {                                 // shale: fine laminations
              shade += sin(t * 42.) * .07 + sin(t * 97.) * .04;
            } else if (uKind < 2.5) {                                 // limestone: jointed blocks
              float row = floor(t * 3.);
              float joint = min(abs(fract(along * 1.6 + mod(row, 2.) * .5) - .5), .5);
              shade -= (1. - smoothstep(.0, .022, joint)) * .24 + (1. - smoothstep(.0, .07, abs(fract(t * 3.) - .5) * 2. < .93 ? 1. : 0.)) * .2;
            } else {                                                  // siltstone: wavy beds
              shade += sin((t + sin(along * 4.) * .06) * 24.) * .09;
            }
            shade -= (1. - smoothstep(0., .1, vWithin)) * .22;        // shadow line at the base
            shade += smoothstep(.93, 1., vWithin) * .1;               // worn upper edge
          }
          diffuseColor.rgb *= 1. + shade;
        }`);
  };
  return material;
}

/**
 * A block of sedimentary rock that can be dropped into place, pulled apart and turned. It draws only while
 * something is moving or the pointer is over it, so an idle page costs nothing.
 */
export class StrataCore {
  /** Called when the pointer moves onto another layer, or off the block. */
  onHover: ((index: number | null) => void) | undefined;
  onSelect: ((index: number) => void) | undefined;
  /** Called after each frame, for labels that follow the rock. */
  onFrame: (() => void) | undefined;

  private readonly canvas: HTMLCanvasElement;
  private readonly still: boolean;
  private readonly renderer: WebGLRenderer;
  private readonly scene = new Scene();
  private readonly camera = new PerspectiveCamera(32, 1, 0.1, 60);
  private readonly block = new Group();
  private readonly raycaster = new Raycaster();
  private readonly observer: ResizeObserver;
  private readonly visibility: IntersectionObserver;
  private readonly tilt = { x: new Spring(0, 60, 14), y: new Spring(0, 60, 14) };
  private meshes: Mesh[] = [];
  private rise: Spring[] = [];
  private draw: Spring[] = [];
  private hoverLift: Spring[] = [];
  private starts: number[] = [];
  private centres: number[] = [];
  private pose: Pose = { ...REST };
  private goal: Pose = { ...REST };
  private spin = 0;
  private spinVelocity = 0;
  private hovered: number | null = null;
  private pointer: Vector2 | null = null;
  private drag: { x: number; moved: number } | null = null;
  private frame = 0;
  private last = 0;
  private clock = 0;
  private visible = true;
  private sway: boolean;
  private readonly interactive: boolean;

  constructor(canvas: HTMLCanvasElement, options: { still?: boolean; sway?: boolean; interactive?: boolean } = {}) {
    this.canvas = canvas;
    this.still = options.still ?? false;
    this.sway = (options.sway ?? false) && !this.still;
    this.interactive = options.interactive ?? false;
    this.renderer = new WebGLRenderer({ canvas, alpha: true, antialias: true, powerPreference: 'low-power' });
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 1.75));
    this.renderer.toneMapping = NeutralToneMapping;
    this.renderer.toneMappingExposure = 0.98;
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = PCFShadowMap;

    const key = new DirectionalLight('#fff4e8', 2.7);
    key.position.set(4.5, 7, 4);
    key.castShadow = true;
    key.shadow.mapSize.set(1536, 1536);
    key.shadow.radius = 5;
    key.shadow.bias = -0.0006;
    key.shadow.normalBias = 0.03;
    Object.assign(key.shadow.camera, { left: -5, right: 5, top: 6, bottom: -5, near: 1, far: 22 });
    const rim = new DirectionalLight('#b9d3ff', 1.3);
    rim.position.set(-6, 3, -4);
    const ground = new Mesh(new PlaneGeometry(30, 30), new ShadowMaterial({ opacity: 0.2 }));
    ground.rotation.x = -Math.PI / 2;
    ground.position.y = -HEIGHT / 2 - 0.62;
    ground.receiveShadow = true;
    this.scene.add(new HemisphereLight('#f7f2ff', '#8d7f8a', 1.45), key, rim, ground, this.block);

    this.observer = new ResizeObserver(() => this.resize());
    this.observer.observe(canvas);
    this.visibility = new IntersectionObserver(([entry]) => {
      this.visible = entry?.isIntersecting ?? false;
      if (this.visible) this.wake();
    });
    this.visibility.observe(canvas);
    window.addEventListener('pointermove', this.move, { passive: true });
    if (this.interactive) {
      canvas.addEventListener('pointerdown', this.press);
      window.addEventListener('pointerup', this.release);
      canvas.addEventListener('pointerleave', this.leave);
    }
    this.resize();
  }

  /** Replaces the rock. With `drop`, layers fall and settle from the bottom up. */
  setLayers(layers: Layer[], drop: boolean) {
    this.clearLayers();
    const total = layers.reduce((sum, l) => sum + l.thickness, 0) || 1;
    let y = -HEIGHT / 2;
    layers.forEach((layer, i) => {
      const thickness = (layer.thickness / total) * HEIGHT;
      const geometry = buildLayer(y, y + thickness, Math.min(1, i * 0.5), Math.min(1, (i + 1) * 0.5), hash(i, 4) * 0.09 - 0.045);
      const mesh = new Mesh(geometry, rock(layer, i + 1));
      mesh.castShadow = true;
      mesh.receiveShadow = true;
      this.block.add(mesh);
      this.meshes.push(mesh);
      this.centres.push(y + thickness / 2);
      const falling = drop && !this.still;
      const rise = new Spring(falling ? 6.5 + i * 0.25 : 0, 95, 13);
      rise.target = 0;
      this.rise.push(rise);
      this.starts.push(falling ? this.clock + 0.12 + i * 0.13 : 0);
      this.draw.push(new Spring(0, 70, 15));
      this.hoverLift.push(new Spring(0, 160, 17));
      y += thickness;
    });
    this.wake();
  }

  setPose(pose: Partial<Pose>, immediate = false) {
    Object.assign(this.goal, pose);
    if (immediate || this.still) {
      Object.assign(this.pose, this.goal);
      this.applyTargets();
      if (this.still) this.draw.forEach((s) => s.settle());
    }
    this.wake();
  }

  highlight(index: number | null) {
    if (this.hovered === index) return;
    this.hovered = index;
    this.hoverLift.forEach((s, i) => { s.target = i === index ? 1 : 0; if (this.still) s.settle(); });
    this.wake();
  }

  /** Canvas position, in CSS pixels, of whichever corner of a layer is furthest right at the moment. */
  anchor(index: number): { x: number; y: number } | null {
    const mesh = this.meshes[index];
    if (!mesh) return null;
    let right: Vector3 | null = null;
    for (const [x, z] of [[1, 1], [1, -1], [-1, 1], [-1, -1]] as const) {
      const corner = mesh.localToWorld(new Vector3((x * WIDTH) / 2, this.centres[index], (z * DEPTH) / 2)).project(this.camera);
      if (!right || corner.x > right.x) right = corner;
    }
    return right && { x: ((right.x + 1) / 2) * this.canvas.clientWidth, y: ((1 - right.y) / 2) * this.canvas.clientHeight };
  }

  dispose() {
    cancelAnimationFrame(this.frame);
    this.frame = -1;
    this.observer.disconnect();
    this.visibility.disconnect();
    window.removeEventListener('pointermove', this.move);
    window.removeEventListener('pointerup', this.release);
    this.canvas.removeEventListener('pointerdown', this.press);
    this.canvas.removeEventListener('pointerleave', this.leave);
    this.clearLayers();
    this.renderer.dispose();
  }

  private clearLayers() {
    for (const mesh of this.meshes) {
      this.block.remove(mesh);
      mesh.geometry.dispose();
      const material = mesh.material as MeshStandardMaterial;
      material.map?.dispose();
      material.bumpMap?.dispose();
      material.dispose();
    }
    this.meshes = [];
    this.rise = [];
    this.draw = [];
    this.hoverLift = [];
    this.starts = [];
    this.centres = [];
    this.hovered = null;
  }

  private resize() {
    const { clientWidth: w, clientHeight: h } = this.canvas;
    if (!w || !h) return;
    this.renderer.setSize(w, h, false);
    this.camera.aspect = w / h;
    this.wake();
  }

  private readonly move = (event: PointerEvent) => {
    if (this.still && !this.interactive) return;
    if (event.pointerType === 'mouse' && !this.still) {
      this.tilt.x.target = (event.clientY / innerHeight - 0.5) * 0.12;
      this.tilt.y.target = (event.clientX / innerWidth - 0.5) * 0.3;
    }
    if (this.drag) {
      const delta = event.clientX - this.drag.x;
      this.drag.x = event.clientX;
      this.drag.moved += Math.abs(delta);
      this.spin += delta * 0.008;
      this.spinVelocity = delta * 0.4;
    }
    if (this.interactive) {
      const box = this.canvas.getBoundingClientRect();
      const inside = event.target === this.canvas;
      this.pointer = inside ? new Vector2(((event.clientX - box.left) / box.width) * 2 - 1, 1 - ((event.clientY - box.top) / box.height) * 2) : null;
    }
    this.wake();
  };

  private readonly press = (event: PointerEvent) => {
    this.drag = { x: event.clientX, moved: 0 };
    this.move(event);
  };

  private readonly release = () => {
    if (this.drag && this.drag.moved < 6 && this.hovered !== null) this.onSelect?.(this.hovered);
    this.drag = null;
  };

  private readonly leave = () => {
    this.pointer = null;
    this.hover(null);
  };

  private hover(index: number | null) {
    if (index === this.hovered) return;
    this.highlight(index);
    this.onHover?.(index);
  }

  private applyTargets() {
    this.draw.forEach((s, i) => { s.target = this.goal.drawn === i ? this.goal.reach : 0; });
  }

  private wake() {
    if (this.frame === 0 && this.visible) {
      this.last = performance.now();
      this.frame = requestAnimationFrame(this.tick);
    }
  }

  private readonly tick = (now: number) => {
    this.frame = 0;
    // Long gaps (a hidden tab) must not become one enormous physics step.
    const dt = Math.min(0.033, Math.max(0.001, (now - this.last) / 1000));
    this.last = now;
    this.clock += dt;
    let moving = this.sway || this.drag !== null;

    const ease = 1 - Math.exp(-dt * 5.5);
    for (const k of ['yaw', 'pitch', 'distance', 'gap', 'offsetX', 'offsetY'] as const) {
      const delta = this.goal[k] - this.pose[k];
      this.pose[k] += delta * ease;
      if (Math.abs(delta) > 0.0005) moving = true;
    }
    this.applyTargets();
    if (!this.drag && Math.abs(this.spinVelocity) > 0.001) {
      this.spin += this.spinVelocity * dt;
      this.spinVelocity *= Math.exp(-dt * 2.6);
      moving = true;
    }
    if (this.tilt.x.step(dt)) moving = true;
    if (this.tilt.y.step(dt)) moving = true;

    const middle = (this.meshes.length - 1) / 2;
    this.meshes.forEach((mesh, i) => {
      const rise = this.rise[i] as Spring;
      const draw = this.draw[i] as Spring;
      const lift = this.hoverLift[i] as Spring;
      if (this.clock >= (this.starts[i] ?? 0)) {
        if (rise.step(dt)) moving = true;
      } else {
        moving = true;
      }
      // Only the last little bounce may dip, or layers would pass through each other.
      const fall = Math.max(rise.value, -0.02);
      if (draw.step(dt)) moving = true;
      if (lift.step(dt)) moving = true;
      mesh.position.set(lift.value * 0.16, (i - middle) * this.pose.gap + fall, draw.value + lift.value * 0.22);
      mesh.rotation.y = Math.min(1, fall) * 0.12 * (i % 2 ? 1 : -1);
    });

    const yaw = this.pose.yaw + this.spin + this.tilt.y.value + (this.sway ? Math.sin(this.clock * 0.35) * 0.09 : 0);
    const pitch = Math.min(1.45, this.pose.pitch + this.tilt.x.value);
    // Tall, narrow screens need more distance to fit the same block.
    const distance = this.pose.distance * Math.max(1, 1.25 / this.camera.aspect);
    this.camera.position.set(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)).multiplyScalar(distance);
    this.camera.lookAt(0, 0, 0);
    const { clientWidth: w, clientHeight: h } = this.canvas;
    this.camera.setViewOffset(w, h, -this.pose.offsetX * w, -this.pose.offsetY * h, w, h);
    this.camera.updateMatrixWorld();

    if (this.interactive && !this.drag) {
      if (this.pointer) {
        this.raycaster.setFromCamera(this.pointer, this.camera);
        const hit = this.raycaster.intersectObjects(this.meshes, false)[0];
        this.hover(hit ? this.meshes.indexOf(hit.object as Mesh) : null);
      }
      this.canvas.style.cursor = this.hovered === null ? 'grab' : 'pointer';
    }
    this.renderer.render(this.scene, this.camera);
    this.onFrame?.();
    if (moving) this.wake();
  };
}

export function hasWebGL(): boolean {
  try {
    return Boolean(document.createElement('canvas').getContext('webgl2'));
  } catch {
    return false;
  }
}
