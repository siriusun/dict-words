process.env.TZ = 'Asia/Shanghai';
const assert = require('node:assert/strict');
const test = require('node:test');
const fs = require('node:fs');
const { createHash } = require('node:crypto');
const { normalize, classifyQuery, schedule, scheduleAll, migrateStudy, createStudy, reviewInterval, csv, dictionary, validateBackup, mergeBackup, ordered, groupHistory, audioUrl, translationSource, translationChunks, youdaoTranslation, youdaoExamples, youdaoPhonetic, datamusePhonetic, youdaoWordForms,
  dayStart, nextDayStart, availableAt, planReview, createReviewSession, retentionStats, contextParts, isLeech,
  pageScope, siteState, validateSiteRules } = require('../lexi.user.js');
const now = Date.UTC(2026, 10, 12);
const DAY = 86400000;
const word = dictionary([{ phonetics: [{ text: '/test/', audio: 'https://api.dictionaryapi.dev/media/test.mp3' }],
  meanings: [{ partOfSpeech: 'noun', definitions: [{ definition: 'A test.', example: 'One example.' }] }],
  sourceUrls: ['https://en.wiktionary.org/wiki/test'], license: { name: 'CC BY-SA', url: 'https://creativecommons.org/licenses/by-sa/4.0/' } }], 'test', now);
const study = { word: 'test', addedAt: now, updatedAt: now, dueAt: now, stage: 0, reviews: 0, lastReviewedAt: 0, lastGrade: '' };
const event = { word: 'test', id: '12345678-1234-4123-8123-123456789012', at: now };
const backup = () => structuredClone({ schemaVersion: 1, words: [word], history: [event], book: [study] });

test('sync keeps deletions across stale snapshots and permits undo and new activity', () => {
  const stale = validateBackup(backup());
  const deleted = validateBackup({ ...stale, history: [], book: [], deletions: [
    { kind: 'history', target: event.id, at: now + 1, deleted: true },
    { kind: 'favorite', target: word.word, at: now + 1, deleted: true }
  ] });
  const merged = validateBackup({ schemaVersion: 3, ...mergeBackup(stale, deleted, 0.9) });
  for (const [left, right] of [[merged, stale], [stale, merged]]) {
    const synced = mergeBackup(left, right, 0.9);
    assert.deepEqual(synced.history, []);
    assert.deepEqual(synced.book, []);
    assert.equal(synced.words.length, 1);
  }
  const newer = { ...stale, history: [{ ...event, id: 'another-event-id', at: now + 2 }],
    book: [createStudy(word.word, now + 2)] };
  assert.deepEqual(mergeBackup(merged, newer, 0.9).book, newer.book);
  assert.deepEqual(mergeBackup(merged, newer, 0.9).history, newer.history);
  const restored = { ...stale, deletions: deleted.deletions.map(mark => ({ ...mark, at: now + 2, deleted: false })) };
  assert.equal(mergeBackup(merged, restored, 0.9).history.length, 1);
  assert.equal(mergeBackup(merged, restored, 0.9).book.length, 1);
});

test('the shared Android backup preserves context and applies the first-review quota after replay', () => {
  const shared = validateBackup(require('./fixtures/shared-review.json'));
  const first = shared.history[0].at;
  const later = first + DAY;
  const initial = createStudy('vector', first);
  const left = schedule(initial, 'good', first);
  const right = schedule(initial, 'easy', later);
  const merged = mergeBackup({ ...shared, book: [left] }, { ...shared, book: [right] }, 0.9);
  const roundtrip = validateBackup({ schemaVersion: 3, ...merged });
  assert.equal(roundtrip.history[0].context, 'The vector points east.');
  assert.deepEqual(roundtrip.book[0].log.map(entry => entry.rating), [3, 4]);
  const cards = [...roundtrip.book, createStudy('matrix', first)].map(record => ({ word: record.word, record, kind: 'study' }));
  assert.deepEqual(planReview(cards, later, { newPerDay: 1 }).round.map(item => item.word), ['matrix']);
});

test('page rules ignore query and ordinary anchors but retain exact paths, origins and hash routes', () => {
  const rule = { type: 'page', value: 'https://docs.example.com/article/123' };
  for (const address of [rule.value, rule.value + '?share=secret#heading']) {
    assert.equal(siteState(address, [rule]).disabled, true);
  }
  for (const address of ['http://docs.example.com/article/123', 'https://docs.example.com:8443/article/123',
    rule.value + '/', rule.value + '/child', 'https://docs.example.com/Article/123']) {
    assert.equal(siteState(address, [rule]).disabled, false);
  }
  assert.equal(pageScope('https://docs.example.com/app?q=token#/article/1?session=secret').page,
    'https://docs.example.com/app#/article/1');
  assert.equal(pageScope('https://docs.example.com/app#!/article/1?session=secret').page,
    'https://docs.example.com/app#!/article/1');
  assert.equal(siteState('https://docs.example.com/app#/article/2',
    [{ type: 'page', value: 'https://docs.example.com/app#/article/1' }]).disabled, false);
});

test('domain bans cover both protocols and ports, never siblings or subdomains, and combine with page bans', () => {
  const rules = validateSiteRules([
    { type: 'domain', value: 'docs.example.com' },
    { type: 'page', value: 'https://docs.example.com/reading' }
  ]);
  for (const address of ['http://docs.example.com/other', 'https://docs.example.com:8443/other']) {
    assert.equal(siteState(address, rules).disabled, true);
  }
  for (const domain of ['www.example.com', 'child.docs.example.com', 'docs.example.com.attacker.test']) {
    assert.equal(siteState('https://' + domain, rules).disabled, false);
  }
  const both = siteState('https://docs.example.com/reading', rules);
  assert.equal(both.pageDisabled && both.domainDisabled, true);
  assert.equal(siteState(both.page, rules.slice(1)).disabled, true);
  assert.equal(siteState(both.page, []).disabled, false);
  assert.throws(() => pageScope('https://user:password@docs.example.com/reading'));
});

test('backup rules roundtrip separately from vocabulary merge and reject malformed or duplicate ranges', () => {
  const data = backup();
  data.siteRules = [{ type: 'page', value: 'http://localhost:8080/reading' }, { type: 'domain', value: 'docs.example.com' }];
  assert.deepEqual(validateBackup(JSON.parse(JSON.stringify(data))).siteRules, data.siteRules);
  assert.deepEqual(validateBackup(backup()).siteRules, []);
  assert.equal(Object.hasOwn(mergeBackup(validateBackup(backup()), validateBackup(data)), 'siteRules'), false);
  for (const rules of [[{ type: 'domain', value: 'docs.example.com:8080' }],
    [{ type: 'domain', value: 'docs.example.com/reading' }],
    [{ type: 'page', value: 'https://docs.example.com/reading?secret=1' }],
    [{ type: 'page', value: 'javascript:alert(1)' }],
    [{ type: 'allow', value: 'docs.example.com' }], [data.siteRules[0], data.siteRules[0]], null]) {
    assert.throws(() => validateBackup({ ...data, siteRules: rules }));
  }
  const maximum = Array.from({ length: 10000 }, (_, index) => ({ type: 'domain', value: 'site-' + index + '.example.com' }));
  assert.doesNotThrow(() => validateSiteRules(maximum));
  assert.throws(() => validateSiteRules([...maximum, { type: 'domain', value: 'another.example.com' }]), /10,000/);
});

