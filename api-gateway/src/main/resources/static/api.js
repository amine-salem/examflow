/*
 * ExamFlow - shared browser helpers.
 *
 * Owner: Amine (plan section 7 item 10). Plain ES2017, no framework, no build step,
 * no CDN: the whole page is four files served by the gateway from classpath:/static/.
 *
 * Two rules this file exists to enforce:
 *
 *  1. Every URL is RELATIVE, under /api/v1. There is no CORS configuration anywhere in
 *     the repository, and none is needed: the page is served by api-gateway on the same
 *     origin it calls. One absolute http://localhost:8081/... breaks the page the moment
 *     it is opened through the gateway, and the failure looks like a network error.
 *
 *  2. Errors are branched on `problem.code`, never on `problem.detail` - contracts/errors.md
 *     says detail is human text and may change. The 14 codes are the API.
 */
'use strict';

const API = '/api/v1';

/* ------------------------------------------------------------------ small DOM helpers */

const $ = (sel, root) => (root || document).querySelector(sel);
const $$ = (sel, root) => Array.from((root || document).querySelectorAll(sel));

function el(tag, attrs, children) {
  const node = document.createElement(tag);
  Object.entries(attrs || {}).forEach(([k, v]) => {
    if (v === null || v === undefined || v === false) return;
    if (k === 'class') node.className = v;
    else if (k === 'text') node.textContent = v;
    else if (k.startsWith('on') && typeof v === 'function') node.addEventListener(k.slice(2), v);
    else node.setAttribute(k, v);
  });
  (Array.isArray(children) ? children : children ? [children] : [])
    .forEach(c => node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c));
  return node;
}

/** Local clock, for "received at" stamps only. Never used to compute remaining time. */
function hhmmss(d) {
  const p = n => String(n).padStart(2, '0');
  return p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
}

/** Server instants are ISO-8601 UTC [section 6.2]; show them in the viewer's zone. */
function fmtInstant(iso) {
  if (!iso) return '-';
  const d = new Date(iso);
  return isNaN(d) ? String(iso) : d.toLocaleString();
}

/* -------------------------------------------------------------------------- the client */

/**
 * The most recent Retry-After the server has given us, in milliseconds.
 *
 * Page-level on purpose. `EventSource` exposes neither the status code nor the response
 * headers of a failed connection, so a 503 on the stream cannot tell us its own
 * Retry-After. Every 503 the page sees anywhere - start, an answer PUT, an activity
 * flush - refreshes this, and the stream reconnect reuses the freshest number. Section 7
 * asks for "wait for Retry-After (or 5 s)"; this is how the page knows which.
 */
let retryAfterMs = 5000;

const retry = {
  get ms() { return retryAfterMs; },
  note(headerValue) {
    const secs = Number(headerValue);
    if (Number.isFinite(secs) && secs > 0) retryAfterMs = secs * 1000;
  },
  noteSeconds(secs) {
    const n = Number(secs);
    if (Number.isFinite(n) && n > 0) retryAfterMs = n * 1000;
  }
};

/**
 * One request. Resolves for every HTTP status - a 4xx is an answer, not an exception -
 * and rejects only when the network itself fails.
 *
 * @returns {Promise<{ok:boolean,status:number,data:*,problem:*,code:?string,location:?string}>}
 */
async function call(method, path, opts) {
  const o = opts || {};
  const headers = {};
  if (o.studentId) headers['X-Student-Id'] = o.studentId;
  if (o.body !== undefined) headers['Content-Type'] = 'application/json';

  const res = await fetch(API + path, {
    method,
    headers,
    body: o.body === undefined ? undefined : JSON.stringify(o.body)
  });

  const type = res.headers.get('Content-Type') || '';
  let data = null;
  if (res.status !== 204 && type.includes('json')) {
    data = await res.json().catch(() => null);
  }

  // Both 503s always carry Retry-After [errors.md]. The browser never retries a 503
  // by itself, so remembering the value is the only way the page can obey it.
  if (res.status === 503) retry.note(res.headers.get('Retry-After'));

  const isProblem = type.includes('problem+json');
  return {
    ok: res.ok,
    status: res.status,
    data: isProblem ? null : data,
    problem: isProblem ? data : null,
    // ApiExceptionHandler puts `code` on every error it produces. A 4xx WITHOUT a code
    // therefore means no handler matched - i.e. the endpoint is not deployed - which is
    // how the page tells "unknown session" (404 SESSION_NOT_FOUND) apart from
    // "this controller was never written" (bare 404). Raid's two endpoints need that.
    code: isProblem && data ? data.code || null : null,
    location: res.headers.get('Location'),
    retryAfterSec: Number(res.headers.get('Retry-After')) || null
  };
}

