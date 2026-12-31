/**
 * End to end: a real express app with reportServerErrors + the real error handler and reporter, fetch to the reporter mocked.
 * Every 5xx (thrown, answered by a route, or from a middleware) is ONE backend_error report with the route template, status and
 * request id; 4xx is none; nothing from the request (body, query, ids, IP) is in the payload; 5xx bodies are generic + request id.
 */
import { describe, it, expect, vi, beforeAll, afterAll, beforeEach } from 'vitest';
import express from 'express';
import { reportServerErrors, noteServerError, createErrorHandler } from '../serverErrors.js';
import { reportProcessError, httpErrorMessage, redact } from '../failureReporter.js';

const REPORTER = 'https://reporter.invalid/v1/report';
const realFetch = globalThis.fetch;
const sent = [];
const settle = () => new Promise((r) => setTimeout(r, 50));
const logger = { error: () => {} };

let server; let base;
beforeAll(async () => {
    vi.stubEnv('NODE_ENV', 'production');
    vi.stubEnv('FAILURE_REPORTER_FORCE', '1');
    vi.stubEnv('FAILURE_REPORTER_KEY', 'test-key');
    vi.stubEnv('FAILURE_REPORTER_URL', REPORTER);
    vi.stubEnv('FAILURE_REPORTER_DISABLED', '');
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
        if (String(input) === REPORTER) { sent.push(JSON.parse(init.body)); return new Response('{}', { status: 202 }); }
        return realFetch(input, init);
    });
    const app = express();
    app.use(reportServerErrors);
    app.use(express.json());
    const auth = (req, res, next) => (req.headers.authorization === 'Bearer boom'
        ? (noteServerError(req, new Error('auth db down')), res.status(500).json({ error: 'Authentication service unavailable' }))
        : next());
    app.post('/client/:id', auth, async () => { throw new Error('db exploded for "client-abcdef123456"\nsecond line with row data'); });
    app.get('/client/:id/answered503', (req, res) => res.status(503).json({ status: 'degraded' }));
    app.get('/client/:id/caught', (req, res) => {
        noteServerError(req, { message: 'duplicate key value violates unique constraint "x"', code: '23505' });
        res.status(500).json({ error: 'Failed to fetch client data' });
    });
    app.get('/client/:id/bad', (req, res) => res.status(400).json({ error: 'x' }));
    app.get('/client/:id/refused', () => { throw Object.assign(new Error('Not allowed by CORS'), { status: 403 }); });
    app.use(createErrorHandler(logger));
    await new Promise((r) => { server = app.listen(0, r); });
    base = `http://127.0.0.1:${server.address().port}`;
});
afterAll(() => { server?.close(); vi.restoreAllMocks(); vi.unstubAllEnvs(); });
beforeEach(() => { sent.length = 0; });

const call = async (method, path, { body, headers = {} } = {}) => {
    const res = await realFetch(`${base}${path}`, {
        method, headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers }, body: body ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    return { status: res.status, text, json: (() => { try { return JSON.parse(text); } catch { return null; } })(), requestId: res.headers.get('x-request-id') };
};

describe('server error reporting', () => {
    it('a thrown error: one report with the route template; generic 500 body with the request id', async () => {
        const r = await call('POST', '/client/abc-123-privateid?q=qvalue777', { body: { categorySummary: 'user data', email: 'a@b.co' }, headers: { 'X-Forwarded-For': '203.0.113.9' } });
        await settle();
        expect(r.status).toBe(500);
        expect(r.json).toEqual({ error: 'Internal server error', code: 'INTERNAL_ERROR', requestId: r.requestId });
        expect(r.text).not.toContain('exploded');
        expect(sent).toHaveLength(1);
        const t = sent[0];
        expect(t).toMatchObject({ kind: 'backend_error', platform: 'backend', flow: 'POST /client/:id', context: { status: '500', request_id: r.requestId } });
        expect(t.message).toBe('HTTP 500: Error: db exploded for "<v>"');
        expect(t.stack).toContain(' at ');
        expect(t.stack.length).toBeLessThanOrEqual(4003);
        const raw = JSON.stringify(t);
        for (const leak of ['qvalue777', 'abc-123-privateid', 'client-abcdef123456', 'user data', 'a@b.co', 'second line', '203.0.113.9']) expect(raw).not.toContain(leak);
    });

    it('a 5xx answered by a route or a middleware: one report each', async () => {
        let r = await call('GET', '/client/42/answered503');
        await settle();
        expect(r.status).toBe(503);
        expect(r.json.requestId).toBe(r.requestId);
        expect(sent).toHaveLength(1);
        expect(sent[0].flow).toBe('GET /client/:id/answered503');
        expect(sent[0].message).toMatch(/^HTTP 503: HandlerResponse: /);

        sent.length = 0;
        r = await call('GET', '/client/42/caught');
        await settle();
        expect(r.json).toEqual({ error: 'Failed to fetch client data', requestId: r.requestId });
        expect(sent).toHaveLength(1);
        expect(sent[0].message).toBe('HTTP 500: Error: duplicate key value violates unique constraint "<v>"');

        sent.length = 0;
        r = await call('POST', '/client/42', { headers: { Authorization: 'Bearer boom' } });
        await settle();
        expect(r.status).toBe(500);
        expect(sent).toHaveLength(1);
        expect(sent[0]).toMatchObject({ flow: 'POST /client/:id', message: 'HTTP 500: Error: auth db down' });
        expect(JSON.stringify(sent[0])).not.toContain('boom');
    });

    it('4xx and unmatched routes send nothing', async () => {
        expect((await call('GET', '/client/42/bad')).status).toBe(400);
        expect((await call('GET', '/client/42/refused')).status).toBe(403);
        expect((await call('GET', '/nope')).status).toBe(404);
        await settle();
        expect(sent).toHaveLength(0);
    });

    it('unhandledRejection is a backend_error with a process flow', async () => {
        reportProcessError('unhandledRejection', new RangeError('bad range\nmore'));
        reportProcessError('unhandledRejection', { message: 'plain object rejection' });
        await settle();
        expect(sent.map((s) => [s.kind, s.flow, s.message])).toEqual([
            ['backend_error', 'process unhandledRejection', 'unhandledRejection: RangeError: bad range'],
            ['backend_error', 'process unhandledRejection', 'unhandledRejection: Error: plain object rejection'],
        ]);
    });

    it('clips the first line to 200 characters and redacts emails, tokens and long numbers', () => {
        expect(httpErrorMessage(502, new Error('x'.repeat(500)))).toBe(`HTTP 502: Error: ${'x'.repeat(200)}...`);
        expect(redact('for a@b.co with Bearer abc.def and +1 415 555 0100')).toBe('for <email> with Bearer <token> and <num>');
    });
});
