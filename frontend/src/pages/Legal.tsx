import type { ReactNode } from 'react';

const Prose = ({ title, children }: { title: string; children: ReactNode }) => (
  <article className="mx-auto max-w-2xl space-y-4 px-4 py-12 sm:px-8 [&_h2]:pt-4 [&_h2]:text-lg [&_li]:ml-5 [&_li]:list-disc [&_p]:text-muted [&_ul]:space-y-1.5 [&_ul]:text-muted">
    <h1 className="text-3xl">{title}</h1>{children}
  </article>
);

export const Privacy = () => (
  <Prose title="Privacy policy">
    <p>This describes what the Ichnion software stores. Whoever runs this site should have it reviewed and add their contact details before opening it to the public.</p>
    <h2>What we store</h2>
    <ul>
      <li>Your name, email address and a one-way hash of your password.</li>
      <li>The pages you watch, your settings for them, and the versions we captured.</li>
      <li>For each device you sign in on: its browser description, IP address and last activity.</li>
      <li>A log of security-relevant actions, such as signing in or deleting a monitor, with the IP address used. It is kept for up to 400 days.</li>
    </ul>
    <h2>Cookies</h2>
    <p>One cookie keeps you signed in and one protects forms from forged requests. Your theme choice is stored in your browser. There is no advertising or analytics tracking.</p>
    <h2>Who can see it</h2>
    <p>Only you can see your monitors and their history. A change becomes public only if you share it. A shared record contains the changed text, dates and page address, never your name, your monitor’s name or your keywords.</p>
    <h2>How long we keep it</h2>
    <p>You choose how long history is kept, up to 365 days. Deleting a monitor or your account deletes its stored pages. The security log keeps an internal identifier without your name or email address.</p>
  </Prose>
);

export const Terms = () => (
  <Prose title="Terms of service">
    <p>These are working terms for the Ichnion software. Whoever runs this site should have them reviewed before opening it to the public.</p>
    <h2>Use it fairly</h2>
    <ul>
      <li>Watch only pages that are public and that you are allowed to access.</li>
      <li>Do not use Ichnion to overload a site, to get around a login or paywall, or to track private individuals.</li>
      <li>Share records only if you have the right to publish the text in them.</li>
    </ul>
    <h2>What we do not promise</h2>
    <ul>
      <li>Checks can be late or fail. Do not rely on Ichnion alone for a deadline that matters. Check the source.</li>
      <li>A stored version shows what our check received at that time. It is not proof of what a page said before we first saw it, or of what other visitors saw.</li>
      <li>Categories and scores come from simple rules and can be wrong. The captured text is always shown beside them.</li>
    </ul>
    <h2>Removing content</h2>
    <p>Anyone can report a public record. Moderators can remove records and refuse new ones.</p>
  </Prose>
);

export const Bot = () => (
  <Prose title="About IchnionBot">
    <p>IchnionBot fetches a public page when someone has asked Ichnion to tell them when it changes. If you run a website, this is how it behaves.</p>
    <ul>
      <li>It identifies itself as <code className="font-mono text-sm">IchnionBot</code> in the User-Agent header.</li>
      <li>It follows robots.txt, including crawl-delay up to 60 seconds, and waits between requests to the same host.</li>
      <li>It checks a page at most once an hour per person watching it, plus checks they request by hand.</li>
      <li>It stops at logins, paywalls, CAPTCHAs and blocks, and does not try to pass them.</li>
    </ul>
    <h2>Keeping it out</h2>
    <pre className="overflow-x-auto rounded-lg bg-raised p-4 font-mono text-sm">{'User-agent: IchnionBot\nDisallow: /'}</pre>
    <p>Changes to robots.txt take effect within 12 hours.</p>
  </Prose>
);