const api = {
  createExam: body => call('POST', '/exams', { body }),
  getExam: id => call('GET', '/exams/' + encodeURIComponent(id)),
  addQuestion: (id, body) => call('POST', '/exams/' + encodeURIComponent(id) + '/questions', { body }),
  start: (id, studentId) =>
    call('POST', '/exams/' + encodeURIComponent(id) + '/start', { studentId }),
  saveAnswer: (sid, qid, body, studentId) =>
    call('PUT', '/sessions/' + encodeURIComponent(sid) + '/answers/' + encodeURIComponent(qid),
         { body, studentId }),
  submit: (sid, studentId) =>
    call('POST', '/sessions/' + encodeURIComponent(sid) + '/submit', { studentId }),
  activity: (sid, events, studentId) =>
    call('POST', '/sessions/' + encodeURIComponent(sid) + '/activity',
         { body: { events }, studentId }),
  results: studentId => call('GET', '/students/' + encodeURIComponent(studentId) + '/results'),

  sessionStreamUrl: (sid, studentId) =>
    API + '/sessions/' + encodeURIComponent(sid) + '/events?studentId=' + encodeURIComponent(studentId),
  examStreamUrl: id => API + '/exams/' + encodeURIComponent(id) + '/events'
};

/* ----------------------------------------------------------------------- SSE with retry */

/**
 * Open an SSE stream and keep it open, reconnecting by hand.
 *
 * Section 7 item 10: "on `unavailable` or an error, wait for Retry-After (or 5 s) and
 * reconnect yourself, because the browser does not retry after a 503." Three things make
 * that harder than it sounds, and each is handled below:
 *
 *  - `EventSource` treats any non-200 as fatal: it goes to CLOSED and never retries. So
 *    reconnection has to be ours.
 *  - It exposes no status and no headers for the failed connection, so we cannot see
 *    whether this was a 503 worth retrying or a 403 that will never succeed. Hence
 *    `classify()`: one plain fetch of the same URL, whose status and Retry-After we can
 *    read. Without it a mistyped session id reconnects forever.
 *  - After `unavailable` the server calls complete(), ending the stream normally, so the
 *    browser WOULD reconnect instantly - the retry storm this is meant to replace.
 *
 * No exponential backoff, deliberately: a student whose network blipped must get their
 * clock back in five seconds, not in a minute.
 */
