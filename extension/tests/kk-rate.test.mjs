// Unit tests of kk-rate.js (the shared rating card). node --test tests/
import test from 'node:test'; import assert from 'node:assert/strict'; import fs from 'node:fs'; import vm from 'node:vm';
const src = fs.readFileSync(process.env.KKRATE || new URL('../kk-rate.js', import.meta.url), 'utf8');
function load() {
  const store = {}; const posts = [];
  const chrome = { storage: { local: { get: async (k) => ({ [k]: store[k] }), set: async (o) => Object.assign(store, JSON.parse(JSON.stringify(o))) } },
    i18n: { getMessage: () => '', getUILanguage: () => 'de' }, runtime: { getManifest: () => ({ version: '1.2.3' }) } };
  const ctx = { chrome, fetch: async (u, i) => { posts.push({ u, b: JSON.parse(i.body) }); return { status: 204 }; }, setTimeout, Date, JSON, Promise };
  ctx.globalThis = ctx; vm.createContext(ctx); vm.runInContext(src, ctx);
  return { K: ctx.KKRate, store, posts };
}
const D = 864e5;
test('decide: needs 3 wins and 2 days', () => {
  const { K } = load(); const s = { first: 1, wins: 2, rateShown: 0, dismiss: 0, rated: false, enjoyShown: 0, enjoyShows: 0, enjoyAnswer: null };
  assert.equal(K.decide(s, 1 + 3 * D), null);
  assert.equal(K.decide({ ...s, wins: 3 }, 1 + D), null);
  assert.equal(K.decide({ ...s, wins: 3 }, 1 + 2 * D), 'rate');
});
test('decide: 30 days between cards, stop after rate or 2 dismissals', () => {
  const { K } = load(); const s = { first: 1, wins: 3, rateShown: 10 * D, dismiss: 1, rated: false, enjoyShown: 0, enjoyShows: 0, enjoyAnswer: null };
  assert.equal(K.decide(s, 20 * D), null);
  assert.equal(K.decide(s, 41 * D), 'rate');
  assert.equal(K.decide({ ...s, dismiss: 2 }, 100 * D), null);
  assert.equal(K.decide({ ...s, rated: true }, 100 * D), null);
});
test('decide: enjoy question is separate and not within a day of the rating card', () => {
  const { K } = load(); const s = { first: 1, wins: 5, rateShown: 10 * D, dismiss: 0, rated: true, enjoyShown: 0, enjoyShows: 0, enjoyAnswer: null };
  assert.equal(K.decide(s, 10 * D + 1000), null);
  assert.equal(K.decide(s, 11 * D + 1), 'enjoy');
  assert.equal(K.decide({ ...s, enjoyAnswer: 'yes' }, 50 * D), null);
  assert.equal(K.decide({ ...s, enjoyShows: 2 }, 80 * D), null);
  assert.equal(K.decide({ ...s, wins: 4 }, 50 * D), null);
});
test('success counts and sets first seen', async () => {
  const { K, store } = load(); await K.success(); await K.success();
  assert.equal(store.kkRate.wins, 2); assert.ok(store.kkRate.first > 0);
});
test('storeUrl', () => { const { K } = load(); assert.equal(K.storeUrl('abc'), 'https://chromewebstore.google.com/detail/abc/reviews'); });