test('vendored FSRS matches the pinned upstream bundle after whitespace normalization', () => {
  const source = fs.readFileSync(require.resolve('../lexi.user.js'), 'utf8');
  const start = source.indexOf('(function (global, factory) {');
  const end = source.indexOf('    // END VENDORED TS-FSRS 5.4.2');
  assert.ok(start > 0 && end > start);
  const bundle = source.slice(start, end).replace(/\r\n/g, '\n').replace(/[\t ]+$/gm, '').trim();
  assert.equal(createHash('sha256').update(bundle).digest('hex'),
    'd67b02ba6a7a3d82d08885876b691cc8615d3dfdfdf4de0e6865a8d8990de09c');
});

test('only a single English word is queried; punctuation and contractions survive', () => {
  for (const [input, expected] of [['“Serendipity,”', 'serendipity'], ['DON’T', "don't"], ['mother-in-law', 'mother-in-law'], ['(hello)', 'hello'], ["'test'", 'test']]) assert.equal(normalize(input), expected);
  for (const input of ['hello world', 'abc123', '你好', '', 'a--b', '-test', 'x'.repeat(65), null, '<script>']) assert.equal(normalize(input), '');
});
test('query classification preserves single-word lookup and routes English phrases or sentences to translation', () => {
  for (const [input, word] of [['“Apple!”', 'apple'], ['DON’T', "don't"], ['mother-in-law', 'mother-in-law']]) {
    assert.deepEqual(classifyQuery(input), { type: 'word', value: word });
  }
  for (const input of ['take off', 'a beautiful day', 'Hello,world!', 'This is\nanother sentence.']) {
    assert.deepEqual(classifyQuery('  ' + input + '  '), { type: 'sentence', value: input });
  }
  for (const input of ['', '你好', 'abc123', 'abc123-def', 'a--b', 'x'.repeat(65), null]) {
    assert.equal(classifyQuery(input), null);
  }
});
test('FSRS uses Anki learning steps and four grades without permanently retiring a word', () => {
  const results = ['again', 'hard', 'good', 'easy'].map(grade => schedule(study, grade, now));
  assert.deepEqual(results.slice(0, 3).map(item => item.dueAt - now), [60000, 360000, 600000]);
  assert.deepEqual(results.map(item => item.fsrs.state), [1, 1, 1, 2]);
  assert.ok(results[3].dueAt > now + DAY);
  assert.equal(results[2].fsrs.learning_steps, 1);
  const graduate = schedule(results[2], 'good', results[2].dueAt);
  assert.equal(graduate.fsrs.state, 2);
  assert.ok(graduate.fsrs.scheduled_days >= 1);
  let state = graduate;
  for (let i = 0; i < 12; i++) {
    const reviewedAt = state.dueAt;
    state = schedule(state, 'good', reviewedAt);
    assert.ok(state.dueAt > reviewedAt && state.dueAt <= reviewedAt + 365 * DAY);
  }
  assert.equal(state.fsrs.scheduled_days, 365);
  for (const grade of ['hard', 'good', 'easy']) {
    assert.equal(schedule(state, grade, state.dueAt).fsrs.scheduled_days, 365);
  }
  assert.equal(state.reviews, 14);
  assert.throws(() => schedule(state, 'unknown', state.dueAt), /未知复习反馈/);
  assert.throws(() => schedule(state, '__proto__', state.dueAt), /未知复习反馈/);
  assert.throws(() => schedule(state, 'good', NaN));
});
test('FSRS adapts to recall difficulty and puts forgotten review cards into relearning', () => {
  let state = schedule(study, 'good', now);
  state = schedule(state, 'good', state.dueAt);
  state = schedule(state, 'good', state.dueAt);
  const [hard, good, easy] = ['hard', 'good', 'easy'].map(grade => schedule(state, grade, state.dueAt));
  assert.ok(hard.dueAt < good.dueAt && good.dueAt < easy.dueAt);
  assert.ok(hard.fsrs.difficulty > good.fsrs.difficulty && good.fsrs.difficulty > easy.fsrs.difficulty);
  const forgotten = schedule(state, 'again', state.dueAt);
  assert.equal(forgotten.fsrs.state, 3);
  assert.equal(forgotten.fsrs.lapses, 1);
  assert.equal(forgotten.dueAt, state.dueAt + 600000);
  assert.ok(forgotten.fsrs.stability < state.fsrs.stability);
  const relearned = schedule(forgotten, 'good', forgotten.dueAt);
  assert.equal(relearned.fsrs.state, 2);
  assert.ok(relearned.fsrs.scheduled_days < good.fsrs.scheduled_days);
  assert.equal(relearned.fsrs.lapses, 1);
  const late = schedule(state, 'good', state.dueAt + 30 * DAY);
  assert.equal(late.fsrs.state, 2);
  assert.ok(late.dueAt > late.lastReviewedAt);
  assert.ok(late.fsrs.scheduled_days >= good.fsrs.scheduled_days);
});
test('legacy migration preserves due dates and counts and does not fabricate review history', () => {
  for (const [index, interval] of [1, 3, 7, 14, 30, 60].entries()) {
    const old = { ...study, stage: index + 1, reviews: index + 2, lastReviewedAt: now,
      lastGrade: 'good', dueAt: now + interval * DAY };
    const original = structuredClone(old);
    const migrated = migrateStudy(old);
    assert.deepEqual(old, original);
    assert.equal(migrated.dueAt, old.dueAt);
    assert.equal(migrated.updatedAt, old.updatedAt);
    assert.equal(migrated.fsrs.stability, interval);
    assert.equal(migrated.fsrs.difficulty, 5);
    assert.equal(migrated.fsrs.state, 2);
    assert.equal(migrated.fsrs.reps, old.reviews);
    assert.equal(schedule(migrated, 'good', old.dueAt).reviews, old.reviews + 1);
    assert.deepEqual(migrateStudy(JSON.parse(JSON.stringify(migrated))), migrated);
  }
  const forgotten = migrateStudy({ ...study, reviews: 3, lastReviewedAt: now, lastGrade: 'again', dueAt: now + 600000 });
  assert.equal(forgotten.fsrs.state, 3);
  assert.ok(forgotten.fsrs.stability > 0);
});
test('FSRS memory and numeric timestamps survive JSON backup, import and subsequent learning', () => {
  const data = validateBackup(backup());
  assert.equal(data.schemaVersion, 3);
  let state = data.book[0];
  for (const grade of ['good', 'good', 'hard', 'easy', 'again', 'hard', 'again', 'good', 'easy']) {
    state = schedule(state, grade, state.dueAt);
    data.book[0] = state;
    const restored = validateBackup(JSON.parse(JSON.stringify(data))).book[0];
    assert.deepEqual(restored, state);
    assert.equal(typeof restored.fsrs.due, 'number');
    assert.equal(typeof restored.fsrs.last_review, 'number');
    assert.deepEqual(schedule(restored, 'good', restored.dueAt), schedule(state, 'good', state.dueAt));
  }
});
test('invalid or inconsistent FSRS backups fail before import', () => {
  const data = validateBackup(backup());
  data.book[0] = schedule(data.book[0], 'easy', now);
  const cases = [
    item => { delete item.fsrs; }, item => { item.fsrs = null; },
    item => { item.fsrs.due++; }, item => { item.fsrs.reps++; },
    item => { item.fsrs.last_review++; }, item => { item.fsrs.state = '2'; },
    item => { item.fsrs.state = 4; }, item => { item.fsrs.stability = NaN; },
    item => { item.fsrs.stability = 0; }, item => { item.fsrs.difficulty = 11; },
    item => { item.fsrs.elapsed_days = -1; }, item => { item.fsrs.scheduled_days = 36501; },
    item => { item.fsrs.learning_steps = 3; }, item => { item.fsrs.lapses = item.reviews + 1; },
    item => { item.lastGrade = ''; }
  ];
  for (const mutate of cases) {
    const invalid = structuredClone(data);
    mutate(invalid.book[0]);
    assert.throws(() => validateBackup(invalid), /备份格式无效/);
  }
  const fresh = validateBackup(backup());
  fresh.book[0].fsrs.state = 2;
  assert.throws(() => validateBackup(fresh));
});
test('review interval labels match the persisted schedule', () => {
  assert.equal(reviewInterval(60000), '1 分钟');
  assert.equal(reviewInterval(360000), '6 分钟');
  assert.equal(reviewInterval(600000), '10 分钟');
  assert.equal(reviewInterval(DAY), '1 天');
  assert.equal(reviewInterval(365 * DAY), '365 天');
});
test('dictionary normalizes missing fields and rejects malformed/no-result responses', () => {
  assert.equal(word.word, 'test');
  assert.equal(word.meanings[0].definitions[0].definition, 'A test.');
  assert.equal(dictionary([{ meanings: [{ definitions: [{ definition: 'Only definition.' }] }] }], 'test', now).audio, '');
  for (const input of [null, {}, [], [null], [{ meanings: [] }], [{ meanings: [{ definitions: [null] }] }]]) assert.throws(() => dictionary(input, 'test', now));
  assert.equal(audioUrl('javascript:alert(1)'), '');
  assert.equal(audioUrl('https://api.dictionaryapi.dev.evil.example/a.mp3'), '');
  assert.equal(audioUrl('https://user:secret@api.dictionaryapi.dev/a.mp3'), '');
  assert.equal(audioUrl('//ssl.gstatic.com/dictionary/test.mp3'), 'https://ssl.gstatic.com/dictionary/test.mp3');
});

