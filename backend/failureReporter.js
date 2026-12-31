/**
 * Sends backend failures to the unified app-failure-reporter Worker (it dedupes and emails).
 * Fire-and-forget: never throws, never blocks a request.
 *
 * Off unless FAILURE_REPORTER_KEY is set (Fly secret), and always off under NODE_ENV=test/development
 * or FAILURE_REPORTER_DISABLED=1, or under a test runner (vitest, jest, node --test; FAILURE_REPORTER_FORCE=1 overrides that,
 * for the reporter's own tests). Needs a `surfsense#backend` entry in the reporter's APP_KEYS.
 *
 * Privacy: callers pass stable messages and route templates only (the device's random id goes in its own field, see userField). Never pass device ids, API keys,
 * package names, hostnames, or request bodies: those are the user's browsing/app usage.
 */
const ENDPOINT = () => process.env.FAILURE_REPORTER_URL || 'https://app-failure-reporter.t-sushanth.workers.dev/v1/report';
const VERSION = () => process.env.FLY_IMAGE_REF || process.env.npm_package_version || 'unknown';

export function isEnabled() {
    return Boolean(process.env.FAILURE_REPORTER_KEY)
        && process.env.FAILURE_REPORTER_DISABLED !== '1'
        && process.env.NODE_ENV !== 'test'
        && process.env.NODE_ENV !== 'development'
        && !((process.env.VITEST || process.env.JEST_WORKER_ID || process.env.NODE_TEST_CONTEXT) && process.env.FAILURE_REPORTER_FORCE !== '1');
}

/** The device's random id, only with REPORT_USER_REF=1. OFF: the privacy policy (kreativekoala.llc/privacy section 13) says what that id is used for,
 *  and failure reports are not in it; add them first. */
const userField = (ref) => (ref && process.env.REPORT_USER_REF === '1' ? { user: { ref } } : {});

const clip = (s, n) => (s.length > n ? `${s.slice(0, n)}...` : s);

/** Strips what an error message can echo from a request or row: emails, bearer tokens, quoted values, long ids and numbers. */
export function redact(s) {
    return String(s ?? '')
        .replace(/[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/gi, '<email>')
        .replace(/bearer\s+[A-Za-z0-9._~+/=-]+/gi, 'Bearer <token>')
        .replace(/"[^"\n]*"/g, '"<v>"')
        .replace(/'[^'\n]*'/g, "'<v>'")
        .replace(/\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi, '<uuid>')
        .replace(/\b[A-Za-z0-9_-]*\d[A-Za-z0-9_-]{15,}\b/g, '<id>')
        .replace(/\+?\d[\d\s().-]{6,}\d/g, '<num>');
}

function asError(err) {
    if (err instanceof Error) return err;
    if (err && typeof err === 'object' && typeof err.message === 'string' && err.message) {
        // Supabase/PostgREST errors are plain objects { message, code, details }
        const e = new Error(err.message);
        e.name = typeof err.name === 'string' && err.name ? err.name.slice(0, 60) : 'Error';
        return e;
    }
    return new Error(typeof err === 'string' && err ? err : `Non-Error ${typeof err} thrown`);
}

/** "<ErrorClass>: <first line, at most 200 chars, redacted>". Later lines can echo request data. */
export function errorLine(err) {
    const e = asError(err);
    const first = (String(e.message || '').split('\n')[0] ?? '').trim();
    return `${e.name || 'Error'}: ${clip(redact(first), 200)}`;
}

/** Message for a 5xx: "HTTP <status>: <ErrorClass>: <first line>". */
export function httpErrorMessage(status, err) {
    return `HTTP ${status}: ${errorLine(err)}`;
}

/** Stack frames only (the stack header repeats the whole raw message), under errorLine(), at most 4000 chars. */
function safeStack(err) {
    const e = asError(err);
    if (!e.stack) return '';
    const frames = String(e.stack).split('\n').filter((l) => /^\s+at /.test(l));
    return clip([errorLine(e), ...frames].join('\n'), 4000);
}

async function post(kind, flow, err, context, timeoutMs, userRef, message) {
    if (!isEnabled()) return;
    try {
        const e = asError(err);
        const safe = kind === 'backend_error' || kind === 'crash';
        await fetch(ENDPOINT(), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'X-Report-Key': process.env.FAILURE_REPORTER_KEY },
            body: JSON.stringify({
                kind, platform: 'backend', version: VERSION(), flow,
                message: String(message ?? (safe ? errorLine(e) : (e.message || e.name))).slice(0, 300),
                stack: safe ? safeStack(e) : (e.stack ?? ''), context, ...userField(userRef),
            }),
            signal: AbortSignal.timeout(timeoutMs),
        });
    } catch { /* reporting must never cause a failure of its own */ }
}

/**
 * A server error (5xx), kind backend_error. `flow` must be a route template, never a concrete URL. Called once per response by
 * reportServerErrors (serverErrors.js); routes hand their error over with noteServerError instead of calling this.
 */
export function reportBackendError(method, flow, err, statusCode = 500, requestId = 'unknown') {
    if (statusCode < 500) return;
    void post('backend_error', `${method} ${flow}`, err, { status: String(statusCode), request_id: String(requestId) }, 5000, undefined, httpErrorMessage(statusCode, err));
}

/** An error outside any request (unhandledRejection): backend_error with flow "process <event>". Use reportCrash when the process exits. */
export function reportProcessError(event, err) {
    void post('backend_error', `process ${event}`, err, { status: 'none', source: 'process' }, 5000, undefined, `${event}: ${errorLine(err)}`);
}

/** A background flow or dependency failed (cron-like, third party, swallowed catch). */
export function reportFailure(flow, err, context = {}, userRef = undefined) {
    void post('failure', flow, err, context, 5000, userRef);
}

/** A person's action we refused, or one that worked after failing (userFailures.js). The reporter stores these and never mails them one by one. */
export function reportUserFailure(r) {
    void post(r.kind, r.flow, Object.assign(new Error(r.message), { stack: '' }), r.context, 5000, r.userRef);
}

/** Process is about to die: await this before process.exit so the email goes out. */
export function reportCrash(flow, err) {
    return post('crash', flow, err, {}, 2500);
}
