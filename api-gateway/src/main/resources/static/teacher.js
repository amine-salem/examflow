/*
 * ExamFlow - the teacher page. Owner: Amine (plan section 7 item 10).
 *
 *   POST /exams                  create
 *   POST /exams/{id}/questions   one call per question
 *   GET  /exams/{id}/events      alert + presence, exam-wide (Raid, not deployed yet)
 *   GET  /students/{id}/results  grades and their publication state
 */
'use strict';

let feedStream = null;
let feedRows = 0;

/* ------------------------------------------------------------------- the demo question set */

/**
 * Ten questions covering all three types, so one click sets up demo step 1 and the grading
 * rules are all exercised: a single-choice, a multi-choice (full marks only for exactly the
 * correct set) and a SHORT one whose accepted answer carries an accent, which only matches
 * if the normaliser strips accents as decision 7 requires.
 */
const DEMO_QUESTIONS = [
  { type: 'QCM_SINGLE', text: 'Which of these is a goal of SOA?', points: 2, choices: [
    { label: 'Loose coupling', correct: true },
    { label: 'Tight coupling', correct: false },
    { label: 'One large deployable', correct: false } ] },
  { type: 'QCM_SINGLE', text: 'Which protocol carries a WSDL contract?', points: 2, choices: [
    { label: 'SOAP', correct: true },
    { label: 'REST', correct: false },
    { label: 'gRPC', correct: false } ] },
  { type: 'QCM_SINGLE', text: 'What does gRPC use to describe its messages?', points: 2, choices: [
    { label: 'Protocol Buffers', correct: true },
    { label: 'XML Schema', correct: false },
    { label: 'JSON Schema', correct: false } ] },
  { type: 'QCM_MULTI', text: 'Which HTTP statuses does this API use for a refusal?', points: 3,
    choices: [
      { label: '403 Forbidden', correct: true },
      { label: '422 Unprocessable Content', correct: true },
      { label: '301 Moved Permanently', correct: false },
      { label: '200 OK', correct: false } ] },
  { type: 'QCM_MULTI', text: 'Which of these are idempotent in this system?', points: 3,
    choices: [
      { label: 'Saving an answer (PUT)', correct: true },
      { label: 'Handing in the exam', correct: true },
      { label: 'Creating an exam', correct: false } ] },
  { type: 'QCM_SINGLE', text: 'Where does the exam clock come from?', points: 2, choices: [
    { label: 'session-service, over gRPC', correct: true },
    { label: 'the browser', correct: false },
    { label: 'the database', correct: false } ] },
  { type: 'QCM_SINGLE', text: 'Which component does a browser talk to?', points: 2, choices: [
    { label: 'api-gateway', correct: true },
    { label: 'exam-service directly', correct: false },
    { label: 'registrar-service', correct: false } ] },
  { type: 'QCM_MULTI', text: 'What makes a 503 recoverable here?', points: 3, choices: [
    { label: 'Retry-After tells the client when to retry', correct: true },
    { label: 'The submission stays resumable', correct: true },
    { label: 'The answers are deleted', correct: false } ] },
  { type: 'SHORT', text: 'Name the architectural style this course is about (3 letters).',
    points: 2, acceptedAnswers: ['SOA', 'soa'] },
  { type: 'SHORT', text: 'Which pattern isolates a service from its dependencies?',
    points: 2, acceptedAnswers: ['ports and adapters', 'hexagonal', 'architecture hexagonale'] }
];

/* ------------------------------------------------------------------------------- creating */

async function createExam() {
  clearNotices('#createNotices');
  const opensIn = Number($('#opensIn').value) || 60;
  const windowHours = Number($('#windowHours').value) || 3;
  const now = Date.now();
  const body = {
    title: $('#title').value.trim(),
    courseCode: $('#courseCode').value.trim(),
    // Must be in the future: the API rejects a past opensAt, so an exam is PLANNED first.
    opensAt: new Date(now + opensIn * 1000).toISOString(),
    closesAt: new Date(now + windowHours * 3600 * 1000).toISOString(),
    durationMinutes: Number($('#duration').value) || 3
  };

  $('#createBtn').disabled = true;
  const res = await api.createExam(body);
  if (res.status !== 201) {
    $('#createBtn').disabled = false;
    notice('#createNotices', 'err', problemHtml(res, 'Could not create the exam.'));
    return;
  }

  const exam = res.data;
  const wanted = Math.min(Number($('#questionCount').value) || 0, DEMO_QUESTIONS.length);
  let added = 0;
  for (let i = 0; i < wanted; i++) {
    const q = await api.addQuestion(exam.id, DEMO_QUESTIONS[i]);
    if (q.status === 201) added++;
    else notice('#createNotices', 'warn',
      'Question ' + (i + 1) + ' was rejected: ' + problemHtml(q, 'unknown reason'));
  }

  $('#createBtn').disabled = false;
  store.set('examId', exam.id);
  $('#watchExamId').value = exam.id;
  showExam(exam, added, opensIn);
}