test('phonetics use valid text across all dictionary entries, including later root fields', () => {
  const meanings = word.meanings;
  assert.equal(dictionary([{ meanings, phonetics: [{ text: true }, { text: '  ' }, { text: '/valid/' }] }], 'test', now).phonetic, '/valid/');
  assert.equal(dictionary([{ meanings }, { phonetic: ' /later/ ' }], 'test', now).phonetic, '/later/');
});

test('supplemental phonetics match the exact word and support both verified response shapes', () => {
  assert.equal(youdaoPhonetic({ simple: { word: [{ 'return-phrase': 'musculature', ukphone: 'ˈmʌskjələtʃə(r)', usphone: 'ˈmʌskjələtʃər' }] } }, 'musculature'), '/ˈmʌskjələtʃə(r)/');
  assert.equal(youdaoPhonetic({ ec: { word: [{ 'return-phrase': { l: { i: 'etched' } }, usphone: 'etʃt' }] } }, 'etched'), '/etʃt/');
  for (const raw of [null, {}, { simple: { word: {} } },
    { simple: { word: [{ 'return-phrase': 'etch', ukphone: 'etʃ' }] } },
    { simple: { word: [{ 'return-phrase': 'etched', ukphone: true, usphone: ' ' }] } },
    { simple: { word: [{ 'return-phrase': 'etched', ukphone: 'x'.repeat(149) }] } }]) {
    assert.throws(() => youdaoPhonetic(raw, 'etched'));
  }
});

test('supplemental phonetics survive backup/import and a newer definition without phonetics', () => {
  const data = backup();
  Object.assign(data.words[0], { phonetic: '/test/', phoneticSource: 'youdao' });
  const current = validateBackup(data);
  assert.equal(current.words[0].phoneticSource, 'youdao');
  const incoming = backup();
  incoming.words[0].phonetic = '';
  incoming.words[0].fetchedAt++;
  const merged = mergeBackup(current, validateBackup(incoming));
  assert.equal(merged.words[0].phonetic, '/test/');
  assert.equal(merged.words[0].phoneticSource, 'youdao');
  incoming.words[0].phonetic = '/fresh/';
  const refreshed = mergeBackup(current, validateBackup(incoming));
  assert.equal(refreshed.words[0].phonetic, '/fresh/');
  assert.equal(refreshed.words[0].phoneticSource, undefined);
  data.words[0].phoneticSource = 'unknown';
  assert.throws(() => validateBackup(data));
});

test('Datamuse phonetics accept only exact-word IPA metadata, not near matches or ARPAbet', () => {
  const result = (word, tags) => [{ word, tags }];
  assert.equal(datamusePhonetic(result('plopped', ['pron:P L AA1 P T ', 'ipa_pron:pɫˈɑpt']), 'plopped'), '/pɫˈɑpt/');
  assert.equal(datamusePhonetic(result('ALPHA', ['ipa_pron: /ˈælfə/ ']), 'alpha'), '/ˈælfə/');
  for (const raw of [null, {}, [], [null], result('plop', ['ipa_pron:plɑp']),
    result('plopped', ['pron:P L AA1 P T']), result('plopped', ['ipa_pron:   ']),
    result('plopped', ['ipa_pron:' + 'a'.repeat(149)]), result('plopped', [true]), result('plopped', {})]) {
    assert.throws(() => datamusePhonetic(raw, 'plopped'));
  }
});

