import { FlatStrata } from '../components/Rock';
import { ButtonLink } from '../components/ui';
import { STRATA } from '../lib/strata';

const COLORS = STRATA.map((s) => s.color);

/** A fault: the beds on each side no longer line up. */
export const NotFound = () => (
  <div className="mx-auto max-w-3xl px-6 py-16 text-center">
    <div aria-hidden className="mx-auto mb-10 flex h-56 max-w-xl justify-center">
      <FlatStrata colors={COLORS} className="fault-left h-44 w-1/2" />
      <FlatStrata colors={COLORS} className="fault-right h-44 w-1/2" />
    </div>
    <h1 className="text-4xl sm:text-6xl" style={{ fontStretch: '130%' }}>Page not found</h1>
    <p className="mt-4 mb-8 text-lg text-muted">There is a fault here. The address may be mistyped, or the page may have been removed.</p>
    <ButtonLink to="/">Go to the home page</ButtonLink>
  </div>
);
