'use strict';

const byId = id => document.getElementById(id);
const form = byId('controls');
const key = byId('key');
const rows = byId('rows');
const balances = new Map();
const clock = new Intl.DateTimeFormat(undefined, {
  hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3, hourCycle: 'h23'
});
let total, ok, limited, failed, elapsed;

function showBalance() {
  byId('tokens').textContent = balances.get(key.value.trim()) ?? '—';
}

function render() {
  const completed = ok + limited + failed;
  byId('total').textContent = total;
  byId('ok').textContent = byId('successCount').textContent = ok;
  byId('limited').textContent = byId('rejectCount').textContent = limited;
  byId('failed').textContent = failed;
  byId('average').textContent = completed ? (elapsed / completed).toFixed(1) + ' ms' : '—';
  const scale = 100 / Math.max(ok + limited, 1);
  byId('green').style.width = ok * scale + '%';
  byId('red').style.width = limited * scale + '%';
  byId('empty').hidden = completed > 0;
  showBalance();
}

function clearResults() {
  total = ok = limited = failed = elapsed = 0;
  balances.clear();
  rows.replaceChildren();
  byId('progress').textContent = 'Ready · Set the interval to 0 ms for a burst.';
  render();
}

async function send(client) {
  const number = ++total;
  byId('total').textContent = total;
  const timestamp = clock.format(new Date());
  const start = performance.now();
  let status = 'Network error';
  let remaining = null;
  try {
    const response = await fetch('/api/demo', {
      headers: { 'X-API-Key': client }, cache: 'no-store', signal: AbortSignal.timeout(30000)
    });
    await response.text();
    status = response.status;
    remaining = response.headers.get('X-RateLimit-Remaining');
  } catch (error) {
    if (error.name === 'TimeoutError') status = 'Timeout';
  }
  const duration = performance.now() - start;
  elapsed += duration;
  balances.set(client, remaining);
  const row = rows.insertRow(0);
  if (status === 200) {
    ok++;
    row.className = 'good';
  } else if (status === 429) {
    limited++;
    row.className = 'bad';
  } else {
    failed++;
  }
  for (const value of [number, timestamp, status, duration.toFixed(1) + ' ms', remaining ?? '—']) {
    row.insertCell().textContent = value;
  }
  if (rows.rows.length > 500) rows.deleteRow(-1);
  render();
}

form.addEventListener('submit', async event => {
  event.preventDefault();
  const client = key.value.trim();
  if (!client) {
    key.setCustomValidity('Enter an API key.');
    key.reportValidity();
    return;
  }
  const batch = event.submitter === byId('batch');
  const count = batch ? byId('count').valueAsNumber : 1;
  const interval = byId('interval').valueAsNumber;
  const fields = form.querySelector('fieldset');
  fields.disabled = true;
  byId('progress').textContent = 'Running · ' + count + ' requested';
  try {
    const pending = [];
    for (let i = 0; i < count; i++) {
      if (i && interval) await new Promise(resolve => setTimeout(resolve, interval));
      pending.push(send(client));
    }
    await Promise.all(pending);
    byId('progress').textContent = 'Complete · ' + count + ' sent this run';
  } finally {
    fields.disabled = false;
  }
});

key.addEventListener('input', () => {
  key.setCustomValidity('');
  showBalance();
});
byId('clear').addEventListener('click', clearResults);
clearResults();