test('Datamuse phonetics retain their reference source in backups and definition-only merges', () => {
  const data = backup();
  Object.assign(data.words[0], { phonetic: '/pɫˈɑpt/', phoneticSource: 'datamuse' });
  const current = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.equal(current.words[0].phoneticSource, 'datamuse');
  const incoming = backup();
  incoming.words[0].fetchedAt++;
  incoming.words[0].phonetic = '';
  const merged = mergeBackup(current, validateBackup(incoming));
  assert.equal(merged.words[0].phonetic, '/pɫˈɑpt/');
  assert.equal(merged.words[0].phoneticSource, 'datamuse');
  incoming.words[0].phonetic = '/main/';
  const refreshed = mergeBackup(current, validateBackup(incoming));
  assert.equal(refreshed.words[0].phonetic, '/main/');
  assert.equal(refreshed.words[0].phoneticSource, undefined);
  data.words[0].phonetic = '';
  assert.throws(() => validateBackup(data));
});

test('dictionary retains examples for later senses and roundtrips expanded entries', () => {
  const definitions = Array.from({ length: 20 }, (_, index) => ({
    definition: `Meaning ${index + 1}.`, example: `Example for meaning ${index + 1}.`
  }));
  const entry = dictionary([{ meanings: [{ partOfSpeech: 'noun', definitions }] }], 'test', now);
  assert.deepEqual(entry.meanings[0].definitions, definitions);
  assert.deepEqual(validateBackup({ ...backup(), words: [entry] }).words[0].meanings, entry.meanings);
  const oversized = [...definitions, { definition: 'Another meaning.', example: 'Another example.' }];
  assert.equal(dictionary([{ meanings: [{ definitions: oversized }] }], 'test', now).meanings[0].definitions.length, 20);
  entry.meanings[0].definitions = oversized;
  assert.throws(() => validateBackup({ ...backup(), words: [entry] }));
});

test('bilingual examples use plain sentences, deduplicate and bound results without inventing translations', () => {
  const pair = { sentence: ' We test the new design. ', 'sentence-eng': '<b>ignored markup</b>',
    'sentence-translation': '我们测试新设计。', source: 'Test fixture' };
  const raw = { input: 'test', blng_sents_part: { 'sentence-pair': [
    pair, { ...pair, sentence: 'We test the new design.' },
    { sentence: 'Test it again.' }, { sentence: 'This is a test.' }, { sentence: 'One more test.' }
  ] } };
  assert.deepEqual(youdaoExamples(raw, 'test'), [
    { sentence: 'We test the new design.', translation: '我们测试新设计。', source: 'Test fixture' },
    { sentence: 'Test it again.', translation: '', source: '' },
    { sentence: 'This is a test.', translation: '', source: '' },
    { sentence: 'One more test.', translation: '', source: '' }
  ]);
  const many = Array.from({ length: 15 }, (_, index) => ({ sentence: `Test example ${index + 1}.` }));
  const expanded = youdaoExamples({ input: 'test', blng_sents_part: { 'sentence-pair': many } }, 'test');
  assert.equal(expanded.length, 12);
  assert.equal(expanded.at(-1).sentence, 'Test example 12.');
  assert.deepEqual(youdaoExamples({ input: 'lj:test', blng_sents: { 'sentence-pair': many } }, 'test'), expanded);
  assert.throws(() => youdaoExamples({ input: 'lj:other', blng_sents: { 'sentence-pair': many } }, 'test'), /不匹配/);
  assert.deepEqual(validateBackup({ ...backup(), words: [{ ...word, examples: expanded, examplesFetchedAt: now }] })
    .words[0].examples, expanded);
  assert.deepEqual(youdaoExamples({ input: 'test' }, 'test'), []);
  assert.deepEqual(youdaoExamples({ input: 'test', blng_sents_part: { 'sentence-pair': [] } }, 'test'), []);
  for (const invalid of [null, {}, { input: 'other' }, { input: 'test', blng_sents_part: null },
    { input: 'test', blng_sents_part: { 'sentence-pair': [null] } },
    ...[{ sentence: '' }, { sentence: 'a'.repeat(601) }, { sentence: 'test', 'sentence-translation': {} },
      { sentence: 'test', source: 'a'.repeat(121) }].map(pair =>
      ({ input: 'test', blng_sents_part: { 'sentence-pair': [pair] } }))]) {
    assert.throws(() => youdaoExamples(invalid, 'test'));
  }
});
test('example caches survive backup and definition refresh merges using their own timestamps', () => {
  const data = backup();
  const examples = [{ sentence: 'We test the design.', translation: '我们测试设计。', source: 'Fixture' }];
  Object.assign(data.words[0], { examples, examplesFetchedAt: now });
  const restored = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.deepEqual(restored.words[0].examples, examples);
  const incoming = backup();
  incoming.words[0].fetchedAt++;
  assert.deepEqual(mergeBackup(restored, validateBackup(incoming)).words[0].examples, examples);
  Object.assign(incoming.words[0], { examples: [], examplesFetchedAt: now + 1 });
  for (const [local, remote] of [[restored, validateBackup(incoming)], [validateBackup(incoming), restored]]) {
    const merged = mergeBackup(local, remote).words[0];
    assert.deepEqual(merged.examples, []);
    assert.equal(merged.examplesFetchedAt, now + 1);
  }
  for (const fields of [{ examples: null }, { examples: Array(13).fill(examples[0]) },
    { examples: [{ ...examples[0], translation: false }] }, { examplesFetchedAt: 0 },
    { examples: undefined }, { examplesFetchedAt: undefined }]) {
    assert.throws(() => validateBackup({ ...data, words: [{ ...data.words[0], ...fields }] }));
  }
});

