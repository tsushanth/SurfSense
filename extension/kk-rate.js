// kk-rate.js: the shared rating ask, "Enjoying?" question and "Rate us" link for Kreative Koala Chrome extensions.
// Classic script (also fine to import as a module for its side effect); defines globalThis.KKRate. Needs only the
// "storage" permission. State: chrome.storage.local "kkRate". Sends nothing except the Enjoying answer, which is posted
// to https://kreativekoala.llc/api/feedback only when the person presses Yes, Send or Skip.
//
//   KKRate.success()                   after the extension's core action completed (any context with chrome.storage)
//   KKRate.mount(el, {id, name, placement})   in the popup / side panel: shows at most one card, or nothing
//   KKRate.rateLink(el, {id})          permanent "Rate us" link (opens the store reviews page)
//
// Rules: rating card after >= 3 successes and >= 2 days since first seen, at most once per 30 days, never again after
// Rate or after 2 "Not now". Shown to everyone who qualifies (no happy-answer gating). The Enjoying question is
// separate: after >= 5 successes, never in the same session as the rating card and not within a day of it, at most
// twice, stops once answered.
(function () {
  'use strict';
  var KEY = 'kkRate';
  var DAY = 864e5;
  var FEEDBACK_URL = 'https://kreativekoala.llc/api/feedback';
  var EN = {
    kkr_rate_ask: 'Like {name}? A quick rating helps a lot.', kkr_rate: 'Rate', kkr_not_now: 'Not now',
    kkr_enjoy_ask: 'Enjoying {name}?', kkr_yes: 'Yes', kkr_no: 'No', kkr_better_ask: 'What could be better?',
    kkr_optional: 'Optional', kkr_send: 'Send', kkr_thanks: 'Thanks!', kkr_rate_us: 'Rate us'
  };
  var RULES = { minWins: 3, minDays: 2, everyDays: 30, maxDismiss: 2, enjoyMinWins: 5, enjoyGapDays: 1, enjoyMaxShows: 2 };

  function blank() {
    return { first: 0, wins: 0, rateShown: 0, dismiss: 0, rated: false, enjoyShown: 0, enjoyShows: 0, enjoyAnswer: null };
  }
  function area() { return chrome.storage.local; }
  function load() {
    return area().get(KEY).then(function (o) {
      var s = blank(), v = o && o[KEY];
      if (v && typeof v === 'object') for (var k in s) if (k in v) s[k] = v[k];
      return s;
    });
  }
  function save(s) { var o = {}; o[KEY] = s; return area().set(o); }
  function update(fn) { return load().then(function (s) { fn(s); return save(s).then(function () { return s; }); }); }

  /** Pure: which card to show now: 'rate', 'enjoy' or null. */
  function decide(s, now) {
    function since(t) { return t ? now - t : Infinity; } // 0 = never
    if (!s.first || s.wins < RULES.minWins || now - s.first < RULES.minDays * DAY) return null;
    if (!s.rated && s.dismiss < RULES.maxDismiss && since(s.rateShown) >= RULES.everyDays * DAY &&
        since(s.enjoyShown) >= RULES.enjoyGapDays * DAY) return 'rate';
    if (s.enjoyAnswer === null && s.enjoyShows < RULES.enjoyMaxShows && s.wins >= RULES.enjoyMinWins &&
        since(s.rateShown) >= RULES.enjoyGapDays * DAY && since(s.enjoyShown) >= RULES.everyDays * DAY) return 'enjoy';
    return null;
  }

  function success() {
    return update(function (s) { if (!s.first) s.first = Date.now(); s.wins += 1; }).catch(function () {});
  }
  function seen() { return update(function (s) { if (!s.first) s.first = Date.now(); }); }

  function t(key, name) {
    var m = '';
    try { m = chrome.i18n.getMessage(key) || ''; } catch (e) { m = ''; }
    return (m || EN[key]).replace('{name}', name || '');
  }
  function storeUrl(id) { return 'https://chromewebstore.google.com/detail/' + id + '/reviews'; }
  function openStore(id) {
    var url = storeUrl(id);
    try { if (chrome.tabs && chrome.tabs.create) { chrome.tabs.create({ url: url }); return; } } catch (e) { /* fall through */ }
    window.open(url, '_blank', 'noopener');
  }
  function uiLocale() {
    var l = '';
    try { l = chrome.i18n.getUILanguage(); } catch (e) { l = navigator.language || 'en'; }
    return /^[A-Za-z]{2,8}([-_][A-Za-z0-9#]{1,8}){0,4}$/.test(l) ? l : 'en';
  }
  function postAnswer(opts, answer, text) {
    var body = {
      package: opts.id, versionName: chrome.runtime.getManifest().version, versionCode: 0, locale: uiLocale(),
      answer: answer, text: text || null, placement: opts.placement
    };
    try {
      return fetch(FEEDBACK_URL, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), keepalive: true })
        .catch(function () {});
    } catch (e) { return Promise.resolve(); }
  }

  var CSS = '.kkr{box-sizing:border-box;margin:8px 0;padding:10px 12px;border:1px solid rgba(127,127,127,.35);border-radius:10px;' +
    'font:13px/1.4 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;color:inherit;background:rgba(127,127,127,.08)}' +
    '.kkr p{margin:0 0 8px}.kkr-row{display:flex;gap:8px;flex-wrap:wrap}.kkr button{font:inherit;cursor:pointer;border-radius:6px;' +
    'padding:4px 12px;border:1px solid rgba(127,127,127,.5);background:transparent;color:inherit}.kkr button.kkr-main{background:#1a73e8;' +
    'border-color:#1a73e8;color:#fff}.kkr textarea{box-sizing:border-box;width:100%;min-height:56px;margin:0 0 8px;font:inherit;' +
    'color:inherit;background:transparent;border:1px solid rgba(127,127,127,.5);border-radius:6px;padding:6px}' +
    '.kkr-link{font:inherit;color:inherit;opacity:.8;text-decoration:underline;cursor:pointer;background:none;border:0;padding:0}';
  function style(doc) {
    if (doc.getElementById('kkr-style')) return;
    var st = doc.createElement('style'); st.id = 'kkr-style'; st.textContent = CSS; (doc.head || doc.documentElement).appendChild(st);
  }
  function el(doc, tag, cls, text) {
    var e = doc.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e;
  }
  function button(doc, cls, text, fn) { var b = el(doc, 'button', cls, text); b.type = 'button'; b.addEventListener('click', fn); return b; }

  function rateCard(doc, opts, done) {
    var card = el(doc, 'div', 'kkr'); card.setAttribute('role', 'status');
    card.appendChild(el(doc, 'p', null, t('kkr_rate_ask', opts.name)));
    var row = el(doc, 'div', 'kkr-row');
    row.appendChild(button(doc, 'kkr-main', t('kkr_rate'), function () {
      update(function (s) { s.rated = true; }); openStore(opts.id); card.remove(); done('rated');
    }));
    row.appendChild(button(doc, null, t('kkr_not_now'), function () {
      update(function (s) { s.dismiss += 1; }); card.remove(); done('dismissed');
    }));
    card.appendChild(row);
    return card;
  }
  function thanks(doc, card) {
    card.textContent = ''; card.appendChild(el(doc, 'p', null, t('kkr_thanks')));
    setTimeout(function () { card.remove(); }, 2500);
  }
  function enjoyCard(doc, opts, done) {
    var card = el(doc, 'div', 'kkr'); card.setAttribute('role', 'status');
    card.appendChild(el(doc, 'p', null, t('kkr_enjoy_ask', opts.name)));
    var row = el(doc, 'div', 'kkr-row');
    row.appendChild(button(doc, null, t('kkr_yes'), function () {
      update(function (s) { s.enjoyAnswer = 'yes'; }); postAnswer(opts, 'yes', null); thanks(doc, card); done('yes');
    }));
    row.appendChild(button(doc, null, t('kkr_no'), function () {
      update(function (s) { s.enjoyAnswer = 'no'; });
      card.textContent = '';
      card.appendChild(el(doc, 'p', null, t('kkr_better_ask')));
      var ta = el(doc, 'textarea'); ta.maxLength = 2000; ta.placeholder = t('kkr_optional'); card.appendChild(ta);
      var r2 = el(doc, 'div', 'kkr-row');
      r2.appendChild(button(doc, 'kkr-main', t('kkr_send'), function () { postAnswer(opts, 'no', ta.value.trim()); thanks(doc, card); done('no'); }));
      r2.appendChild(button(doc, null, t('kkr_not_now'), function () { postAnswer(opts, 'no', null); card.remove(); done('no'); }));
      card.appendChild(r2); ta.focus();
    }));
    card.appendChild(row);
    return card;
  }

  /** Shows the rating card or the Enjoying question in el when one is due; resolves to 'rate', 'enjoy' or null. */
  function mount(target, opts) {
    if (!target || !opts || !opts.id) return Promise.resolve(null);
    var doc = target.ownerDocument || document;
    return seen().then(function (s) {
      var now = Date.now(), which = decide(s, now);
      if (!which) return null;
      return update(function (x) {
        if (which === 'rate') x.rateShown = now; else { x.enjoyShown = now; x.enjoyShows += 1; }
      }).then(function () {
        style(doc);
        var done = opts.onDone || function () {};
        target.appendChild(which === 'rate' ? rateCard(doc, opts, done) : enjoyCard(doc, opts, done));
        return which;
      });
    }).catch(function () { return null; });
  }

  /** Appends a permanent "Rate us" link to el. */
  function rateLink(target, opts) {
    if (!target || !opts || !opts.id) return null;
    var doc = target.ownerDocument || document;
    style(doc);
    var a = doc.createElement('a'); a.className = 'kkr-link'; a.href = storeUrl(opts.id); a.target = '_blank'; a.rel = 'noopener';
    a.textContent = t('kkr_rate_us');
    target.appendChild(a);
    return a;
  }

  globalThis.KKRate = { success: success, mount: mount, rateLink: rateLink, decide: decide, storeUrl: storeUrl, RULES: RULES, KEY: KEY, _load: load };
})();