function showExam(exam, added, opensIn) {
  $('#examPanel').classList.remove('hidden');
  const box = $('#examBody');
  box.textContent = '';

  box.appendChild(el('div', { class: 'notice ok' }, [
    document.createTextNode('Created with ' + added + ' question' + (added === 1 ? '' : 's') + '. ')
  ]));

  const table = el('table');
  const body = el('tbody');
  const row = (k, v, mono) => el('tr', {}, [
    el('th', { text: k, style: 'width: 11rem; text-transform: none; letter-spacing: 0' }),
    el('td', { class: mono ? 'mono' : '', text: v })
  ]);
  body.appendChild(row('Exam id', exam.id, true));
  body.appendChild(row('Course', exam.courseCode, true));
  body.appendChild(row('Status now', exam.status));
  body.appendChild(row('Opens', fmtInstant(exam.opensAt)));
  body.appendChild(row('Closes', fmtInstant(exam.closesAt)));
  body.appendChild(row('Duration', exam.durationMinutes + ' minutes'));
  table.appendChild(body);
  box.appendChild(table);

  const links = el('p', { class: 'hint' });
  links.appendChild(document.createTextNode('Student links: '));
  ['S001', 'S002', 'S003'].forEach((s, i) => {
    if (i) links.appendChild(document.createTextNode(' | '));
    links.appendChild(el('a', {
      href: 'index.html?examId=' + encodeURIComponent(exam.id) + '&studentId=' + s,
      text: s
    }));
  });
  box.appendChild(links);

  box.appendChild(el('p', { class: 'hint',
    text: 'It opens in about ' + opensIn + 's; starting before then answers 422 ' +
          'OUTSIDE_EXAM_WINDOW, which the student page explains and retries.' }));
}

/* ---------------------------------------------------------------------------- the live feed */

/**
 * Watch the exam-wide feed.
 *
 * A plain EventSource is wrong here as a first move: GET /exams/{id}/events is not
 * implemented, an EventSource sees only an opaque error, and the reconnect loop would then
 * poll a 404 every five seconds for the length of the demo. So probe once with fetch,
 * where the status and the body are readable, and only open a stream if something answered.
 *
 * ApiExceptionHandler attaches a `code` to every error it builds, so a 404 carrying
 * EXAM_NOT_FOUND is a real unknown exam, while a bare 404 means no controller is mapped.
 */
async function watch() {
  const examId = $('#watchExamId').value.trim();
  clearNotices('#watchNotices');
  if (!examId) {
    notice('#watchNotices', 'err', 'An exam id is needed.');
    return;
  }
  store.set('examId', examId);
  if (feedStream) { feedStream.stop('SWITCHED'); feedStream = null; }

  $('#watchBtn').disabled = true;
  pill('#watchPill', 'wait', 'feed: checking');
  const url = api.examStreamUrl(examId);

  // The probe asks only for the status line, but the endpoint is an open-ended SSE stream:
  // now that it answers 200 (it used to 404), an un-aborted probe would hold a second live
  // stream open for as long as the browser kept the response body around - one extra gRPC
  // watch and one extra keep-alive thread in exam-service per click of Watch.
  const probeAbort = new AbortController();
  let probe;
  try {
    probe = await fetch(url, {
      headers: { Accept: 'text/event-stream' },
      signal: probeAbort.signal
    });
  } catch (e) {
    $('#watchBtn').disabled = false;
    pill('#watchPill', 'down', 'feed: unreachable');
    notice('#watchNotices', 'err', 'Could not reach the gateway.');
    return;
  }

  let problem = null;
  if ((probe.headers.get('Content-Type') || '').includes('problem+json')) {
    // An error body is short and already complete, so it can be read before aborting.
    problem = await probe.json().catch(() => null);
  }
  // Status (and error body) in hand - drop the connection before opening the real EventSource.
  probeAbort.abort();
  $('#watchBtn').disabled = false;

  if (probe.status === 404 && !(problem && problem.code)) {
    pill('#watchPill', 'wait', 'feed: not deployed');
    notice('#watchNotices', 'info',
      'The teacher feed is not available yet: <span class="code">GET /exams/{id}/events</span> ' +
      'is not deployed (plan section 10, item 7 - owner Raid). The gateway already routes it with ' +
      '<span class="code">response-timeout: -1</span>, and this page needs no change once the ' +
      'controller lands.');
    $('#feed').textContent = '';
    $('#feed').appendChild(el('p', { class: 'empty',
      text: 'Nothing to show: no alert or presence stream exists yet.' }));
    return;
  }
  if (probe.status !== 200) {
    pill('#watchPill', 'down', 'feed: error ' + probe.status);
    notice('#watchNotices', 'err',
      problemHtml({ problem: problem, status: probe.status }, 'The feed refused the connection.'));
    return;
  }

  $('#feed').textContent = '';
  feedRows = 0;
  feedStream = openStream(url, {
    events: ['alert', 'presence'],
    onEvent: (name, data) => addFeedRow(name, data),
    onUnavailable: data => {
      const secs = (data && data.retryAfterSec) || 5;
      pill('#watchPill', 'wait', 'feed: retrying in ' + secs + 's');
    },
    onStatus: s => {
      if (s.phase === 'open') pill('#watchPill', 'live', 'feed: live');
      else if (s.phase === 'connecting') pill('#watchPill', 'wait', 'feed: connecting');
      else if (s.phase === 'waiting') pill('#watchPill', 'wait',
        'feed: retrying in ' + Math.round(s.waitMs / 1000) + 's');
    },
    onFatal: (reason, p) => {
      pill('#watchPill', 'down', 'feed: stopped');
      notice('#watchNotices', 'err', 'The feed stopped: <span class="code">' + reason +
        '</span>.' + (p && p.detail ? ' ' + p.detail : ''));
    }
  });
}