test('word forms read exact-word prototypes, categories and alternative spellings without guessing', () => {
  const response = (word, extra) => ({ ec: { word: [{ 'return-phrase': { l: { i: word } }, ...extra }] } });
  assert.deepEqual(youdaoWordForms(response('took', { prototype: 'take' }), 'took'), { base: 'take', forms: [] });
  const forms = [{ name: '第三人称单数', value: 'learns' }, { name: '过去式', value: 'learnt或learned' },
    { name: '过去分词', value: 'learnt或learned' }];
  assert.deepEqual(youdaoWordForms(response('learn', { wfs: [...forms, forms[0]].map(wf => ({ wf })) }), 'learn'),
    { base: 'learn', forms });
  assert.deepEqual(youdaoWordForms(response('alpha', {}), 'alpha'), { base: 'alpha', forms: [] });
  for (const raw of [null, {}, response('take', {}), response('took', { prototype: 'two words' }),
    response('took', { wfs: {} }), response('took', { wfs: [{ wf: { name: '过去式', value: '' } }] }),
    response('took', { wfs: [null] })]) assert.throws(() => youdaoWordForms(raw, 'took'));
});
test('word forms survive backup, definition-only merges and reject malformed imported data', () => {
  const data = backup();
  const wordForms = { base: 'test', forms: [{ name: '过去式', value: 'tested' }] };
  data.words[0].wordForms = wordForms;
  const restored = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.deepEqual(restored.words[0].wordForms, wordForms);
  const incoming = backup();
  incoming.words[0].fetchedAt++;
  assert.deepEqual(mergeBackup(restored, validateBackup(incoming)).words[0].wordForms, wordForms);
  incoming.words[0].wordForms = { base: 'test', forms: [] };
  assert.deepEqual(mergeBackup(restored, validateBackup(incoming)).words[0].wordForms, incoming.words[0].wordForms);
  for (const invalid of [null, { base: '', forms: [] }, { base: 'two words', forms: [] }, { base: 'test', forms: {} },
    { base: 'test', forms: [{ name: '', value: 'tested' }] }, { base: 'test', forms: [{ name: '过去式', value: true }] },
    { base: 'test', forms: Array(21).fill(wordForms.forms[0]) }]) {
    data.words[0].wordForms = invalid;
    assert.throws(() => validateBackup(data));
  }
});
test('backup roundtrips all persistent learning data without executing imported strings', () => {
  const data = backup();
  data.words[0].translation = '<img src=x onerror=alert(1)> 测试';
  data.words[0].translatedAt = now;
  const result = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.equal(result.words[0].translation, data.words[0].translation);
  assert.deepEqual(result.book[0], migrateStudy(study));
  assert.equal(result.history[0].word, 'test');
});
test('invalid versions, dangling references, duplicates and invalid progress fail before import', () => {
  const cases = [
    data => { data.schemaVersion = 4; },
    data => { data.history[0].word = 'missing'; },
    data => { data.book[0].stage = -1; },
    data => { data.book[0].reviews = '1'; },
    data => { data.words[0].word = '__proto__'; },
    data => { data.history.push(data.history[0]); },
    data => { data.words[0].meanings[0].definitions[0].definition = ''; },
    data => { data.history[0].id = '../../settings'; },
    data => { data.words[0].fetchedAt = Infinity; },
    data => { data.book[0].dueAt = 9e15; },
    data => { data.words[0].translation = '测试'; }
  ];
  for (const mutate of cases) { const data = backup(); mutate(data); assert.throws(() => validateBackup(data)); }
});
test('merging is idempotent and preserves newer learning progress', () => {
  const original = validateBackup(backup());
  const incoming = validateBackup(backup());
  incoming.book[0] = schedule(incoming.book[0], 'good', now + 1000);
  const merged = mergeBackup(original, incoming);
  assert.equal(merged.history.length, 1);
  assert.equal(merged.book[0].stage, 1);
  assert.deepEqual(mergeBackup(merged, incoming), merged);
  const older = mergeBackup(merged, original);
  assert.equal(older.book[0].stage, 1);
  incoming.history[0].at++;
  assert.throws(() => mergeBackup(original, incoming), /冲突/);
});
test('history preserves repeated words in chronological order with deterministic ties', () => {
  const events = [{ ...event, id: 'b', at: now + 1 }, { ...event, id: 'a' }, { ...event, id: 'c', at: now + 1 }];
  assert.deepEqual(ordered(events, true).map(item => item.id), ['a', 'b', 'c']);
  assert.deepEqual(ordered(events).map(item => item.id), ['c', 'b', 'a']);
  assert.equal(events[0].id, 'b');
});
test('history groups repeated words, keeps each event, and sorts by recency, first lookup or count', () => {
  const events = [
    { word: 'alpha', id: 'a1', at: now },
    { word: 'beta', id: 'b1', at: now + 2 },
    { word: 'alpha', id: 'a2', at: now + 1 },
    { word: 'beta', id: 'b2', at: now + 3 },
    { word: 'beta', id: 'b3', at: now + 4 }
  ];
  const recent = groupHistory(events);
  assert.deepEqual(recent.map(item => item.word), ['beta', 'alpha']);
  assert.deepEqual(recent[0].events.map(item => item.id), ['b3', 'b2', 'b1']);
  assert.deepEqual(groupHistory(events, 'old').map(item => item.word), ['alpha', 'beta']);
  assert.deepEqual(groupHistory(events, 'count').map(item => item.word), ['beta', 'alpha']);
  assert.equal(recent.reduce((count, item) => count + item.events.length, 0), events.length);
});
test('a refreshed definition never inherits a translation for a different definition', () => {
  const original = validateBackup(backup());
  original.words[0].translation = '旧释义';
  original.words[0].translatedAt = now;
  const incoming = validateBackup(backup());
  incoming.words[0].fetchedAt = now + 1000;
  incoming.words[0].meanings[0].definitions[0].definition = 'An updated definition.';
  const merged = mergeBackup(original, incoming);
  assert.equal(merged.words[0].translation, undefined);
  assert.equal(merged.words[0].meanings[0].definitions[0].definition, 'An updated definition.');
});
test('CSV quotes commas, line breaks and quotes, and neutralizes formulas', () => {
  const result = csv([['中文', 'a,b', '"quoted"', 'line\nnext'], ['=1+1', '  @SUM(A1)', '-2', '\tformula']]);
  assert.ok(result.startsWith('\uFEFF"中文","a,b","""quoted""","line\nnext"\r\n'));
  assert.ok(result.includes('"\'=1+1"'));
  assert.ok(result.includes('"\'  @SUM(A1)"'));
  assert.ok(result.includes('"\'-2"'));
  assert.ok(result.includes('"\'\tformula"'));
});
test('multi-sense translation keeps numbering and splits UTF-8 without losing text', () => {
  const entry = structuredClone(word);
  entry.meanings[0].definitions = Array.from({ length: 3 }, (_, i) => ({ definition: 'A long definition. '.repeat(25) + i, example: '' }));
  entry.meanings.push({ partOfSpeech: 'verb', definitions: Array.from({ length: 3 }, (_, i) => ({ definition: 'Another meaning ' + i, example: '' })) });
  const source = translationSource(entry);
  assert.ok(source.includes('1. noun:') && source.includes('6. verb:'));
  const unicode = source + '\n' + '汉字🙂'.repeat(300);
  const chunks = translationChunks(unicode);
  assert.equal(chunks.join(''), unicode);
  assert.ok(chunks.length > 1);
  assert.ok(chunks.every(chunk => Buffer.byteLength(chunk, 'utf8') <= 480));
});
test('rich translations survive backups and invalidate when a later definition changes', () => {
  const data = backup();
  data.words[0].meanings[0].definitions.push({ definition: 'A second sense.', example: '' });
  Object.assign(data.words[0], { translation: '1. 中文第一义\n2. 中文第二义', translatedAt: now, translationSource: translationSource(data.words[0]) });
  const current = validateBackup(data);
  assert.equal(current.words[0].translationSource, data.words[0].translationSource);
  assert.equal(current.words[0].translation, data.words[0].translation);
  const incoming = structuredClone(current);
  incoming.words[0].fetchedAt++;
  incoming.words[0].meanings[0].definitions[1].definition = 'An updated second sense.';
  delete incoming.words[0].translation;
  delete incoming.words[0].translatedAt;
  delete incoming.words[0].translationSource;
  assert.equal(mergeBackup(current, incoming).words[0].translation, undefined);
  data.words[0].translationSource = 123;
  assert.throws(() => validateBackup(data));
});

