// Local only. Moves emails that LocalStack's SES accepted into Mailpit, where they can be read in a browser.
// LocalStack's own SMTP relay needs a paid licence. The application itself always talks to the SES API.
const SES = 'http://localstack:4566/_aws/ses';
const MAILPIT = 'http://mailpit:8025/api/v1/send';

async function relay() {
  const { messages } = await (await fetch(SES)).json();
  for (const m of messages) {
    const sent = await fetch(MAILPIT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        From: { Email: m.Source }, To: m.Destination.ToAddresses.map((Email) => ({ Email })), Subject: m.Subject, Text: m.Body.text_part,
      }),
    });
    if (!sent.ok) throw new Error(`Mailpit answered ${sent.status}`);
    await fetch(`${SES}?id=${encodeURIComponent(m.Id)}`, { method: 'DELETE' });
  }
}

for (;;) {
  await relay().catch((e) => console.error('Relay failed, will retry:', e.message));
  await new Promise((resolve) => setTimeout(resolve, 1000));
}
