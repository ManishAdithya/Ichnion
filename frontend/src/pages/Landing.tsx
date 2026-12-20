import { ArrowDown, ArrowRight } from 'lucide-react';
import { type ReactNode, useRef } from 'react';
import { BeforeAfter, SideBySide } from '../components/Diff';
import { LandingRock } from '../components/Landing3D';
import { FlatStrata, LithologyPattern } from '../components/Rock';
import { ButtonLink, CategoryBadge } from '../components/ui';
import type { Category, Segment } from '../lib/api';
import { CATEGORY_LABEL } from '../lib/format';
import { useProfile } from '../lib/state';
import { CATEGORY_STRATUM, STRATA } from '../lib/strata';

/** An explanation of the interface, labelled as an example on the page. */
const EXAMPLE: Segment[] = [
  { type: 'EQUAL', oldLine: 1, newLine: 1, oldText: 'Weekend photography course', newText: 'Weekend photography course', tokens: null },
  { type: 'MODIFIED', oldLine: 2, newLine: 2, oldText: 'The fee is $120 per person.', newText: 'The fee is $95 per person.',
    tokens: [{ op: 'EQUAL', text: 'The fee is $' }, { op: 'DELETE', text: '120' }, { op: 'INSERT', text: '95' }, { op: 'EQUAL', text: ' per person.' }] },
  { type: 'MODIFIED', oldLine: 3, newLine: 3, oldText: 'Registration closes on March 3.', newText: 'Registration closes on March 10.',
    tokens: [{ op: 'EQUAL', text: 'Registration closes on March ' }, { op: 'DELETE', text: '3' }, { op: 'INSERT', text: '10' }, { op: 'EQUAL', text: '.' }] },
];

const USES = [
  ['Shops', 'Know when a price drops or something is back in stock.'],
  ['Colleges', 'Catch a moved exam, a new result or an extended admission date.'],
  ['Services', 'See when a subscription costs more, or a refund window quietly shrinks.'],
  ['Jobs', 'Job watch also reads graduation year, CGPA, backlogs, skills and deadlines.'],
  ['Anything public', 'Government notices, event pages, documentation. If it has words, it works.'],
] as const;

const LEGEND: [Exclude<Category, 'GENERAL'>, string][] = [
  ['DEADLINE', 'Dates that move, quoted before and after.'],
  ['ELIGIBILITY', 'Who may apply: age, marks, experience.'],
  ['PRICE', 'Amounts in any of the common currencies.'],
  ['AVAILABILITY', 'In stock, sold out, open, closed.'],
  ['POLICY', 'Terms, refunds and privacy wording.'],
];

/** Text beside the rock. On a phone it sits below the rock instead. */
function Chapter({ side, narrow = false, children }: { side: 'left' | 'right'; narrow?: boolean; children: ReactNode }) {
  return (
    <section className={`pointer-events-none flex min-h-dvh items-end pb-[6vh] lg:items-center lg:pb-0 ${side === 'right' ? 'lg:justify-end' : ''}`}>
      <div className={`pointer-events-auto w-full max-lg:rounded-[10px] max-lg:bg-page/90 max-lg:p-5 ${narrow ? 'lg:w-[34%]' : side === 'left' ? 'lg:w-[41%]' : 'lg:w-[46%]'}`}>{children}</div>
    </section>
  );
}

const Heading = ({ children }: { children: ReactNode }) =>
  <h2 className="text-[clamp(1.9rem,3.7vw,4.2rem)] leading-[1.04]" style={{ fontStretch: '118%', fontWeight: 800 }}>{children}</h2>;
const LEAD = 'mt-4 text-lg text-muted lg:mt-6 lg:text-xl lg:leading-relaxed';

/** What extraction ignores. These mirror the rules in ContentExtractor. */
const BRUSHED = ['Menus', 'Scripts', 'Cookie banners', 'Footers', '1,204 views', '3 minutes ago', '10:42:07'];

/** The real SHA-256 of each example sentence, so a curious reader can check them. */
const EVIDENCE = [
  ['Pro plan: $20 a month', '60706098b7f7099581472bd3507c57d232520e04d80300a559b67fbee0329e86'],
  ['Pro plan: $25 a month', '3e791a3a4f0b6922a2cf12421a878f7a08062be5a6cc9e07481a36bfaf4c64c3'],
] as const;

