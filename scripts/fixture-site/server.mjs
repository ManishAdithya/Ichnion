// A small recruitment site whose text you can change, for trying Ichnion and for the end-to-end tests.
//   GET  /careers                       the page
//   PUT  /careers  (body: HTML)         replace it
//   GET  /rendered                      the same idea, but built by JavaScript in the browser
import { createServer } from 'node:http';

const page = (title, body) => `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>${title}</title></head>
<body><nav><a href="/">Home</a></nav><main>${body}</main><footer>Example Corp</footer></body></html>`;

const pages = new Map([
  ['/robots.txt', { type: 'text/plain', body: 'User-agent: *\nDisallow: /private\n' }],
  ['/private', { type: 'text/html', body: page('Private', '<p>Not for robots.</p>') }],
  ['/careers', { type: 'text/html', body: page('Example Corp careers', `<h1>Graduate Engineer Programme</h1>
<p>Applications close on January 20.</p>
<p>Candidates must have no active backlogs.</p>
<p>Minimum CGPA: 7.0</p>
<p>Open to the 2026 batch.</p>
<p>Required skills: Java, SQL</p>
<p>Location: Bengaluru</p>`) }],
  ['/rendered', { type: 'text/html', body: page('Rendered', '<div id="root"></div><script>document.getElementById("root").innerHTML = "<p>Built by JavaScript.</p>"; fetch("http://169.254.169.254/").then(() => { document.body.append("LEAK"); }, () => {});</script>') }],
]);

createServer((request, response) => {
  const path = new URL(request.url, 'http://localhost').pathname;
  if (request.method === 'PUT') {
    let body = '';
    request.setEncoding('utf8').on('data', (chunk) => { body += chunk; }).on('end', () => {
      pages.set(path, { type: 'text/html', body });
      response.writeHead(204).end();
    });
    return;
  }
  const found = pages.get(path);
  response.writeHead(found ? 200 : 404, { 'Content-Type': `${found?.type ?? 'text/plain'}; charset=utf-8` }).end(found?.body ?? 'Not found');
}).listen(8089, () => console.log('Fixture site on http://localhost:8089/careers'));
