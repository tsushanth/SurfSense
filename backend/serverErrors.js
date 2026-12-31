/**
 * One place that reports server errors: every response with status >= 500 becomes exactly ONE backend_error report, sent when
 * the response finishes, keyed by the matched route TEMPLATE (/client/:id), never the concrete URL.
 *
 * Routes and middleware do not call the reporter for a 5xx themselves: they hand the error over with noteServerError(req, err)
 * so the one report carries its class, first message line and stack frames. A 5xx answered without an error still reports
 * (as HandlerResponse). Every 5xx JSON body also gets the request id, which is sent back in the X-Request-Id header too.
 */
import { randomUUID } from 'node:crypto';
import { reportBackendError } from './failureReporter.js';

const notes = new WeakMap();

/** Remember the error behind a 5xx this request is about to answer; reported once at 'finish'. */
export function noteServerError(req, err) {
    try { notes.set(req, err); } catch { /* never break a response */ }
}

export function requestIdOf(res) {
    return res.locals?.requestId ?? 'unknown';
}

function answeredError(status) {
    const e = new Error(`handler answered ${status} without an error`);
    e.name = 'HandlerResponse';
    e.stack = '';
    return e;
}

/** The matched route template, or "unmatched". This app mounts no routers, so req.route.path is the whole template. */
export function routeTemplate(req) {
    return typeof req.route?.path === 'string' ? req.route.path : 'unmatched';
}

/** Express middleware: mount first, before everything else. */
export function reportServerErrors(req, res, next) {
    const requestId = randomUUID();
    res.locals.requestId = requestId;
    res.setHeader('X-Request-Id', requestId);
    const json = res.json;
    res.json = function (body) {
        try {
            if (res.statusCode >= 500 && body && typeof body === 'object' && !Array.isArray(body)) body = { ...body, requestId };
        } catch { /* send what the route gave */ }
        return json.call(this, body);
    };
    res.on('finish', () => {
        try {
            if (res.statusCode < 500 || res.locals.failureReported) return;
            res.locals.failureReported = true;
            reportBackendError(req.method, routeTemplate(req), notes.get(req) ?? answeredError(res.statusCode), res.statusCode, requestId);
        } catch { /* never break a response */ }
    });
    next();
}

/** Last-resort error handler (Express 5 forwards rejected async handlers here). Generic body plus the request id; no raw message. */
export function createErrorHandler(logger) {
    // eslint-disable-next-line no-unused-vars
    return (err, req, res, next) => {
        const raw = err?.status || err?.statusCode;
        const status = Number.isInteger(raw) && raw >= 400 && raw <= 599 ? raw : 500;
        if (status >= 500) {
            logger.error({ err: err?.message, requestId: requestIdOf(res) }, 'Unhandled request error');
            noteServerError(req, err);
        }
        if (res.headersSent) {
            // Thrown after a non-5xx status already went out: the finish hook will not see a 5xx, so report it here, once.
            if (status >= 500 && res.statusCode < 500 && !res.locals.failureReported) {
                res.locals.failureReported = true;
                reportBackendError(req.method, routeTemplate(req), err, status, requestIdOf(res));
            }
            return next(err);
        }
        res.status(status).json(status >= 500
            ? { error: 'Internal server error', code: 'INTERNAL_ERROR' }
            : { error: 'Bad request', code: 'BAD_REQUEST' });
    };
}