function addFeedRow(kind, d) {
  const feed = $('#feed');
  if (!feedRows) {
    feed.textContent = '';
    const head = el('thead', {}, el('tr', {}, [
      el('th', { text: 'At' }), el('th', { text: 'Event' }), el('th', { text: 'Student' }),
      el('th', { text: 'Detail' }), el('th', { text: 'Session' })
    ]));
    const table = el('table', { id: 'feedTable' }, [head, el('tbody', { id: 'feedBody' })]);
    feed.appendChild(table);
  }
  feedRows++;

  const detail = kind === 'alert'
    ? (d.kind || '?') + (d.level ? ' / ' + d.level : '')
    : (d.state || '?');
  const level = String(d.level || '').toUpperCase();
  const badgeClass = kind === 'alert'
    ? (level === 'WARNING' ? 'badge badge-warn' : 'badge badge-alert')
    : 'badge badge-presence';
  const row = el('tr', {}, [
    el('td', { class: 'mono', text: hhmmss(new Date()) }),
    el('td', {}, el('span', { class: 'tag ' + kind, text: kind })),
    el('td', { class: 'mono', text: d.studentId || '-' }),
    el('td', {}, el('span', { class: badgeClass, text: detail })),
    el('td', { class: 'mono', text: (d.sessionId || '-').slice(0, 8) })
  ]);
  const body = $('#feedBody');
  body.insertBefore(row, body.firstChild);
  while (body.children.length > 200) body.removeChild(body.lastChild);
}

/* ------------------------------------------------------------------------------- results */

async function lookup() {
  const who = $('#lookupStudent').value.trim();
  const box = $('#lookupBody');
  box.textContent = '';
  if (!who) {
    box.appendChild(el('p', { class: 'empty', text: 'A student id is needed.' }));
    return;
  }
  const res = await api.results(who);
  if (res.status !== 200 || !Array.isArray(res.data)) {
    box.appendChild(el('p', { class: 'empty', text: 'Could not load results.' }));
    return;
  }
  if (!res.data.length) {
    // An unknown student is an empty list, not a 404 - that is the contract.
    box.appendChild(el('p', { class: 'empty', text: 'No grade for ' + who + ' yet.' }));
    return;
  }
  const table = el('table', {}, [el('thead', {}, el('tr', {}, [
    el('th', { text: 'Course' }), el('th', { text: 'Exam' }),
    el('th', { text: 'Grade /20' }), el('th', { text: 'Publication' }),
    el('th', { text: 'Published at' })
  ]))]);
  const body = el('tbody');
  res.data.forEach(r => body.appendChild(el('tr', {}, [
    el('td', { class: 'mono', text: r.courseCode }),
    el('td', { text: r.examTitle }),
    el('td', { text: String(r.grade20) }),
    el('td', {}, el('span', { class: 'pill', text: r.gradeStatus })),
    el('td', { text: r.publishedAt ? fmtInstant(r.publishedAt) : '-' })
  ])));
  table.appendChild(body);
  box.appendChild(table);
}

/* ------------------------------------------------------------------------------- wire up */

$('#watchExamId').value = param('examId', '');
$('#createBtn').addEventListener('click', createExam);
$('#watchBtn').addEventListener('click', watch);
$('#lookupBtn').addEventListener('click', lookup);
$('#lookupStudent').addEventListener('keydown', e => { if (e.key === 'Enter') lookup(); });
