/*
 * ExamFlow - the student page. Owner: Amine (plan section 7 item 10).
 *
 * The flow, and the endpoints behind it:
 *
 *   POST /exams/{id}/start            -> sessionId, endsAt, serverTime
 *   GET  /exams/{id}                  -> the paper (never the correct answers)
 *   PUT  /sessions/{sid}/answers/{qid}-> 204, on every change
 *   GET  /sessions/{sid}/events       -> tick / warning / closed / unavailable
 *   POST /sessions/{sid}/activity     -> heartbeat, tab changes, copy, paste
 *   POST /sessions/{sid}/submit       -> status, grade20, submittedAt
 */
'use strict';

const state = {
  studentId: null,
  examId: null,
  sid: null,
  endsAt: null,
  exam: null,
  stream: null,
  /**
   * Set once the exam is genuinely over - a `closed` event, a successful submit, or a
   * 409/403 from the server. Terminal means terminal: nothing reconnects, nothing is
   * saved, and no activity is reported after it. The server is the authority on when an
   * exam has ended, never this page.
   */
  over: false,
  lastTickAt: 0,
  lastRemainingMs: null,
  /**
   * The one outage banner, reused. Held here so a reconnect can remove exactly that node:
   * `#notices` also carries the activity-not-deployed message, which stays true across a
   * reconnect, so clearing the whole container would be wrong.
   */
  outageNotice: null
};

/* ----------------------------------------------------------------------------- the clock */

/**
 * Render the remaining time.
 *
 * Section 3.4 and section 7 item 10 both say it outright: the page displays the time from
 * `tick` and NEVER counts down itself. There is deliberately no interval that decrements
 * anything - session-service's Ticker is the only clock, so every tab shows the same
 * second, and if ticks stop the number freezes instead of drifting into a comfortable lie.
 */
