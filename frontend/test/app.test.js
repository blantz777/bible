// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { describe, expect, it } from 'vitest'
import {
  $, DAY, TODAY_URL, ask, boot, click, day, found, reply, searchUrl, text, visible,
} from './helpers.js'

const OFFLINE = 'The server can’t be reached. Try again in a moment.'

describe('the verse of the day', () => {
  it('shows the verse of the day, as the server picked it', async () => {
    const { fetchMock } = await boot()
    expect(fetchMock).toHaveBeenCalledWith('/api/today')
    expect(text('day-date')).toBe('Monday, December 14, 2026')
    expect(text('day-text')).toBe(DAY.text)
    expect(text('day-ref')).toBe('Psalm 23:1')
    expect(text('btn-chapter')).toBe('Read Psalm 23')
    expect(visible('panel-today')).toBe(true)
    expect(visible('panel-search')).toBe(false)
    expect($('tab-today').classList.contains('selected')).toBe(true)
    expect($('tab-search').classList.contains('selected')).toBe(false)
    expect(visible('btn-today')).toBe(false)
    expect(visible('error-box')).toBe(false)
    expect(location.search).toBe('')
  })

  it('shows the verses around it when asked, and hides them again', async () => {
    await boot()
    expect(visible('around')).toBe(false)
    await click('btn-around')
    expect(visible('around')).toBe(true)
    const lines = [...$('around').querySelectorAll('.line')]
    expect(lines.map(l => l.textContent)).toEqual([
      '1The LORD is my shepherd; I shall not want.',
      '2He maketh me to lie down in <green> pastures.',
    ])
    expect(lines.map(l => l.classList.contains('hit'))).toEqual([true, false])
    await click('btn-around')
    expect(visible('around')).toBe(false)
  })

  it('shows verses like it, each a way into the search', async () => {
    const { fetchMock } = await boot({
      'GET /api/like?id=14237': reply({ verses: [{ ref: 'John 10:11', text: 'I am the good <shepherd>.' }] }),
      [searchUrl('John 10:11')]: reply(found([])),
    })
    expect(visible('likes')).toBe(false)
    await click('btn-like')
    expect(visible('likes')).toBe(true)
    expect($('likes').querySelector('p').textContent).toBe('I am the good <shepherd>.')
    await click($('likes').querySelector('.link'))
    expect(fetchMock).toHaveBeenLastCalledWith('/api/search?q=John%2010%3A11')
    expect(visible('panel-search')).toBe(true)
  })

  it('says so when verses like it can’t be had', async () => {
    await boot({ 'GET /api/like?id=14237': new Error('offline') })
    await click('btn-like')
    expect(text('error-box')).toBe(OFFLINE)
    expect(visible('likes')).toBe(false)
  })

  it('goes to the day before, the day after and back to today', async () => {
    const { fetchMock } = await boot({
      'GET /api/today?date=2026-12-13': reply(day('2026-12-13')),
      'GET /api/today?date=2026-12-12': reply(day('2026-12-12')),
    })
    await click('btn-around')
    await click('btn-prev')
    expect(text('day-date')).toBe('Sunday, December 13, 2026')
    expect(text('day-text')).toBe('The verse of 2026-12-13.')
    expect(location.search).toBe('?date=2026-12-13')
    expect(visible('btn-today')).toBe(true)
    expect(visible('around')).toBe(false)
    await click('btn-prev')
    expect(location.search).toBe('?date=2026-12-12')
    await click('btn-next')
    expect(location.search).toBe('?date=2026-12-13')
    await click('btn-today')
    expect(fetchMock).toHaveBeenLastCalledWith('/api/today')
    expect(location.search).toBe('')
    expect(visible('btn-today')).toBe(false)
  })

  it('brings back the day in its address', async () => {
    await boot({ 'GET /api/today?date=2026-01-31': reply(day('2026-01-31')) }, '?date=2026-01-31')
    expect(text('day-date')).toBe('Saturday, January 31, 2026')
    expect(location.search).toBe('?date=2026-01-31')
  })

  it('says so when the server can’t be reached, and still lets the reader move on', async () => {
    const { fetchMock } = await boot({
      [TODAY_URL]: new Error('offline'),
      'GET /api/today?date=2026-12-13': reply(day('2026-12-13')),
      'GET /api/today?date=2026-12-15': new Error('offline'),
    })
    expect(text('error-box')).toBe(OFFLINE)
    expect(visible('error-box')).toBe(true)
    expect(text('day-text')).toBe('')
    await click('btn-like') // no verse to be like
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await click('btn-next')
    expect(fetchMock).toHaveBeenLastCalledWith('/api/today?date=2026-12-15')
    await click('btn-prev')
    expect(text('day-text')).toBe('The verse of 2026-12-13.')
    expect(visible('error-box')).toBe(false)
  })

  it('shows the server’s own error, or its status', async () => {
    await boot({ [TODAY_URL]: [reply({ error: 'Not a date.' }, { status: 400 }), reply(new Error('not json'), { status: 500 })] })
    expect(text('error-box')).toBe('Not a date.')
    await click('btn-today')
    expect(text('error-box')).toBe('Something went wrong (500).')
  })
})

