// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// The Bible app's page, two views: the verse of the day (with the verses around it, verses like
// it, and other days) and a search (a reference, words in quotes, or a question). The address
// brings a view back: "?date=2026-12-01" is that day's verse, "?q=worry" a search.

const el = id => document.getElementById(id)

/**
 * A path of this app, from the folder its page is served in: "/api/today" at the top of a site,
 * "/bible/api/today" behind a reverse proxy that serves the app under "/bible/".
 */
export function api(path, base = document.baseURI) {
  const url = new URL(path, base)
  return url.pathname + url.search
}

function escHtml(s) {
  return String(s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

async function getJson(path) {
  let res
  try {
    res = await fetch(api(path))
  } catch {
    throw new Error('The server can’t be reached. Try again in a moment.')
  }
  const body = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error(body.error || `Something went wrong (${res.status}).`)
  return body
}

function showError(message) {
  el('error-box').textContent = message
  el('error-box').classList.toggle('hidden', !message)
}

function show(view) {
  for (const v of ['today', 'search']) {
    el(`panel-${v}`).classList.toggle('hidden', v !== view)
    el(`tab-${v}`).classList.toggle('selected', v === view)
  }
}

/** Verses as paragraphs: each with its number, the one found marked, its modern wording under it. */
function lines(verses) {
  return verses.map(v =>
    `<p class="line${v.hit ? ' hit' : ''}"><span class="n">${escHtml(v.n)}</span>${escHtml(v.text)}` +
    (v.modern ? `<span class="modern">${escHtml(v.modern)}</span>` : '') + '</p>').join('')
}

// ── The verse of the day ─────────────────────────────────────────────────────

/** A date as the reader's own calendar has it: 2026-12-14. */
export function isoDate(d) {
  const two = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`
}

/** Noon of a day, so that a change of clocks never lands on the day before. */
const noon = iso => new Date(`${iso}T12:00:00`)

/** The day so many days after (or before) another. */
export function shift(iso, days) {
  const d = noon(iso)
  d.setDate(d.getDate() + days)
  return isoDate(d)
}

/** The reader's own date, for stepping from when no verse could be had. */
let local = ''
/** The date of the verse of the day: the server picks it once a day, in the early hours. */
let today = ''
let day = null

/** Shows a day's verse; without a date, the verse of the day. */
async function loadDay(iso = '') {
  showError('')
  show('today')
  try {
    day = await getJson(iso ? `api/today?date=${iso}` : 'api/today')
  } catch (e) {
    showError(e.message)
    return
  }
  if (!iso) today = day.date
  el('day-date').textContent = noon(day.date).toLocaleDateString('en-US', {
    weekday: 'long', year: 'numeric', month: 'long', day: 'numeric',
  })
  el('day-text').textContent = day.text
  el('day-ref').textContent = day.ref
  el('btn-chapter').textContent = `Read ${day.chapter}`
  el('btn-chapter').dataset.q = day.chapter
  el('around').innerHTML = lines(day.around)
  el('around').classList.add('hidden')
  el('likes').classList.add('hidden')
  el('btn-today').classList.toggle('hidden', day.date === today)
  history.replaceState(null, '', day.date === today ? location.pathname : `?date=${day.date}`)
}

async function like() {
  if (!day) return
  let found
  try {
    found = await getJson(`api/like?id=${day.id}`)
  } catch (e) {
    showError(e.message)
    return
  }
  el('likes').innerHTML = found.verses.map(v =>
    `<div class="card like"><p>${escHtml(v.text)}</p>` +
    `<button type="button" class="link" data-q="${escHtml(v.ref)}">${escHtml(v.ref)}</button></div>`).join('')
  el('likes').classList.remove('hidden')
}

// ── The search ───────────────────────────────────────────────────────────────

/** How a result was found, as said on its card. */
const HOW = {
  name: 'Known by this name',
  words: 'Has your words',
  modern: 'Has your words in today’s English',
  meaning: 'Close in meaning',
}

/** Said over an answer that was searched by its words alone (the search by meaning was down). */
const WORDS_ONLY = 'Searched by your words only for now: the search by meaning can’t be reached.'

function hitHtml(h) {
  const how = h.topic ? `On ${h.topic.toLowerCase()}` : HOW[h.how]
  return '<div class="card result"><div class="result-head">' +
    `<span class="result-title">${escHtml(h.title || h.ref)}</span>` +
    (h.title ? `<span class="result-ref">${escHtml(h.ref)}</span>` : '') +
    (how ? `<span class="badge">${escHtml(how)}</span>` : '') + '</div>' +
    lines(h.verses) +
    (h.more ? `<p class="more">${escHtml(h.more)}</p>` : '') +
    (h.ref === h.chapter ? '' :
      `<button type="button" class="link" data-q="${escHtml(h.chapter)}">Read ${escHtml(h.chapter)}</button>`) +
    '</div>'
}

async function search(question) {
  const q = question.trim()
  showError('')
  show('search')
  el('q').value = q
  history.replaceState(null, '', `?q=${encodeURIComponent(q)}`)
  if (!q) {
    el('results').innerHTML = ''
    el('search-status').textContent = ''
    el('modern-toggle').classList.add('hidden')
    return
  }
  el('search-status').textContent = 'Searching…'
  let found
  try {
    found = await getJson(`api/search?q=${encodeURIComponent(q)}`)
  } catch (e) {
    el('search-status').textContent = ''
    showError(e.message)
    return
  }
  el('results').innerHTML = found.hits.map(hitHtml).join('')
  el('modern-toggle').classList.toggle('hidden', !found.hits.some(h => h.verses.some(v => v.modern)))
  const nothing = found.hits.length ? '' :
    found.exact ? 'No verse has exactly those words.' :
    'Nothing found. Try other words, or a reference like John 3:16.'
  el('search-status').textContent = [found.wordsOnly ? WORDS_ONLY : '', nothing].filter(Boolean).join(' ')
  window.scrollTo(0, 0)
}

function setModern(on) {
  el('modern').checked = on
  el('results').classList.toggle('with-modern', on)
  localStorage.setItem('bible.modern', on ? '1' : '0')
}

export async function start(now = new Date()) {
  local = isoDate(now)
  el('tab-today').addEventListener('click', () => loadDay())
  el('tab-search').addEventListener('click', () => search(el('q').value))
  el('btn-around').addEventListener('click', () => el('around').classList.toggle('hidden'))
  el('btn-like').addEventListener('click', like)
  el('btn-prev').addEventListener('click', () => loadDay(shift(day ? day.date : local, -1)))
  el('btn-next').addEventListener('click', () => loadDay(shift(day ? day.date : local, 1)))
  el('btn-today').addEventListener('click', () => loadDay())
  el('modern').addEventListener('change', e => setModern(e.target.checked))
  el('search-form').addEventListener('submit', e => {
    e.preventDefault()
    search(el('q').value)
  })
  // Anything that names a place or a question searches for it: the examples, "Read Luke 15".
  document.body.addEventListener('click', e => {
    const asks = e.target.closest('[data-q]')
    if (asks) search(asks.dataset.q)
  })
  setModern(localStorage.getItem('bible.modern') === '1')

  const asked = new URLSearchParams(location.search)
  if (asked.has('q')) await search(asked.get('q'))
  else await loadDay(asked.get('date') || '')
}