function openStream(url, handlers) {
  const h = handlers || {};
  let source = null;
  let timer = null;
  let stopped = false;
  let attempt = 0;

  function status(phase, extra) {
    if (h.onStatus) h.onStatus(Object.assign({ phase, attempt }, extra || {}));
  }

  function stop(reason, problem) {
    if (stopped) return;
    stopped = true;
    clearTimeout(timer);
    if (source) { source.close(); source = null; }
    status('stopped', { reason });
    if (h.onFatal) h.onFatal(reason, problem);
  }

  function schedule(ms) {
    if (stopped) return;
    clearTimeout(timer);
    // +/-10% jitter so several tabs reconnecting after one outage do not arrive together.
    const wait = Math.round(ms * (0.9 + Math.random() * 0.2));
    status('waiting', { waitMs: wait });
    timer = setTimeout(connect, wait);
  }

  /** One probe of the same URL, to recover the status and Retry-After EventSource hides. */
  async function classify() {
    const ctl = new AbortController();
    try {
      const res = await fetch(url, {
        headers: { Accept: 'text/event-stream' },
        signal: ctl.signal
      });
      const out = { status: res.status, problem: null, retryAfterSec: null };
      const ra = res.headers.get('Retry-After');
      if (ra) out.retryAfterSec = Number(ra) || null;
      if ((res.headers.get('Content-Type') || '').includes('problem+json')) {
        out.problem = await res.json().catch(() => null);
      }
      return out;
    } catch (e) {
      return { status: 0, problem: null, retryAfterSec: null };   // network, or aborted
    } finally {
      // Never drain an event-stream body here: this is a probe, not a subscription.
      ctl.abort();
    }
  }

  async function onFailure() {
    if (stopped) return;
    if (source) { source.close(); source = null; }
    attempt += 1;
    status('probing');

    const seen = await classify();
    if (stopped) return;

    if (seen.status === 403 || seen.status === 404) {
      // A contract refusal. It will not start working on its own, and reconnecting
      // would hammer it forever. Bare 404 with no code = the endpoint is not deployed.
      stop(seen.problem && seen.problem.code ? seen.problem.code : 'NOT_DEPLOYED', seen.problem);
      return;
    }
    if (seen.status === 503) {
      if (seen.retryAfterSec) retry.noteSeconds(seen.retryAfterSec);
      schedule(retry.ms);
      return;
    }
    // 200 means it is back already; anything else (0, 5xx) waits the standard delay.
    schedule(seen.status === 200 ? 500 : retry.ms);
  }

  function connect() {
    if (stopped) return;
    status('connecting');
    source = new EventSource(url);

    source.onopen = () => { attempt = 0; status('open'); };

    // `unavailable` reaches BOTH streams [section 6.5] and is always followed by the
    // server completing the stream, so treat it as the failure it is and take the
    // server's own retryAfterSec over our remembered one.
    source.addEventListener('unavailable', e => {
      const payload = parse(e);
      if (payload && payload.retryAfterSec) retry.noteSeconds(payload.retryAfterSec);
      if (h.onUnavailable) h.onUnavailable(payload);
      if (source) { source.close(); source = null; }
      schedule(retry.ms);
    });

    (h.events || []).forEach(name => {
      source.addEventListener(name, e => {
        const payload = parse(e);
        if (payload !== undefined && h.onEvent) h.onEvent(name, payload);
      });
    });

    source.onerror = () => { if (!stopped) onFailure(); };
  }

  function parse(e) {
    try {
      return JSON.parse(e.data);
    } catch (err) {
      // Every section 6.5 payload is JSON. A non-JSON body means the server sent a shape
      // the contract does not describe - report it rather than silently dropping it.
      console.warn('ExamFlow: event payload was not JSON', e.data);
      return undefined;
    }
  }

  connect();
  return { stop: reason => stop(reason || 'CLOSED_BY_PAGE', null), isStopped: () => stopped };
}

/* --------------------------------------------------------------- notices, pills, problems */

/** Prepend a notice to a container. Both pages use the same four kinds: err/warn/ok/info. */
function notice(where, kind, html) {
  const box = $(where);
  const node = el('div', { class: 'notice ' + kind });
  node.innerHTML = html;
  box.insertBefore(node, box.firstChild);
  return node;
}

function clearNotices(where) {
  $(where).textContent = '';
}

/** Set one of the small status pills. */
function pill(sel, cls, text) {
  const node = $(sel);
  if (!node) return;
  node.className = 'pill ' + cls;
  node.textContent = text;
}

/**
 * Turn a ProblemDetail into something a student or teacher can read.
 *
 * `code` is shown because it is the stable part and worth quoting in a bug report;
 * `detail` is shown because it is the human sentence. Neither page ever BRANCHES on
 * detail - contracts/errors.md is explicit that it may change.
 */
function problemHtml(res, fallback) {
  if (res.problem) {
    const code = res.problem.code ? '<span class="code">' + res.problem.code + '</span> ' : '';
    return code + (res.problem.detail || res.problem.title || fallback);
  }
  return fallback + ' (HTTP ' + res.status + ')';
}

/* ------------------------------------------------------------------------ tiny storage */

const store = {
  get(key, fallback) {
    try { const v = localStorage.getItem('examflow.' + key); return v === null ? fallback : v; }
    catch (e) { return fallback; }
  },
  set(key, value) {
    try { localStorage.setItem('examflow.' + key, value); } catch (e) { /* private mode */ }
  }
};

/** Query string first, then what we remembered, then the default. */
function param(name, fallback) {
  const v = new URLSearchParams(location.search).get(name);
  return v !== null && v !== '' ? v : store.get(name, fallback);
}
