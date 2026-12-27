import { describe, it, expect, vi, beforeEach } from 'vitest';

const h = vi.hoisted(() => ({ inserts: [], result: { error: null }, hang: false }));
vi.mock('../supabase.js', () => ({
    supabase: {
        from: (table) => ({
            insert: (row) => {
                h.inserts.push({ table, row });
                if (h.hang) return new Promise(() => {});
                if (h.result instanceof Error) return Promise.reject(h.result);
                return Promise.resolve(h.result);
            },
        }),
    },
}));
vi.mock('../logger.js', () => ({ logger: { info: vi.fn(), error: vi.fn(), warn: vi.fn() } }));

const { linkEventRow, recordLinkEvent, LINK_EVENTS } = await import('../linkEvents.js');

describe('linkEventRow', () => {
    it('keeps only the event, device type and robot flag', () => {
        const row = linkEventRow('linked', { clientId: 'abc-123-secret', clientType: 'ANDROID', clientName: 'SM-A536B' });
        expect(row).toEqual({ event: 'linked', client_type: 'ANDROID', robot: false, reason: null });
        expect(JSON.stringify(row)).not.toContain('abc-123-secret');
        expect(JSON.stringify(row)).not.toContain('SM-A536B');
    });

    it('flags Google robots, emulators and unknown client types', () => {
        expect(linkEventRow('code_created', { clientType: 'ANDROID', clientName: 'OnePlus8Pro' }).robot).toBe(true);
        expect(linkEventRow('code_created', { clientType: 'ANDROID', clientName: 'sdk_gphone64_arm64' }).robot).toBe(true);
        expect(linkEventRow('code_created', { clientType: 'WEIRD', clientName: 'x' })).toMatchObject({ client_type: 'UNKNOWN', robot: true });
    });

    it('maps the old ANDROID_PHONE type and keeps the reason only for rejected codes', () => {
        expect(linkEventRow('code_rejected', { clientType: 'ANDROID_PHONE' }, 'LINK_CODE_INVALID'))
            .toEqual({ event: 'code_rejected', client_type: 'ANDROID', robot: false, reason: 'LINK_CODE_INVALID' });
        expect(linkEventRow('linked', { clientType: 'CHROME_EXTENSION' }, 'LINK_CODE_INVALID').reason).toBeNull();
        expect(linkEventRow('code_created', { clientType: 'ANDROID' }, 'reused').reason).toBe('reused');
        expect(linkEventRow('code_created', { clientType: 'ANDROID' }).reason).toBeNull();
    });

    it('refuses unknown events', () => {
        expect(linkEventRow('hacked', { clientType: 'ANDROID' })).toBeNull();
        expect(LINK_EVENTS).toContain('linked');
    });
});

describe('recordLinkEvent', () => {
    beforeEach(() => { h.inserts.length = 0; h.result = { error: null }; h.hang = false; });

    it('inserts one row into link_events', async () => {
        await recordLinkEvent('linked', { clientType: 'CHROME_EXTENSION', clientName: 'Chrome' });
        expect(h.inserts).toEqual([{ table: 'link_events', row: { event: 'linked', client_type: 'CHROME_EXTENSION', robot: false, reason: null } }]);
    });

    it('never throws on a database error or a rejected promise', async () => {
        h.result = { error: { message: 'relation does not exist' } };
        await expect(recordLinkEvent('linked', { clientType: 'ANDROID' })).resolves.toBeUndefined();
        h.result = new Error('network');
        await expect(recordLinkEvent('linked', { clientType: 'ANDROID' })).resolves.toBeUndefined();
    });

    it('gives up after the deadline instead of holding the answer', async () => {
        vi.useFakeTimers();
        h.hang = true;
        const p = recordLinkEvent('unlinked', { clientType: 'ANDROID' });
        await vi.advanceTimersByTimeAsync(1600);
        await expect(p).resolves.toBeUndefined();
        vi.useRealTimers();
    });

    it('writes nothing for an unknown event', async () => {
        await recordLinkEvent('nope', { clientType: 'ANDROID' });
        expect(h.inserts).toEqual([]);
    });
});