export function Landing() {
  const me = useProfile();
  const chapters = useRef<HTMLDivElement>(null);
  const start = me.data ? '/app/monitors/new' : '/register';
  return (
    <>
      <div ref={chapters} className="relative">
        <div className="sticky top-0 h-dvh overflow-hidden"><div aria-hidden className="contours absolute inset-0 opacity-[0.11]" /><LandingRock chapters={chapters} /></div>
        <div className="relative z-10 mx-auto -mt-[100dvh] max-w-[104rem] px-4 sm:px-8">
          <section className="pointer-events-none flex min-h-dvh items-end pb-28 lg:items-center lg:pb-0">
            <div className="pointer-events-auto w-full lg:w-[54%]">
              {/* Three beds of type, each squeezed harder than the one above it. */}
              <h1 className="text-[clamp(2.1rem,4.9vw,5.6rem)] leading-[1.02] tracking-[-0.035em]">
                {['Know what changed,', 'when it changed,', 'and why it matters.'].map((line, i) => (
                  <span key={line} className="block">
                    <span className="pressed squeeze-self" style={{ '--i': i, '--width': `${[118, 100, 84][i]}%`, fontWeight: [850, 700, 500][i] } as React.CSSProperties}>{line}</span>{' '}
                  </span>
                ))}
              </h1>
              <p className="mt-6 max-w-xl text-lg text-muted lg:text-xl lg:leading-relaxed">
                The web leaves no record of what it used to say. Ichnion does. It checks the pages you choose and keeps every version as evidence.
              </p>
              <div className="mt-7 flex flex-wrap gap-3">
                <ButtonLink to={start} className="px-6 py-3 text-base">Watch a page<ArrowRight className="size-4" aria-hidden /></ButtonLink>
                <ButtonLink to="/explore" variant="secondary" className="px-6 py-3 text-base">Explore public changes</ButtonLink>
              </div>
              <p className="mt-10 flex items-center gap-2 text-sm text-muted max-lg:hidden"><ArrowDown className="size-4" aria-hidden />Scroll to open the rock</p>
            </div>
          </section>

          <Chapter side="right" narrow>
            <Heading>Every change is a layer</Heading>
            <p className={LEAD}>When a page reads differently, Ichnion sets down a new layer on top of the last. Watch any mix of pages: shops, colleges, services, employers. The noise is brushed away first.</p>
            <ul className="mt-6 flex flex-wrap gap-2 max-lg:hidden" aria-label="Ignored on every page">
              {BRUSHED.map((b) => <li key={b} className="rounded-[6px] border border-line bg-surface px-3 py-1.5 text-muted line-through decoration-del decoration-2">{b}</li>)}
            </ul>
            <p className="mt-6 text-sm text-muted max-lg:hidden">The history beside the rock is an example.</p>
          </Chapter>
          <Chapter side="left">
            <Heading>One of them says $20&nbsp;a&nbsp;month</Heading>
            <p className={LEAD}>A price, exactly as the page stated it on the day it was checked. Most pages never mention that it used to be different.</p>
            <blockquote className="slab mt-7 max-w-xl overflow-hidden p-6 max-lg:hidden">
              <p className="text-sm text-muted">Seen on 2 December</p>
              <p className="mt-2 text-2xl font-semibold">Pro plan: <span className="rounded-[4px] bg-del-strong px-1">$20</span> a month</p>
            </blockquote>
          </Chapter>
          <Chapter side="left">
            <Heading>The one above says $25&nbsp;a&nbsp;month</Heading>
            <p className={`${LEAD} mb-6`}>That gap is the trace. Ichnion names it, quotes both sides and tells you, in the app and by email.</p>
            <div className="max-w-2xl"><BeforeAfter oldValue="$20" newValue="$25" size="lg" /></div>
            <p className="mt-4 flex items-center gap-3 text-lg font-semibold max-lg:hidden"><CategoryBadge category="PRICE" />Price modified</p>
          </Chapter>
          <Chapter side="right">
            <Heading>Don’t trust us. Read the rock.</Heading>
            <p className={LEAD}>The labels come from fixed rules, not AI. If a page is ambiguous, you see the raw text and no guess. Every change keeps both versions, the page source and a fingerprint of each.</p>
            <dl className="slab mt-7 divide-y divide-line overflow-hidden max-lg:hidden">
              {EVIDENCE.map(([text, hash]) => (
                <div key={hash} className="px-6 py-4">
                  <dt className="text-lg font-semibold">{text}</dt>
                  <dd className="mt-1 font-mono text-xs break-all text-muted">SHA-256 {hash}</dd>
                </div>
              ))}
            </dl>
          </Chapter>
        </div>
      </div>

      <section className="relative z-10 bg-surface">
        <FlatStrata colors={['#c4d6c5', '#5b9aa0', '#2e4a6e']} className="block h-14 w-full rotate-180" />
        <div className="mx-auto max-w-[104rem] px-4 py-16 sm:px-8">
          <div className="unearth">
            <Heading>Word by word</Heading>
            <p className="mt-4 max-w-2xl text-lg text-muted lg:text-xl">Compare any two versions side by side, however far apart they are.</p>
          </div>
          <figure className="unearth slab mt-8 overflow-hidden lg:text-lg">
            <SideBySide rows={EXAMPLE} oldLabel="Previous version" newLabel="Current version" />
            <figcaption className="border-t border-line px-5 py-3 text-sm text-muted">Example of a comparison, not a real page.</figcaption>
          </figure>
        </div>

        <div className="mx-auto max-w-[104rem] px-4 pb-20 sm:px-8">
          <div className="unearth">
            <Heading>For any page you care about</Heading>
          </div>
          <dl className="unearth mt-8 mb-20 border-t border-line">
            {USES.map(([name, text]) => (
              <div key={name} className="group grid gap-x-8 gap-y-1 border-b border-line py-5 transition-[padding,background-color] duration-500 ease-slide hover:bg-raised/60 lg:grid-cols-[2fr_3fr] lg:items-baseline lg:hover:px-6">
                <dt className="text-2xl font-bold lg:text-3xl"><span className="squeeze-self squeeze">{name}</span></dt>
                <dd className="text-lg text-muted lg:text-xl">{text}</dd>
              </div>
            ))}
          </dl>
          <div className="unearth">
            <Heading>A key to what it finds</Heading>
            <p className="mt-4 max-w-2xl text-lg text-muted lg:text-xl">Geologists give each kind of rock its own pattern. Ichnion gives one to each kind of change.</p>
          </div>
          <ul className="mt-8 flex flex-col gap-1 overflow-hidden rounded-[10px] lg:h-[26rem] lg:flex-row">
            {LEGEND.map(([category, text]) => {
              const { color, text: ink, lithology } = CATEGORY_STRATUM[category];
              return (
                <li key={category} style={{ background: color }}
                  className={`group relative flex min-h-36 flex-1 flex-col justify-end overflow-hidden p-5 transition-[flex-grow] duration-500 ease-slide lg:hover:grow-[2.4] ${ink === 'ink' ? 'text-[#24122b]' : 'text-[#fdf3f1]'}`}>
                  <LithologyPattern kind={lithology} className="lithology-clear opacity-40! [--clear:6.5rem] lg:[--clear:8rem]" />
                  <h3 className="relative text-2xl lg:text-3xl">{CATEGORY_LABEL[category]}</h3>
                  <p className="relative mt-1 max-w-64">{text}</p>
                </li>
              );
            })}
          </ul>
        </div>
      </section>

      <section className="relative z-10 overflow-hidden bg-[#5c1d55] text-[#fdf3f1]">
        <LithologyPattern kind="limestone" className="opacity-[0.07]!" />
        <div className="unearth relative mx-auto max-w-[104rem] px-4 py-24 text-center sm:px-8">
          <h2 className="text-[clamp(2.6rem,9vw,10rem)] leading-none tracking-[-0.035em] [word-spacing:0.08em]" style={{ fontStretch: '125%', fontWeight: 850 }}>Start the record</h2>
          <p className="mx-auto mt-5 mb-8 max-w-md text-lg">History begins the moment you add a page. What it said yesterday is already gone.</p>
          <ButtonLink to={start} variant="chalk" className="px-7 py-3.5 text-base">Watch a page<ArrowRight className="size-4" aria-hidden /></ButtonLink>
        </div>
        <div aria-hidden className="flex h-5">{STRATA.map((s) => <span key={s.color} className="flex-1" style={{ background: s.color }} />)}</div>
      </section>
    </>
  );
}
