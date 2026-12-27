import { supabase } from './supabase.js';
import { logger } from './logger.js';
import { withDeadline } from './deadline.js';
import { isRobotClientName } from './robotClients.js';
import { normalizeClientType } from './clientType.js';

/**
 * Append-only record of the linking funnel (public.link_events, see migrations/2026-12-25-link-events.sql).
 *
 * Why: client_links only holds links that still exist. A link goes when either device's row is deleted (cascade), on
 * unlink, or after 30 idle days, so "client_links = 0" could not tell "nobody links" from "links were made and later
 * removed" (pg_stat: 15 links inserted and 15 deleted since 2 Oct 2026; 136 codes created). This table keeps one row per
 * step so links created, codes created and codes rejected can be counted per day, with robots told apart.
 *
 * Privacy: event name, the device type (ANDROID / CHROME_EXTENSION) and a robot flag only. No client id, code, device
 * name or IP. Best-effort: never throws, never delays the answer by more than LINK_EVENT_DEADLINE_MS.
 */
export const LINK_EVENTS = ['code_created', 'code_rejected', 'linked', 'relinked', 'unlinked'];
const LINK_EVENT_DEADLINE_MS = 1500;
const TIMED_OUT = Symbol('link-event-timed-out');

/** The row for a request, or null for an unknown event. `reason`: the LinkingError code for code_rejected, 'reused' for a code_created that handed out the client's unexpired code again. */
export function linkEventRow(event, req, reason) {
    if (!LINK_EVENTS.includes(event)) return null;
    return {
        event,
        client_type: normalizeClientType(req?.clientType),
        robot: isRobotClientName(req?.clientName) || normalizeClientType(req?.clientType) === 'UNKNOWN',
        reason: (event === 'code_rejected' || event === 'code_created') && typeof reason === 'string' ? reason.slice(0, 40) : null,
    };
}

export async function recordLinkEvent(event, req, reason) {
    const row = linkEventRow(event, req, reason);
    if (!row) return;
    try {
        const r = await withDeadline(supabase.from('link_events').insert(row), LINK_EVENT_DEADLINE_MS, TIMED_OUT);
        if (r === TIMED_OUT) logger.warn({ event }, 'Link event write timed out');
        else if (r && r.error) logger.warn({ event, err: r.error.message }, 'Link event write failed');
    } catch (err) {
        logger.warn({ event, err: err.message }, 'Link event write failed');
    }
}
