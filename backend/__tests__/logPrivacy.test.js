import { describe, it, expect, vi } from 'vitest';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createCategorizer } from '../categorize.js';
import { touchLastActive } from '../lastActive.js';

// Logging rule: logs must not identify a device or its app usage (client ids, package names).
const FORBIDDEN_FIELDS = [
    'clientId', 'initiatorClientId', 'otherClientId', 'clientA', 'clientB',
    'userId', 'client_id', 'user_id', 'key', 'packageName', 'pkg',
];

function capturingLogger() {
    const lines = [];
    const record = (...args) => lines.push(JSON.stringify(args));
    return { lines, warn: vi.fn(record), info: vi.fn(record), error: vi.fn(record) };
}

describe('log privacy', () => {
    it('categorizer warnings never include the looked-up package name', async () => {
        const PKG = 'com.example.secretpackage';
        const logger = capturingLogger();
        const failing = (msg) => async () => { throw new Error(msg); };

        // cache read fails, then the Play lookup throws
        const a = createCategorizer({
            cache: { get: failing('read boom'), set: async () => {} },
            local: () => null,
            play: failing('play boom'),
            logger,
        });
        expect(await a(PKG, true)).toBe('Other');

        // Play succeeds, then the cache write fails
        const b = createCategorizer({
            cache: { get: async () => null, set: failing('write boom') },
            local: () => null,
            play: async () => ({ status: 'ok', category: 'Games' }),
            logger,
        });
        expect(await b(PKG, true)).toBe('Games');

        expect(logger.warn).toHaveBeenCalledTimes(3);
        expect(logger.lines.join('\n')).not.toContain(PKG);
    });

    it('touchLastActive warnings never include the client id', async () => {
        const ID = 'device-id-abc-123';
        const logger = capturingLogger();
        const dbReturning = (result) => ({
            from: () => ({ update: () => ({ eq: async () => result }) }),
        });
        const dbThrowing = {
            from: () => ({ update: () => ({ eq: async () => { throw new Error('boom'); } }) }),
        };

        expect(await touchLastActive(dbReturning({ error: new Error('db error') }), ID, logger)).toBe(false);
        expect(await touchLastActive(dbThrowing, ID, logger)).toBe(false);

        expect(logger.warn).toHaveBeenCalledTimes(2);
        expect(logger.lines.join('\n')).not.toContain(ID);
    });

    it('no backend logger call is given an identifier or package field', () => {
        const root = join(dirname(fileURLToPath(import.meta.url)), '..');
        const files = [];
        const walk = (dir) => {
            for (const name of readdirSync(dir)) {
                if (['node_modules', '__tests__', 'scripts', 'data'].includes(name)) continue;
                const p = join(dir, name);
                if (statSync(p).isDirectory()) walk(p);
                else if (/\.m?js$/.test(name)) files.push(p);
            }
        };
        walk(root);

        const callStart = /\b(?:logger|log)\??\.\??(?:info|warn|error|debug)\??\.?\(/g;
        const offenders = [];
        for (const file of files) {
            const src = readFileSync(file, 'utf8');
            let m;
            while ((m = callStart.exec(src))) {
                // take the balanced argument list, then drop string contents so words in messages don't match
                let depth = 1;
                let i = callStart.lastIndex;
                for (; i < src.length && depth > 0; i++) {
                    if (src[i] === '(') depth++;
                    else if (src[i] === ')') depth--;
                }
                const args = src.slice(callStart.lastIndex, i)
                    .replace(/'(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*"|`(?:[^`\\]|\\.)*`/g, "''");
                for (const field of FORBIDDEN_FIELDS) {
                    if (new RegExp(`\\b${field}\\b`).test(args)) {
                        const line = src.slice(0, m.index).split('\n').length;
                        offenders.push(`${file.slice(root.length + 1)}:${line} logs ${field}`);
                    }
                }
            }
        }
        expect(offenders).toEqual([]);
    });
});