test('Youdao Chinese definitions require the exact word and usable bounded Chinese text', () => {
  const response = (phrase, values) => ({ ec: { word: [{
    'return-phrase': { l: { i: phrase } }, trs: [{ tr: [{ l: { i: values } }] }]
  }] } });
  assert.equal(youdaoTranslation(response('test', ['n. 测试', 'v. 检验', 'n. 测试']), 'test'), 'n. 测试\nv. 检验');
  for (const raw of [null, {}, response('other', ['测试']), response('test', []),
    response('test', [null, true, '  ', 'English only']), response('test', ['中'.repeat(16001)])]) {
    assert.throws(() => youdaoTranslation(raw, 'test'));
  }
});

test('legacy Youdao fallback migrates separately and survives English refresh alongside MyMemory', () => {
  const data = backup();
  Object.assign(data.words[0], { translation: 'n. 测试', translatedAt: now, translationProvider: 'youdao' });
  const current = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.equal(current.words[0].youdaoTranslation, 'n. 测试');
  assert.equal(current.words[0].youdaoTranslatedAt, now);
  assert.equal(current.words[0].translation, undefined);
  assert.equal(current.words[0].translationSource, undefined);
  const incoming = backup();
  incoming.words[0].fetchedAt++;
  incoming.words[0].meanings[0].definitions[0].definition = 'A changed English definition.';
  const merged = mergeBackup(current, validateBackup(incoming));
  assert.equal(merged.words[0].youdaoTranslation, 'n. 测试');
  assert.equal(merged.words[0].translation, undefined);
  Object.assign(incoming.words[0], { translation: '新版中文', translatedAt: now + 1,
    translationSource: translationSource(incoming.words[0]), translationProvider: 'mymemory' });
  const refreshed = mergeBackup(current, validateBackup(incoming));
  assert.equal(refreshed.words[0].translationProvider, 'mymemory');
  assert.equal(refreshed.words[0].translation, '新版中文');
  assert.equal(refreshed.words[0].youdaoTranslation, 'n. 测试');
  delete data.words[0].translationProvider;
  assert.equal(validateBackup(data).words[0].translationProvider, undefined);
  data.words[0].translationProvider = 'unknown';
  assert.throws(() => validateBackup(data));
  delete data.words[0].translation;
  data.words[0].translationProvider = 'youdao';
  assert.throws(() => validateBackup(data));
});

test('parallel Chinese caches roundtrip and merge each provider by its own timestamp', () => {
  const data = backup();
  Object.assign(data.words[0], { translation: '原机器翻译', translatedAt: now,
    translationSource: translationSource(data.words[0]), youdaoTranslation: '新有道中文', youdaoTranslatedAt: now + 2 });
  const current = validateBackup(JSON.parse(JSON.stringify(data)));
  const incoming = structuredClone(current);
  Object.assign(incoming.words[0], { translation: '新机器翻译', translatedAt: now + 3,
    youdaoTranslation: '旧有道中文', youdaoTranslatedAt: now + 1 });
  const merged = mergeBackup(current, incoming);
  assert.equal(merged.words[0].translation, '新机器翻译');
  assert.equal(merged.words[0].translatedAt, now + 3);
  assert.equal(merged.words[0].youdaoTranslation, '新有道中文');
  assert.equal(merged.words[0].youdaoTranslatedAt, now + 2);
  assert.deepEqual(mergeBackup({ ...current, words: merged.words }, incoming).words, merged.words);
  incoming.words[0].fetchedAt++;
  incoming.words[0].meanings[0].definitions[0].definition = 'A changed English definition.';
  const refreshed = mergeBackup(current, incoming);
  assert.equal(refreshed.words[0].translation, undefined);
  assert.equal(refreshed.words[0].youdaoTranslation, '新有道中文');
});

test('Google fallback caches survive backups and merges without surviving changed English definitions', () => {
  const data = backup();
  Object.assign(data.words[0], { translation: 'Google 中文', translatedAt: now,
    translationSource: translationSource(data.words[0]), translationProvider: 'google',
    youdaoTranslation: '有道中文', youdaoTranslatedAt: now });
  const current = validateBackup(JSON.parse(JSON.stringify(data)));
  assert.equal(current.words[0].translationProvider, 'google');
  const incoming = structuredClone(current);
  Object.assign(incoming.words[0], { translation: '较早的主服务翻译', translatedAt: now - 1, translationProvider: 'mymemory' });
  const merged = mergeBackup(current, incoming);
  assert.equal(merged.words[0].translation, 'Google 中文');
  assert.equal(merged.words[0].translationProvider, 'google');
  incoming.words[0].fetchedAt++;
  incoming.words[0].meanings[0].definitions[0].definition = 'A changed definition.';
  assert.equal(mergeBackup(current, incoming).words[0].translation, undefined);
  assert.equal(mergeBackup(current, incoming).words[0].youdaoTranslation, '有道中文');
});

test('Youdao cache backup validation rejects malformed text and timestamps', () => {
  for (const fields of [{ youdaoTranslation: '' }, { youdaoTranslation: true, youdaoTranslatedAt: now },
    { youdaoTranslation: '中'.repeat(16001), youdaoTranslatedAt: now },
    { youdaoTranslation: '有道中文', youdaoTranslatedAt: 0 }, { youdaoTranslatedAt: now }]) {
    const data = backup();
    Object.assign(data.words[0], fields);
    assert.throws(() => validateBackup(data));
  }
  const data = backup();
  Object.assign(data.words[0], { translation: '旧有道中文', translatedAt: now, translationProvider: 'youdao',
    youdaoTranslation: '新有道中文', youdaoTranslatedAt: now + 1 });
  assert.equal(validateBackup(data).words[0].youdaoTranslation, '新有道中文');
});

