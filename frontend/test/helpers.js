// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { vi } from 'vitest'

const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8')
const markup = html.slice(html.indexOf('<body>') + 6, html.indexOf('<script'))

/** The reader's clock in every test: the morning of Monday 14 December 2026. */
export const NOW = new Date(2026, 11, 14, 9, 30)

export const DAY = {
  date: '2026-12-14',
  id: 14237,
  ref: 'Psalm 23:1',
  chapter: 'Psalm 23',
  text: 'The LORD is my shepherd; I shall not want.',
  around: [
    { n: '1', text: 'The LORD is my shepherd; I shall not want.', hit: true },
    { n: '2', text: 'He maketh me to lie down in <green> pastures.', hit: false },
  ],
  pool: 2758,
}

export const day = (date, ref = 'John 1:5') => ({ ...DAY, date, ref, text: `The verse of ${date}.` })

export const TODAY_URL = 'GET /api/today'

/** A search's answer with these hits. */
export const found = (hits, exact = false) => ({ kind: 'search', exact, hits })

export const searchUrl = q => `GET /api/search?q=${encodeURIComponent(q)}`

/** A fetch Response stand-in. */
export function reply(body, { status = 200 } = {}) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: () => (body instanceof Error ? Promise.reject(body) : Promise.resolve(body)),
  }
}

/**
 * Fresh page + fresh module state, at the address "/" + search. `routes` maps "GET path" to a
 * reply, an Error (the fetch fails) or an array of those used in turn (the last one repeats).
 * Today's verse is answered unless a route says otherwise.
 */
export async function boot(routes = {}, search = '') {
  document.body.innerHTML = markup
  history.replaceState(null, '', `/${search}`)
  window.scrollTo = vi.fn()
  const all = { [TODAY_URL]: reply(DAY), ...routes }
  const turns = {}
  const fetchMock = vi.fn(async url => {
    const key = `GET ${url}`
    if (!(key in all)) throw new Error(`unexpected fetch ${key}`)
    let r = all[key]
    if (Array.isArray(r)) {
      turns[key] = turns[key] ?? 0
      r = r[Math.min(turns[key]++, r.length - 1)]
    }
    if (r instanceof Error) throw r
    return r
  })
  vi.stubGlobal('fetch', fetchMock)
  vi.resetModules()
  const app = await import('../src/app.js')
  await app.start(NOW)
  return { app, fetchMock }
}

export const $ = id => document.getElementById(id)
export const visible = id => !$(id).classList.contains('hidden')
export const text = id => $(id).textContent

/** Lets pending promise callbacks run. */
export const flush = async () => {
  for (let i = 0; i < 20; i++) await Promise.resolve()
}

/** Clicks something and waits for what it starts. */
export async function click(target) {
  (typeof target === 'string' ? $(target) : target).click()
  await flush()
}

/** Types a question and sends the form. */
export async function ask(q) {
  $('q').value = q
  $('search-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  await flush()
}