function paintChrono(remainingMs) {
  const total = Math.max(0, Math.floor(remainingMs / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const p = n => String(n).padStart(2, '0');
  const node = $('#chrono');
  node.textContent = h > 0 ? h + ':' + p(m) + ':' + p(s) : p(m) + ':' + p(s);
  node.classList.toggle('over', total === 0);
}

/**
 * Staleness only. This interval exists so a frozen clock is visibly frozen rather than
 * quietly wrong - it never touches the number itself.
 */
setInterval(() => {
  if (!state.sid || state.over || !state.lastTickAt) return;
  const age = Date.now() - state.lastTickAt;
  const stale = age > 10000;
  $('#chrono').classList.toggle('stale', stale);
  if (stale) {
    $('#chronoMeta').textContent =
      'clock not updating - last tick ' + Math.round(age / 1000) + 's ago';
  }
}, 1000);

/* ---------------------------------------------------------------------------- the paper */

function renderQuestions() {
  const box = $('#questions');
  box.textContent = '';
  const questions = (state.exam && state.exam.questions) || [];
  if (!questions.length) {
    box.appendChild(el('p', { class: 'empty', text: 'This exam has no questions yet.' }));
    return;
  }
  questions.forEach((q, i) => box.appendChild(renderQuestion(q, i + 1)));
}

function renderQuestion(q, number) {
  const wrap = el('div', { class: 'question', 'data-qid': q.id });
  wrap.appendChild(el('div', { class: 'qhead' }, [
    el('span', { class: 'tag', text: q.type }),
    el('span', { class: 'qtext', text: number + '. ' + q.text }),
    el('span', { class: 'points', text: q.points + (q.points === 1 ? ' point' : ' points') })
  ]));

  if (q.type === 'SHORT') {
    const input = el('input', {
      type: 'text', maxlength: '2000', id: 'q-' + q.id,
      placeholder: 'your answer', autocomplete: 'off'
    });
    // Saved as you type (debounced), and again on blur so a quick tab-out never loses
    // the last keystroke. Section 7 item 10: "save each answer as soon as it changes".
    input.addEventListener('input', () => queueSave(q.id, { text: input.value }, 400));
    input.addEventListener('blur', () => queueSave(q.id, { text: input.value }, 0));
    wrap.appendChild(input);
  } else {
    const multi = q.type === 'QCM_MULTI';
    (q.choices || []).forEach(c => {
      const id = 'c-' + c.id;
      const box = el('input', {
        type: multi ? 'checkbox' : 'radio',
        name: 'q-' + q.id,
        id: id,
        value: c.id
      });
      box.addEventListener('change', () => queueSave(q.id, { choiceIds: selected(q) }, 0));
      wrap.appendChild(el('div', { class: 'choice' }, [box, el('label', { for: id, text: c.label })]));
    });
  }

  wrap.appendChild(el('div', { class: 'save', id: 's-' + q.id }));
  return wrap;
}

function selected(q) {
  return $$('input[name="q-' + q.id + '"]')
    .filter(i => i.checked)
    .map(i => i.value);
}

/* ------------------------------------------------------------------------ saving answers */

/**
 * One in-flight PUT per question, latest-wins.
 *
 * A fast clicker can change the same question three times in a second. Firing three PUTs
 * concurrently means the server's last write is whichever response happens to land last,
 * so the stored answer can disagree with the screen. Holding only the newest pending body
 * and sending it when the previous call settles makes the final state always the one the
 * student can see.
 */
const saves = new Map();   // qid -> { timer, inFlight, pending }

function queueSave(qid, body, debounceMs) {
  if (state.over) return;
  const slot = saves.get(qid) || { timer: null, inFlight: false, pending: null };
  saves.set(qid, slot);
  clearTimeout(slot.timer);
  slot.timer = setTimeout(() => {
    slot.pending = body;
    pump(qid);
  }, debounceMs);
}

async function pump(qid) {
  const slot = saves.get(qid);
  if (!slot || slot.inFlight || slot.pending === null || state.over) return;

  const body = slot.pending;
  slot.pending = null;
  slot.inFlight = true;
  mark(qid, 'saving', 'saving...');

  let res;
  try {
    res = await api.saveAnswer(state.sid, qid, body, state.studentId);
  } catch (e) {
    slot.inFlight = false;
    mark(qid, 'failed', 'network error - will retry on your next change');
    return;
  }
  slot.inFlight = false;

  if (res.status === 204) {
    mark(qid, 'saved', 'saved ' + hhmmss(new Date()));
  } else if (res.status === 409) {
    // SESSION_CLOSED: the window shut while this was in the air. The server has the last
    // word, so stop everything rather than letting the student keep typing into nothing.
    mark(qid, 'failed', 'not saved - the session is closed');
    finish('SESSION_CLOSED', null, 'The session is closed, so answers are no longer accepted.');
    return;
  } else if (res.status === 403) {
    mark(qid, 'failed', 'not saved - this session belongs to another student');
    finish('NOT_SESSION_OWNER', null, problemHtml(res, 'This session is not yours.'));
    return;
  } else {
    mark(qid, 'failed', 'not saved: ' + (res.code || 'HTTP ' + res.status));
  }
  pump(qid);     // a newer change may have arrived while this one was in flight
}

function mark(qid, cls, text) {
  const node = $('#s-' + qid);
  if (node) { node.className = 'save ' + cls; node.textContent = text; }
}

/* ------------------------------------------------------------------- activity reporting */

/**
 * Heartbeats, tab changes and copy/paste, batched to POST /sessions/{sid}/activity.
 *
 * That endpoint is Raid's (plan section 10 item 7) and is NOT deployed yet, so this is
 * written to degrade rather than to be commented out: the moment his controller lands the
 * feature starts working with no change here. The distinction that makes it safe is that
 * ApiExceptionHandler carries a `code` on each of the 14 documented errors and deliberately
 * carries none on a path no controller claims, so a 404 WITH a code is a real "unknown
 * session" while a 404 WITHOUT one means nothing is listening on that path. That is a
 * promise the service keeps on purpose, and RestApiIntegrationTest.UnmappedPaths asserts it.
 */
const activity = {
  enabled: true,
  deployed: true,
  queue: [],
  timer: null,
  sending: false
};

function push(type) {
  if (!state.sid || state.over || !activity.enabled) return;
  activity.queue.push({ type, at: new Date().toISOString() });
  // The contract caps a batch at 50 events; drop the oldest rather than send an invalid body.
  if (activity.queue.length > 50) activity.queue.splice(0, activity.queue.length - 50);
  if (type !== 'HEARTBEAT') flushActivity();
}

async function flushActivity() {
  if (!activity.enabled || activity.sending || state.over || !activity.queue.length) return;
  activity.sending = true;
  const batch = activity.queue.slice(0, 50);

  let res;
  try {
    res = await api.activity(state.sid, batch, state.studentId);
  } catch (e) {
    activity.sending = false;          // keep the queue; the next beat retries
    return;
  }
  activity.sending = false;

  if (res.status === 204) {
    activity.queue.splice(0, batch.length);
    pill('#activityPill', 'live', 'activity: reporting');
    return;
  }
  if (res.status === 404 && !res.code) {
    // The endpoint is not deployed. Stop reporting, say so exactly once, and keep the
    // DOM listeners registered so nothing else has to change when it appears.
    activity.enabled = false;
    activity.deployed = false;
    clearInterval(activity.timer);
    pill('#activityPill', 'wait', 'activity: not deployed');
    notice('#notices', 'info',
      'Activity reporting is unavailable: <span class="code">POST /sessions/{sid}/activity</span> ' +
      'is not deployed yet (plan section 10, item 7). Tab switches and pastes are not being ' +
      'recorded, so no anti-cheat warning can arrive.');
    console.info('ExamFlow: activity endpoint absent; reporting disabled for this session.');
    return;
  }
  if (res.status === 503) {
    // Transient: session-service is down. Keep the queue and the feature; obey Retry-After.
    pill('#activityPill', 'wait', 'activity: retrying');
    return;
  }
  if (res.status === 409 || res.status === 403 || (res.status === 404 && res.code)) {
    activity.enabled = false;
    clearInterval(activity.timer);
    pill('#activityPill', 'down', 'activity: stopped');
    return;
  }
  pill('#activityPill', 'wait', 'activity: error ' + res.status);
}

function startActivity() {
  activity.timer = setInterval(() => { push('HEARTBEAT'); flushActivity(); }, 5000);
  document.addEventListener('visibilitychange',
    () => push(document.hidden ? 'TAB_HIDDEN' : 'TAB_VISIBLE'));
  document.addEventListener('copy', () => push('COPY'));
  document.addEventListener('paste', () => push('PASTE'));
  push('HEARTBEAT');
  flushActivity();
}

/* ------------------------------------------------------------------------- the live stream */

function openSessionStream() {
  state.stream = openStream(api.sessionStreamUrl(state.sid, state.studentId), {
    events: ['tick', 'warning', 'closed'],

    onEvent(name, data) {
      if (name === 'tick') {
        state.lastTickAt = Date.now();
        state.lastRemainingMs = data.remainingMs;
        paintChrono(data.remainingMs);
        $('#chrono').classList.remove('stale');
        // serverTime is in the section 6.5 payload but arrives null today:
        // session-service's Ticker never calls setServerTime on the SessionEvent envelope,
        // so the proto Timestamp is unset and the adapter maps it to null. endsAt survives
        // only because SessionEventsController refills it from SubmissionAccess. Degrade
        // rather than print 'server time -', and never fall back to the device clock: the
        // whole reason this field exists is not to trust it.
        $('#chronoMeta').textContent = data.serverTime
          ? 'server time ' + fmtInstant(data.serverTime)
          : 'ticking (server time not sent by session-service)';
        if (data.endsAt) { state.endsAt = data.endsAt; $('#endsAtOut').textContent = fmtInstant(data.endsAt); }
      } else if (name === 'warning') {
        showWarning(data);
      } else if (name === 'closed') {
        paintChrono(0);
        finish(data.reason, data.closedAt,
          'The exam is over: <span class="code">' + data.reason + '</span> at ' +
          fmtInstant(data.closedAt) + '.');
      }
    },

    onUnavailable(data) {
      const secs = (data && data.retryAfterSec) || 5;
      pill('#streamPill', 'wait', 'stream: retrying in ' + secs + 's');
      // One node, rewritten in place. `unavailable` arrives once per failed attempt, so
      // prepending a fresh notice each time would stack two dozen identical banners over a
      // two-minute outage - measured by stopping session-service, not imagined.
      const html = 'The live stream is unavailable. Reconnecting in ' + secs + 's - your ' +
        'answers are still being saved.';
      if (state.outageNotice && state.outageNotice.isConnected) {
        state.outageNotice.innerHTML = html;
      } else {
        state.outageNotice = notice('#notices', 'warn', html);
      }
    },

    onStatus(s) {
      if (state.over) return;
      if (s.phase === 'open') {
        pill('#streamPill', 'live', 'stream: live');
        // The stream is back, so retract the outage banner - and only it. Leaving it up
        // after a successful reconnect was the one visible flaw in the live outage test.
        if (state.outageNotice) { state.outageNotice.remove(); state.outageNotice = null; }
      } else if (s.phase === 'connecting') pill('#streamPill', 'wait', 'stream: connecting');
      else if (s.phase === 'waiting') pill('#streamPill', 'wait',
        'stream: retrying in ' + Math.round(s.waitMs / 1000) + 's');
      else if (s.phase === 'probing') pill('#streamPill', 'wait', 'stream: checking');
    },

    onFatal(reason, problem) {
      if (state.over) return;
      pill('#streamPill', 'down', 'stream: stopped');
      const detail = problem && problem.detail ? ' ' + problem.detail : '';
      notice('#notices', 'err',
        'The live stream stopped and will not reconnect: <span class="code">' + reason +
        '</span>.' + detail + ' Your answers are still being saved - the clock is what stopped.');
    }
  });
}

function showWarning(w) {
  const box = $('#warnings');
  if (box.querySelector('.empty')) box.textContent = '';
  const node = el('div', { class: 'notice warn' });
  node.innerHTML = '<span class="code">' + w.kind + '</span> x' + w.count + ' - ' +
    (w.message || '') + ' <span class="pill">' + hhmmss(new Date()) + '</span>';
  box.insertBefore(node, box.firstChild);
  while (box.children.length > 50) box.removeChild(box.lastChild);
}

/* ------------------------------------------------------------------------ start and finish */

async function start() {
  const studentId = $('#studentId').value.trim();
  const examId = $('#examId').value.trim();
  clearNotices('#setupNotices');
  if (!studentId || !examId) {
    notice('#setupNotices', 'err', 'Both a student id and an exam id are needed.');
    return;
  }
  store.set('studentId', studentId);
  store.set('examId', examId);
  $('#startBtn').disabled = true;

  let res;
  try {
    res = await api.start(examId, studentId);
  } catch (e) {
    $('#startBtn').disabled = false;
    notice('#setupNotices', 'err', 'Could not reach the gateway. Is it running?');
    return;
  }

  if (res.status === 201) {
    enterRoom(studentId, examId, res.data.sessionId, res.data.endsAt);
    // Remembered because a 409 on a second start returns no session id, and there is no
    // GET /sessions/{sid} in the contract: without this, one refresh after starting is
    // unrecoverable from the page.
    store.set('session.' + examId + '.' + studentId, res.data.sessionId);
    return;
  }

  $('#startBtn').disabled = false;

  if (res.status === 422) {
    // OUTSIDE_EXAM_WINDOW. Worth spelling out, because `opensAt` must be in the future
    // when an exam is created, so a freshly made exam is always PLANNED for a while.
    const exam = await api.getExam(examId);
    let when = '';
    if (exam.status === 200 && exam.data) {
      when = exam.data.status === 'PLANNED'
        ? ' It opens at ' + fmtInstant(exam.data.opensAt) + '.'
        : ' It closed at ' + fmtInstant(exam.data.closesAt) + '.';
    }
    notice('#setupNotices', 'warn', problemHtml(res, 'This exam is not open.') + when +
      ' Starting will work once it is open - try again then.');
    return;
  }

  if (res.status === 409) {
    const known = store.get('session.' + examId + '.' + studentId, null);
    if (known) {
      const node = notice('#setupNotices', 'warn',
        problemHtml(res, 'You already have a session for this exam.') + ' ');
      node.appendChild(el('button', {
        class: 'secondary',
        text: 'Resume session ' + known.slice(0, 8),
        onclick: () => { enterRoom(studentId, examId, known, null); }
      }));
    } else {
      notice('#setupNotices', 'err', problemHtml(res, 'You already have a session for this exam.') +
        ' This browser does not have its id, and the API has no endpoint to look one up.');
    }
    return;
  }

  if (res.status === 503) {
    const secs = res.retryAfterSec || 5;
    notice('#setupNotices', 'warn', problemHtml(res, 'A dependency is unavailable.') +
      ' Retrying automatically in ' + secs + 's.');
    setTimeout(() => { if (!state.sid) start(); }, secs * 1000);
    return;
  }

  notice('#setupNotices', 'err', problemHtml(res, 'Could not start the exam.'));
}

async function enterRoom(studentId, examId, sid, endsAt) {
  Object.assign(state, { studentId, examId, sid, endsAt, over: false });
  $('#setup').classList.add('hidden');
  $('#room').classList.remove('hidden');
  $('#sidOut').textContent = sid;
  $('#endsAtOut').textContent = endsAt ? fmtInstant(endsAt) : 'from the first tick';

  const paper = await api.getExam(examId);
  if (paper.status === 200) {
    state.exam = paper.data;
    renderQuestions();
  } else {
    $('#questions').textContent = '';
    notice('#notices', 'err', problemHtml(paper, 'Could not load the paper.'));
  }

  openSessionStream();
  startActivity();
  loadResults();
}

/** The single place the exam ends. Everything that stops, stops here. */
function finish(reason, closedAt, html) {
  if (state.over) return;
  state.over = true;
  if (state.stream) state.stream.stop(reason);
  clearInterval(activity.timer);
  activity.enabled = false;
  pill('#streamPill', 'down', 'stream: closed');
  pill('#activityPill', 'down', 'activity: stopped');
  $$('#questions input').forEach(i => { i.disabled = true; });
  $('#submitBtn').disabled = true;
  notice('#notices', 'ok', html);
  loadResults();
}

async function submit() {
  if (!state.sid || state.over) return;
  $('#submitBtn').disabled = true;
  const res = await api.submit(state.sid, state.studentId);

  if (res.status === 200) {
    const r = res.data;
    $('#resultPanel').classList.remove('hidden');
    $('#resultBody').textContent = '';
    $('#resultBody').appendChild(el('div', { class: 'grade', text: r.grade20 + ' / 20' }));
    $('#resultBody').appendChild(el('div', { class: 'meta',
      text: r.status + ' at ' + fmtInstant(r.submittedAt) }));
    finish(r.status, r.submittedAt, 'Handed in. Your grade is <b>' + r.grade20 + ' / 20</b>.');
    return;
  }
  $('#submitBtn').disabled = false;
  notice('#notices', 'err', problemHtml(res, 'Could not hand in.'));
}

/* --------------------------------------------------------------------------------- results */

async function loadResults() {
  const who = state.studentId || $('#studentId').value.trim();
  if (!who) return;
  const res = await api.results(who);
  const box = $('#resultsBody');
  box.textContent = '';
  if (res.status !== 200 || !Array.isArray(res.data)) {
    box.appendChild(el('p', { class: 'empty', text: 'Could not load results.' }));
    return;
  }
  if (!res.data.length) {
    box.appendChild(el('p', { class: 'empty', text: 'No grade yet for ' + who + '.' }));
    return;
  }
  const table = el('table', {}, [el('thead', {}, el('tr', {}, [
    el('th', { text: 'Course' }), el('th', { text: 'Exam' }),
    el('th', { text: 'Grade /20' }), el('th', { text: 'Publication' })
  ]))]);
  const body = el('tbody');
  res.data.forEach(r => body.appendChild(el('tr', {}, [
    el('td', { class: 'mono', text: r.courseCode }),
    el('td', { text: r.examTitle }),
    el('td', { text: String(r.grade20) }),
    el('td', {}, el('span', { class: 'pill', text: r.gradeStatus }))
  ])));
  table.appendChild(body);
  box.appendChild(table);
}

/* ------------------------------------------------------------------------------- wire up */

$('#studentId').value = param('studentId', 'S001');
$('#examId').value = param('examId', '');
$('#startBtn').addEventListener('click', start);
$('#submitBtn').addEventListener('click', submit);
$('#resultsBtn').addEventListener('click', loadResults);
$('#examId').addEventListener('keydown', e => { if (e.key === 'Enter') start(); });