const reviewRecord = (word, lastReview, stability, due, lapses = 0) => ({ word, addedAt: lastReview - DAY, updatedAt: lastReview,
  dueAt: due, stage: 3, reviews: Math.max(3, lapses + 1), lastReviewedAt: lastReview, lastGrade: 'good',
  fsrs: { due, stability, difficulty: 5, elapsed_days: 0, scheduled_days: Math.round((due - lastReview) / DAY), learning_steps: 0,
    reps: Math.max(3, lapses + 1), lapses, state: 2, last_review: lastReview } });
const meaning = record => ({ kind: 'meaning', word: record.word, record });

test('one preview computes all four grades exactly as saving would, and every review is logged', () => {
  const graduated = schedule(schedule(study, 'good', now), 'good', now + 600000);
  for (const record of [study, graduated]) {
    const reviewedAt = record.dueAt + DAY;
    const previews = scheduleAll(record, reviewedAt);
    for (const grade of ['again', 'hard', 'good', 'easy']) assert.deepEqual(previews[grade], schedule(record, grade, reviewedAt));
  }
  assert.deepEqual(graduated.log, [{ at: now, rating: 3, state: 0 }, { at: now + 600000, rating: 3, state: 1 }]);
  assert.equal(scheduleAll(graduated, graduated.dueAt).again.log.at(-1).state, 2);
  assert.throws(() => scheduleAll(graduated, NaN));
});
test('long-term reviews preserve their learning day across DST while short steps preserve elapsed minutes', () => {
  const previousZone = process.env.TZ;
  process.env.TZ = 'America/New_York';
  try {
    for (const [at, due] of [
      ['2026-03-07T04:05:00-05:00', '2026-03-09T04:00:00-04:00'],
      ['2026-10-31T04:05:00-04:00', '2026-11-02T04:00:00-05:00']
    ]) {
      const start = Date.parse(at);
      const learning = schedule(createStudy('alpha', start), 'good', start);
      const graduated = schedule(learning, 'good', learning.dueAt);
      assert.equal(graduated.fsrs.scheduled_days, 2);
      assert.equal(availableAt(graduated), Date.parse(due));
    }
    for (const [at, due] of [
      ['2026-03-08T01:59:30-05:00', '2026-03-08T03:00:30-04:00'],
      ['2026-11-01T01:59:30-04:00', '2026-11-01T01:00:30-05:00']
    ]) {
      const start = Date.parse(at);
      const next = schedule(createStudy('alpha', start), 'again', start);
      assert.equal(availableAt(next), Date.parse(due));
      const learning = schedule(next, 'good', next.dueAt);
      assert.equal(availableAt(learning), next.dueAt + 600000);
    }
  } finally { process.env.TZ = previousZone; }
});

test('long-term reviews open at 4:00 on their due learning day while learning steps keep exact times', () => {
  const evening = new Date(2026, 10, 20, 23).getTime();
  assert.equal(dayStart(evening), new Date(2026, 10, 20, 4).getTime());
  assert.equal(dayStart(new Date(2026, 10, 21, 3, 59).getTime()), new Date(2026, 10, 20, 4).getTime());
  assert.equal(nextDayStart(evening), new Date(2026, 10, 21, 4).getTime());
  const tonight = reviewRecord('tonight', evening - 10 * DAY, 10, evening);
  const tomorrow = reviewRecord('tomorrow', evening - 10 * DAY, 10, new Date(2026, 10, 21, 23).getTime());
  assert.equal(availableAt(tonight), new Date(2026, 10, 20, 4).getTime());
  const learning = schedule(study, 'again', now);
  assert.equal(availableAt(learning), learning.dueAt);
  const morning = new Date(2026, 10, 20, 8).getTime();
  const plan = planReview([meaning(tonight), meaning(tomorrow), meaning(learning)], morning);
  assert.deepEqual(plan.round.map(item => item.word), ['test', 'tonight']);
  assert.deepEqual(plan.upcoming.map(item => [item.word, item.at]), [['tomorrow', new Date(2026, 10, 21, 4).getTime()]]);
});