describe('the search', () => {
  const HITS = [
    {
      ref: 'Luke 15:11-32', title: 'The Prodigal <Son>', chapter: 'Luke 15', how: 'name', more: 'Goes on to Luke 15:32.',
      verses: [{ n: '11', text: 'A certain man had two sons:', hit: false }],
    },
    {
      ref: 'Matthew 6:25-34', topic: 'Worry', chapter: 'Matthew 6', how: 'topic',
      verses: [{ n: '25', text: 'Take no thought for your life.', hit: false }],
    },
    {
      ref: 'Luke 12:29', chapter: 'Luke 12', how: 'modern',
      verses: [
        { n: '28', text: 'O ye of little faith?', hit: false },
        { n: '29', text: 'Neither be ye of doubtful mind.', hit: true, modern: 'Don’t be anxious.' },
      ],
    },
    { ref: 'Psalm 56:3', chapter: 'Psalm 56', how: 'meaning', verses: [{ n: '3', text: 'What time I am afraid.', hit: true }] },
    { ref: 'Psalm 55:22', chapter: 'Psalm 55', how: 'words', verses: [{ n: '22', text: 'Cast thy burden.', hit: true }] },
  ]

  it('opens empty from its tab, and the Today tab goes back', async () => {
    const { fetchMock } = await boot()
    await click('tab-search')
    expect(visible('panel-search')).toBe(true)
    expect(visible('panel-today')).toBe(false)
    expect($('tab-search').classList.contains('selected')).toBe(true)
    expect(location.search).toBe('?q=')
    expect($('results').children).toHaveLength(0)
    expect(text('search-status')).toBe('')
    expect(visible('modern-toggle')).toBe(false)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await click('tab-today')
    expect(visible('panel-today')).toBe(true)
    expect(location.search).toBe('')
  })

  it('shows what a question finds, each result saying how it was found', async () => {
    const { fetchMock } = await boot({ [searchUrl('worry')]: reply(found(HITS)) })
    await click('tab-search')
    await ask('  worry ')
    expect(fetchMock).toHaveBeenLastCalledWith('/api/search?q=worry')
    expect(location.search).toBe('?q=worry')
    expect($('q').value).toBe('worry')
    expect(text('search-status')).toBe('')
    expect(window.scrollTo).toHaveBeenCalledWith(0, 0)
    const cards = [...$('results').querySelectorAll('.result')]
    expect(cards.map(c => c.querySelector('.result-title').textContent)).toEqual([
      'The Prodigal <Son>', 'Matthew 6:25-34', 'Luke 12:29', 'Psalm 56:3', 'Psalm 55:22',
    ])
    expect(cards.map(c => c.querySelector('.badge').textContent)).toEqual([
      'Known by this name', 'On worry', 'Has your words in today’s English', 'Close in meaning', 'Has your words',
    ])
    expect(cards[0].querySelector('.result-ref').textContent).toBe('Luke 15:11-32')
    expect(cards[1].querySelector('.result-ref')).toBeNull()
    expect(cards[0].querySelector('.more').textContent).toBe('Goes on to Luke 15:32.')
    expect(cards[1].querySelector('.more')).toBeNull()
    expect(cards[0].querySelector('.link').textContent).toBe('Read Luke 15')
    expect(cards[2].querySelectorAll('.line.hit')).toHaveLength(1)
    expect(cards[2].querySelector('.modern').textContent).toBe('Don’t be anxious.')
  })

  it('shows a reference without a badge, and a whole chapter without a way to read it', async () => {
    const chapter = { ref: 'Psalm 23', chapter: 'Psalm 23', how: 'reference', verses: [{ n: '1', text: 'The LORD is my shepherd.', hit: false }] }
    await boot({ [searchUrl('ps 23')]: reply({ kind: 'reference', exact: false, hits: [chapter] }) }, '?q=ps%2023')
    expect(visible('panel-search')).toBe(true)
    expect($('q').value).toBe('ps 23')
    const card = $('results').querySelector('.result')
    expect(card.querySelector('.badge')).toBeNull()
    expect(card.querySelector('.link')).toBeNull()
    expect(visible('modern-toggle')).toBe(false)
  })

  it('reads on from a result, and searches for an example', async () => {
    const { fetchMock } = await boot({
      [searchUrl('worry')]: reply(found(HITS)),
      [searchUrl('Luke 15')]: reply(found([])),
      [searchUrl('"still small voice"')]: reply(found([], true)),
    }, '?q=worry')
    await click($('results').querySelector('.link'))
    expect(fetchMock).toHaveBeenLastCalledWith('/api/search?q=Luke%2015')
    expect(text('search-status')).toBe('Nothing found. Try other words, or a reference like John 3:16.')
    await click(document.querySelector('.chip[data-q^="\\""]'))
    expect($('q').value).toBe('"still small voice"')
    expect(text('search-status')).toBe('No verse has exactly those words.')
    const calls = fetchMock.mock.calls.length
    await click(document.querySelector('.note')) // asks for nothing
    expect(fetchMock).toHaveBeenCalledTimes(calls)
  })

  it('says so when a question was searched by its words alone', async () => {
    const note = 'Searched by your words only for now: the search by meaning can’t be reached.'
    await boot({
      [searchUrl('worry')]: reply({ ...found(HITS), wordsOnly: true }),
      [searchUrl('zzz')]: reply({ ...found([]), wordsOnly: true }),
    }, '?q=worry')
    expect(text('search-status')).toBe(note)
    expect($('results').querySelectorAll('.result')).toHaveLength(HITS.length)
    await ask('zzz')
    expect(text('search-status')).toBe(`${note} Nothing found. Try other words, or a reference like John 3:16.`)
  })

  it('shows today’s English when asked, and remembers', async () => {
    await boot({ [searchUrl('worry')]: reply(found(HITS)) }, '?q=worry')
    expect(visible('modern-toggle')).toBe(true)
    expect($('modern').checked).toBe(false)
    expect($('results').classList.contains('with-modern')).toBe(false)
    $('modern').checked = true
    $('modern').dispatchEvent(new Event('change'))
    expect($('results').classList.contains('with-modern')).toBe(true)
    expect(localStorage.getItem('bible.modern')).toBe('1')

    await boot({ [searchUrl('worry')]: reply(found(HITS)) }, '?q=worry')
    expect($('modern').checked).toBe(true)
    expect($('results').classList.contains('with-modern')).toBe(true)
    $('modern').checked = false
    $('modern').dispatchEvent(new Event('change'))
    expect(localStorage.getItem('bible.modern')).toBe('0')
  })

  it('says so when the search fails, and clears that on the next one', async () => {
    await boot({ [searchUrl('worry')]: [reply({ error: 'The Bible can’t be reached right now.' }, { status: 503 }), reply(found(HITS))] })
    await ask('worry')
    expect(text('error-box')).toBe('The Bible can’t be reached right now.')
    expect(text('search-status')).toBe('')
    await ask('worry')
    expect(visible('error-box')).toBe(false)
    expect($('results').children).toHaveLength(5)
    await ask('')
    expect($('results').children).toHaveLength(0)
    expect(location.search).toBe('?q=')
  })
})

describe('helpers', () => {
  it('finds the API beside the page, wherever the app is served', async () => {
    const { app } = await boot()
    expect(app.api('api/today?date=2026-12-14', 'http://localhost:8093/')).toBe('/api/today?date=2026-12-14')
    expect(app.api('api/search?q=a', 'https://www.example.org/bible/')).toBe('/bible/api/search?q=a')
  })

  it('counts days on the reader’s calendar', async () => {
    const { app } = await boot()
    expect(app.isoDate(new Date(2026, 0, 5, 23, 59))).toBe('2026-01-05')
    expect(app.shift('2026-12-31', 1)).toBe('2027-01-01')
    expect(app.shift('2026-03-01', -1)).toBe('2026-02-28')
  })
})