test('review session enforces a live zero limit and keeps a revealed card retryable after a failed write', () => {
  const first = createStudy('alpha', now - DAY);
  const second = createStudy('beta', now);
  let time = now;
  let newPerDay = 2;
  let fail = true;
  const data = new Map([['word:alpha', true], ['word:beta', true], ['study:alpha', first], ['study:beta', second]]);
  const session = createReviewSession({
    clock: () => time, options: () => ({ newPerDay }),
    read: key => data.get(key), remove: key => data.delete(key),
    inventory: () => ({ book: [data.get('study:alpha'), data.get('study:beta')], recalls: [] }),
    write(key, value) { if (fail) throw new Error('test storage failure'); data.set(key, value); }
  });
  session.start();
  const alpha = session.current();
  session.reveal(alpha);
  assert.throws(() => session.grade(alpha, 'easy'), /test storage failure/);
  assert.equal(session.revealed, true);
  assert.deepEqual(data.get('study:alpha'), first);
  fail = false;
  time += 15000;
  assert.equal(session.grade(alpha, 'easy'), 'saved');
  assert.equal(data.get('study:alpha').lastReviewedAt, time);
  assert.equal(session.grade(alpha, 'easy'), null);
  const beta = session.current();
  session.reveal(beta);
  newPerDay = 0;
  assert.equal(session.grade(beta, 'easy'), 'limited');
  assert.deepEqual(data.get('study:beta'), second);
  assert.equal(session.current(), null);
  time = availableAt(data.get('study:alpha'));
  session.start();
  const due = session.current();
  assert.equal(due.word, 'alpha');
  session.reveal(due);
  assert.equal(session.grade(due, 'good'), 'saved');
  assert.equal(session.current(), null);
});
test('rounds gather learning, due reviews, then new words in added order within the daily new limit', () => {
  const t = new Date(2026, 10, 20, 9).getTime();
  const fresh = Array.from({ length: 8 }, (_, i) => meaning(createStudy('fresh' + String.fromCharCode(104 - i), t - DAY + i)));
  const learning = meaning(schedule(createStudy('learning', t - DAY), 'again', t - DAY));
  const introduced = meaning(schedule(createStudy('introduced', t - 7200000), 'good', t - 7200000 + 1));
  introduced.record = schedule(introduced.record, 'good', introduced.record.dueAt);
  const due = meaning(reviewRecord('due', t - 12 * DAY, 10, t - DAY));
  const plan = planReview([...fresh, due, introduced, learning], t, { newPerDay: 4 });
  assert.equal(plan.newLeft, 3);
  assert.equal(plan.newToday, 3);
  assert.deepEqual(plan.round.map(item => item.word), ['learning', 'due', 'freshh', 'freshg', 'freshf']);
  assert.equal(planReview([...fresh, due], t, { newPerDay: 0 }).round.length, 1);
  const sibling = { kind: 'recall', word: 'due', record: createStudy('due', t), sibling: due.record };
  assert.deepEqual(planReview([due, sibling], t).round.map(item => item.kind), ['meaning']);
  const buried = { kind: 'recall', word: 'other', record: createStudy('other', t), sibling: { lastReviewedAt: t - 1000 } };
  assert.equal(planReview([buried], t).round.length, 0);
  assert.equal(planReview([{ ...buried, sibling: { lastReviewedAt: t - DAY } }], t).round.length, 1);
});
test('a review backlog shows the least retrievable cards first; otherwise due date then a daily shuffle', () => {
  const t = new Date(2026, 10, 20, 9).getTime();
  const stable = meaning(reviewRecord('stable', t - 105 * DAY, 100, t - 5 * DAY));
  const fragile = meaning(reviewRecord('fragile', t - 3 * DAY, 2, t - DAY));
  assert.deepEqual(planReview([stable, fragile], t).round.map(item => item.word), ['stable', 'fragile']);
  const backlog = planReview([stable, fragile], t, { size: 1 });
  assert.equal(backlog.backlog, true);
  assert.deepEqual(backlog.round.map(item => item.word), ['fragile']);
  const tied = 'abcdefghij'.split('').map(letter => meaning(reviewRecord('word' + letter, t - 12 * DAY, 10, t - DAY)));
  const order = planReview(tied, t).round.map(item => item.word);
  assert.deepEqual(planReview([...tied].reverse(), t).round.map(item => item.word), order);
  assert.notDeepEqual(order, [...order].sort());
});
test('review logs survive backup v3, reject inconsistent history and merge diverged devices by replay', () => {
  const s1 = schedule(study, 'good', now);
  const s2 = schedule(s1, 'good', s1.dueAt);
  const base = validateBackup(backup());
  base.book[0] = s2;
  assert.deepEqual(validateBackup(JSON.parse(JSON.stringify(base))).book[0], s2);
  const cases = [
    data => { data.book[0].log[0].rating = 5; }, data => { data.book[0].log[1].at = data.book[0].log[0].at - 1; },
    data => { data.book[0].log[1].at++; }, data => { data.book[0].log.push(data.book[0].log[1]); },
    data => { data.book[0].log = []; }, data => { delete data.recall; },
    data => { data.recall = [{ ...createStudy('missing', now) }]; },
    data => { data.schemaVersion = 2; delete data.recall; }
  ];
  for (const mutate of cases) {
    const invalid = JSON.parse(JSON.stringify(base));
    mutate(invalid);
    assert.throws(() => validateBackup(invalid), /备份格式无效/);
  }
  const withRecall = JSON.parse(JSON.stringify(base));
  withRecall.recall = [schedule(createStudy('test', now + DAY), 'easy', now + DAY)];
  assert.equal(validateBackup(withRecall).recall[0].fsrs.state, 2);
  const deviceA = schedule(s2, 'good', s2.dueAt);
  const deviceB = schedule(s2, 'again', s2.dueAt + DAY);
  const merged = mergeBackup({ ...base, book: [deviceA] }, { ...base, book: [deviceB] }).book[0];
  assert.deepEqual(merged, schedule(deviceA, 'again', s2.dueAt + DAY));
  assert.deepEqual(merged.log.map(entry => entry.rating), [3, 3, 3, 1]);
  assert.deepEqual(mergeBackup({ ...base, book: [merged] }, { ...base, book: [deviceB] }).book[0], merged);
  assert.deepEqual(mergeBackup({ ...base, book: [deviceA] }, { ...base, book: [s2] }).book[0], deviceA);
  const legacy = { ...deviceB, log: deviceB.log.slice(-1) };
  assert.deepEqual(mergeBackup({ ...base, book: [deviceA] }, { ...base, book: [legacy] }).book[0], legacy);
});
test('true retention counts recent long-term reviews only, and leeches start at eight lapses', () => {
  const log = [{ at: now - 40 * DAY, rating: 1, state: 2 }, { at: now - 2 * DAY, rating: 3, state: 2 },
    { at: now - DAY, rating: 1, state: 2 }, { at: now - DAY, rating: 3, state: 1 }, { at: now - DAY, rating: 2, state: 0 }];
  assert.deepEqual(retentionStats([{ log }, study], now), { total: 2, passed: 1 });
  assert.equal(isLeech(reviewRecord('hard', now, 1, now + DAY, 8)), true);
  assert.equal(isLeech(reviewRecord('hard', now, 1, now + DAY, 7)), false);
  assert.equal(isLeech(study), false);
});
test('saved reading context is cut to the sentence containing the exact word', () => {
  assert.deepEqual(contextParts('He said hello. The Serendipity of it all was striking! Next one.', 'serendipity'),
    { before: 'The ', match: 'Serendipity', after: ' of it all was striking!' });
  assert.deepEqual(contextParts('I don’t know', "don't"), { before: 'I ', match: 'don’t', after: ' know' });
  assert.equal(contextParts('Please start now.', 'art'), null);
  assert.equal(contextParts(undefined, 'art'), null);
  const long = contextParts('word '.repeat(60) + 'target ' + 'tail '.repeat(60), 'target');
  assert.ok(long.before.startsWith('…') && long.before.length <= 122 && long.after.endsWith('…'));
});
test('a higher target retention schedules sooner and unknown targets fall back to 90%', () => {
  const graduated = schedule(schedule(study, 'good', now), 'good', now + 600000);
  const at = graduated.dueAt;
  assert.ok(schedule(graduated, 'good', at, 0.95).dueAt < schedule(graduated, 'good', at).dueAt);
  assert.ok(schedule(graduated, 'good', at, 0.85).dueAt > schedule(graduated, 'good', at).dueAt);
  assert.deepEqual(schedule(graduated, 'good', at, 0.5), schedule(graduated, 'good', at));
});test('a review opened early at the 4:00 day start counts learning days, not UTC dates', () => {
  const last = new Date(2026, 10, 1, 10, 12).getTime();
  const card = reviewRecord('young', last, 0.126, last + DAY);
  const early = schedule(card, 'good', new Date(2026, 10, 2, 6).getTime());
  const onTime = schedule(card, 'good', last + DAY);
  assert.equal(early.fsrs.stability, onTime.fsrs.stability);
  assert.ok(early.fsrs.stability > 0.5);
  const sameDay = schedule(card, 'good', new Date(2026, 10, 2, 3).getTime());
  assert.ok(sameDay.fsrs.stability < 0.2);
  assert.deepEqual(scheduleAll(card, new Date(2026, 10, 2, 6).getTime()).good, early);
});
